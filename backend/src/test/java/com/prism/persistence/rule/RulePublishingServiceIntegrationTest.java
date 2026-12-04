package com.prism.persistence.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompositionDecision;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionType;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class RulePublishingServiceIntegrationTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired RulePublishingService publishingService;
    @Autowired RuleSetVersionRepository versions;
    @Autowired PromotionVersionRepository promotionVersions;
    @Autowired PromotionTargetRepository targets;
    @Autowired PromotionCompatibilityRepository compatibility;
    @Autowired PromotionCompositionRepository composition;
    @Autowired ObjectMapper objectMapper;
    @Autowired JdbcTemplate jdbc;

    @BeforeEach
    void resetSchemaData() {
        jdbc.execute("TRUNCATE promotion, rule_set_version CASCADE");
        jdbc.update("INSERT INTO active_rule_set (singleton, version_id) VALUES (TRUE, NULL)");
    }

    @Test
    void publishesCompleteVersionAndMovesPointer() {
        RuleSetPublication publication = pairedPublication(null);

        PublishedRuleSet result = publishingService.publish(publication);

        assertEquals(1, result.sequence());
        assertEquals(RuleSetState.PUBLISHED, versions.findById(result.ruleSetVersionId()).orElseThrow().getState());
        assertEquals(2, promotionVersions.findByRuleSetVersionId(result.ruleSetVersionId()).size());
        assertEquals(2, targets.count());
        assertEquals(1, compatibility.findByRuleSetVersionId(result.ruleSetVersionId()).size());
        assertEquals(1, composition.findByRuleSetVersionId(result.ruleSetVersionId()).size());
        assertEquals(publication.compatibilityDecisions(), compatibility
                .findByRuleSetVersionId(result.ruleSetVersionId()).stream()
                .map(PromotionCompatibilityEntity::toDomain).toList());
        assertEquals(publication.compositionDecisions(), composition
                .findByRuleSetVersionId(result.ruleSetVersionId()).stream()
                .map(PromotionCompositionEntity::toDomain).toList());
        assertEquals(result.ruleSetVersionId(), jdbc.queryForObject(
                "SELECT version_id FROM active_rule_set WHERE singleton", UUID.class));
        assertNotNull(result.checksum());
        Promotion restored = promotionVersions.findByRuleSetVersionId(result.ruleSetVersionId()).getFirst()
                .toDomain(objectMapper);
        assertTrue(restored.oncePerCustomerPer30Days());
    }

    @Test
    void rejectsStaleBaseWithoutPublishing() {
        PublishedRuleSet first = publishingService.publish(singlePublication(null));

        assertThrows(StaleRuleSetBaseException.class,
                () -> publishingService.publish(singlePublication(null)));

        assertEquals(first.ruleSetVersionId(), jdbc.queryForObject(
                "SELECT version_id FROM active_rule_set WHERE singleton", UUID.class));
        assertEquals(1, versions.count());
    }

    @Test
    void rollsBackVersionAndStablePromotionsWhenUniqueBusinessKeyFails() {
        UUID rulesId = UUID.randomUUID();
        RuleSetPublication duplicateBusinessKey = new RuleSetPublication(rulesId, null, "engine-1",
                List.of(new RuleSetPromotion("same-key", "one", promotion(UUID.randomUUID(), false)),
                        new RuleSetPromotion("same-key", "two", promotion(UUID.randomUUID(), false))),
                List.of(), List.of());

        assertThrows(DataAccessException.class, () -> publishingService.publish(duplicateBusinessKey));

        assertEquals(0, versions.count());
        assertEquals(0, jdbc.queryForObject("SELECT count(*) FROM promotion", Integer.class));
        assertEquals(null, jdbc.queryForObject(
                "SELECT version_id FROM active_rule_set WHERE singleton", UUID.class));
    }

    @Test
    void databaseRejectsChangesToPublishedRulesAndDecisions() {
        PublishedRuleSet result = publishingService.publish(pairedPublication(null));
        UUID promotionVersionId = promotionVersions.findByRuleSetVersionId(result.ruleSetVersionId()).getFirst().getId();

        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE rule_set_version SET checksum = 'changed' WHERE id = ?", result.ruleSetVersionId()));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE promotion_version SET priority = priority + 1 WHERE id = ?", promotionVersionId));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE promotion_compatibility SET decision = decision WHERE rule_set_version_id = ?",
                result.ruleSetVersionId()));
        assertThrows(DataAccessException.class, () -> jdbc.update(
                "UPDATE promotion_composition SET policy = policy WHERE rule_set_version_id = ?",
                result.ruleSetVersionId()));
    }

    @Test
    void concurrentPublishersWithSameBaseProduceOneWinner() throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<String> first = executor.submit(() -> racePublish(ready, start));
            Future<String> second = executor.submit(() -> racePublish(ready, start));
            ready.await();
            start.countDown();

            List<String> results = List.of(first.get(), second.get());
            assertEquals(1, results.stream().filter("PUBLISHED"::equals).count());
            assertEquals(1, results.stream().filter("STALE"::equals).count());
            assertEquals(1, versions.count());
        } finally {
            executor.shutdownNow();
        }
    }

    private String racePublish(CountDownLatch ready, CountDownLatch start) throws Exception {
        ready.countDown();
        start.await();
        try {
            publishingService.publish(singlePublication(null));
            return "PUBLISHED";
        } catch (StaleRuleSetBaseException expected) {
            return "STALE";
        }
    }

    private static RuleSetPublication singlePublication(UUID base) {
        return new RuleSetPublication(UUID.randomUUID(), base, "engine-1",
                List.of(new RuleSetPromotion("business-" + UUID.randomUUID(), "promotion", promotion(UUID.randomUUID(), false))),
                List.of(), List.of());
    }

    private static RuleSetPublication pairedPublication(UUID base) {
        UUID version = UUID.randomUUID();
        Promotion first = promotion(UUID.randomUUID(), true);
        Promotion second = promotion(UUID.randomUUID(), false);
        PromotionCompatibilityDecision compatible = new PromotionCompatibilityDecision(version,
                first.id(), second.id(), PromotionCompatibilityDecision.OverlapCase.OVERLAPPING_LINES,
                PromotionCompatibilityDecision.Decision.COMPATIBLE);
        PromotionCompositionDecision additive = new PromotionCompositionDecision(version,
                first.id(), second.id(), PromotionCompatibilityDecision.OverlapCase.OVERLAPPING_LINES,
                PromotionCompositionDecision.Policy.ADDITIVE_CAPPED);
        return new RuleSetPublication(version, base, "engine-1",
                List.of(new RuleSetPromotion("business-" + first.id(), "first", first),
                        new RuleSetPromotion("business-" + second.id(), "second", second)),
                List.of(compatible), List.of(additive));
    }

    private static Promotion promotion(UUID id, boolean oncePer30Days) {
        return new Promotion(id, PromotionType.PERCENTAGE_DISCOUNT, 10, Optional.empty(),
                Instant.parse("2026-01-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"),
                oncePer30Days, new PromotionConfiguration.PercentageDiscount(List.of(
                new PromotionConfiguration.Target(PromotionConfiguration.TargetType.PRODUCT, "product-" + id)), 1500));
    }
}
