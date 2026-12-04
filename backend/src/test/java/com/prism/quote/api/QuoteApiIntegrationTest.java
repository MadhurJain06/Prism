package com.prism.quote.api;

import com.prism.persistence.rule.PublishedRuleSet;
import com.prism.persistence.rule.RulePublishingService;
import com.prism.persistence.rule.RuleSetPublication;
import com.prism.persistence.rule.RuleSetPromotion;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class QuoteApiIntegrationTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");
    @DynamicPropertySource static void database(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @LocalServerPort int port;
    @Autowired ObjectMapper mapper;
    @Autowired RulePublishingService publishing;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach void reset() {
        jdbc.execute("DELETE FROM quote_line");
        jdbc.execute("DELETE FROM quote");
        jdbc.execute("TRUNCATE promotion, rule_set_version CASCADE");
        jdbc.update("INSERT INTO active_rule_set (singleton, version_id) VALUES (TRUE, NULL) ON CONFLICT (singleton) DO UPDATE SET version_id = NULL");
    }

    @Test void quoteEndpointPricesAndPersistsAnEmptyCart() throws Exception {
        publish(null, List.of());
        var response = post("{\"currencyCode\":\"USD\",\"items\":[]}");
        org.junit.jupiter.api.Assertions.assertEquals(201, response.status());
        org.junit.jupiter.api.Assertions.assertEquals(0, response.body().path("result").path("originalTotalMinor").asLong());
        org.junit.jupiter.api.Assertions.assertEquals(0, response.body().path("result").path("finalTotalMinor").asLong());
        org.junit.jupiter.api.Assertions.assertFalse(response.body().path("ruleSetVersionId").isMissingNode());
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from quote", Integer.class));
    }

    @Test void quoteUsesActiveVersionAndRetrievalReturnsStoredSnapshotWithoutRedeeming() throws Exception {
        Promotion testPromotion = promotion(true);
        PublishedRuleSet first = publish(null, List.of(testPromotion));
        org.junit.jupiter.api.Assertions.assertEquals(first.ruleSetVersionId(), jdbc.queryForObject(
                "select version_id from active_rule_set where singleton = true", UUID.class));
        org.junit.jupiter.api.Assertions.assertEquals(1, jdbc.queryForObject(
                "select count(*) from promotion_version where rule_set_version_id = ? and promotion_id = ?",
                Integer.class, first.ruleSetVersionId(), testPromotion.id()));
        org.junit.jupiter.api.Assertions.assertEquals("1500", jdbc.queryForObject(
                "select config->>'basisPoints' from promotion_version where rule_set_version_id = ? and promotion_id = ?",
                String.class, first.ruleSetVersionId(), testPromotion.id()));
        org.junit.jupiter.api.Assertions.assertEquals("product-1", jdbc.queryForObject(
                "select config->'targets'->0->>'id' from promotion_version where rule_set_version_id = ? and promotion_id = ?",
                String.class, first.ruleSetVersionId(), testPromotion.id()));
        var created = post(request("customer-1", 1000));
        org.junit.jupiter.api.Assertions.assertEquals(201, created.status());
        org.junit.jupiter.api.Assertions.assertEquals(first.ruleSetVersionId().toString(), created.body().path("ruleSetVersionId").asText());
        org.junit.jupiter.api.Assertions.assertEquals("engine-v1", created.body().path("evaluatorVersion").asText());
        org.junit.jupiter.api.Assertions.assertEquals(150, created.body().path("result").path("discountMinor").asLong(),
                created.body().toPrettyString());
        org.junit.jupiter.api.Assertions.assertEquals(testPromotion.id().toString(), created.body()
                .path("result").path("selectedPromotions").get(0).path("promotionId").asText());
        String id = created.body().path("id").asText();
        org.junit.jupiter.api.Assertions.assertTrue(jdbc.queryForObject(
                "select result_snapshot->>'discountMinor' = '150' from quote where id = ?", Boolean.class,
                UUID.fromString(id)));
        publish(first.ruleSetVersionId(), List.of());

        var retrieved = get("/api/quotes/" + id);
        org.junit.jupiter.api.Assertions.assertEquals(200, retrieved.status());
        org.junit.jupiter.api.Assertions.assertEquals(first.ruleSetVersionId().toString(), retrieved.body().path("ruleSetVersionId").asText());
        org.junit.jupiter.api.Assertions.assertEquals(850, retrieved.body().path("result").path("finalTotalMinor").asLong());
        org.junit.jupiter.api.Assertions.assertEquals(0,
                jdbc.queryForObject("select count(*) from redemption", Integer.class));
    }

    @Test void invalidCartIsRejectedWithUsefulValidationError() throws Exception {
        publish(null, List.of());
        var response = post("{\"currencyCode\":\"USD\",\"items\":[{\"lineId\":\"l1\",\"productId\":\"p1\",\"quantity\":0,\"unitPriceMinor\":20}]}");
        org.junit.jupiter.api.Assertions.assertEquals(400, response.status());
        org.junit.jupiter.api.Assertions.assertEquals("INVALID_REQUEST", response.body().path("error").asText());
        org.junit.jupiter.api.Assertions.assertTrue(response.body().path("message").asText().contains("quantity"));
    }

    @Test void missingActiveRuleSetReturnsServiceUnavailable() throws Exception {
        var response = post("{\"currencyCode\":\"USD\",\"items\":[]}");
        org.junit.jupiter.api.Assertions.assertEquals(503, response.status());
        org.junit.jupiter.api.Assertions.assertEquals("NO_ACTIVE_RULE_SET", response.body().path("error").asText());
    }

    private PublishedRuleSet publish(UUID base, List<Promotion> promotions) {
        return publishing.publish(new RuleSetPublication(UUID.randomUUID(), base, "engine-v1",
                promotions.stream().map(p -> new RuleSetPromotion("business-" + p.id(), "Promotion", p)).toList(),
                List.of(), List.of()));
    }

    private record ApiResponse(int status, JsonNode body) { }
    private ApiResponse post(String body) throws Exception {
        var request = HttpRequest.newBuilder(URI.create(url("/api/quotes")))
                .header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build();
        var response = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        return new ApiResponse(response.statusCode(), mapper.readTree(response.body()));
    }

    private ApiResponse get(String path) throws Exception {
        var response = HttpClient.newHttpClient().send(HttpRequest.newBuilder(URI.create(url(path))).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        return new ApiResponse(response.statusCode(), mapper.readTree(response.body()));
    }
    private String url(String path) { return "http://localhost:" + port + path; }

    private static Promotion promotion(boolean oncePer30Days) {
        UUID id = UUID.randomUUID();
        return new Promotion(id, PromotionType.PERCENTAGE_DISCOUNT, 5, Optional.empty(),
                Instant.now().minusSeconds(3600), Instant.now().plusSeconds(3600), oncePer30Days,
                new PromotionConfiguration.PercentageDiscount(List.of(new PromotionConfiguration.Target(
                        PromotionConfiguration.TargetType.PRODUCT, "product-1")), 1500));
    }

    private static String request(String customer, long amount) {
        return """
                {"currencyCode":"USD","customerId":"%s","items":[{"lineId":"line-1","productId":"product-1","categoryId":"category-1","quantity":1,"unitPriceMinor":%d}]}
                """.formatted(customer, amount);
    }
}
