package com.prism.quote.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.prism.persistence.quote.QuoteEntity;
import com.prism.persistence.quote.QuoteLineEntity;
import com.prism.persistence.quote.QuoteLineRepository;
import com.prism.persistence.quote.QuoteRepository;
import com.prism.persistence.rule.ActiveRuleSetSnapshot;
import com.prism.persistence.rule.ActiveRuleSetSnapshotLoader;
import com.prism.pricing.PromotionApplicationEvaluator;
import com.prism.pricing.PromotionEligibilityEvaluator;
import com.prism.pricing.PricingOptimizer;
import com.prism.pricing.domain.Cart;
import com.prism.pricing.domain.CartItem;
import com.prism.pricing.domain.PricingCandidate;
import com.prism.pricing.domain.PricingContext;
import com.prism.pricing.domain.PriorityDirection;
import com.prism.pricing.domain.PromotionEligibility;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class QuoteService {
    private final ActiveRuleSetSnapshotLoader snapshotLoader;
    private final QuoteRepository quotes;
    private final QuoteLineRepository quoteLines;
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;
    private final PromotionEligibilityEvaluator eligibility = new PromotionEligibilityEvaluator();
    private final PromotionApplicationEvaluator application = new PromotionApplicationEvaluator();
    private final PricingOptimizer optimizer = new PricingOptimizer();
    private final Duration quoteTtl;
    private final long searchBudget;
    private final Optional<PriorityDirection> priorityDirection;

    public QuoteService(ActiveRuleSetSnapshotLoader snapshotLoader, QuoteRepository quotes,
            QuoteLineRepository quoteLines, JdbcTemplate jdbc, ObjectMapper mapper,
            @Value("${prism.quote.ttl:PT15M}") Duration quoteTtl,
            @Value("${prism.pricing.search-state-budget:250000}") long searchBudget,
            @Value("${prism.pricing.priority-direction:}") String priorityDirection) {
        this.snapshotLoader = snapshotLoader;
        this.quotes = quotes;
        this.quoteLines = quoteLines;
        this.jdbc = jdbc;
        this.mapper = mapper;
        if (quoteTtl.isZero() || quoteTtl.isNegative()) throw new IllegalArgumentException("quote TTL must be positive");
        if (searchBudget <= 0) throw new IllegalArgumentException("search-state-budget must be positive");
        this.quoteTtl = quoteTtl;
        this.searchBudget = searchBudget;
        this.priorityDirection = priorityDirection.isBlank()
                ? Optional.empty() : Optional.of(PriorityDirection.valueOf(priorityDirection));
    }

    @Transactional
    public QuoteResponse create(CreateQuoteRequest request) {
        Cart cart = validateAndBuildCart(request);
        ActiveRuleSetSnapshot snapshot = snapshotLoader.load();
        Instant now = Instant.now();
        Optional<String> customer = Optional.ofNullable(request.customerId());
        PricingContext context = eligibilityContext(customer, snapshot, now);
        List<PricingCandidate> candidates = new ArrayList<>();
        List<PromotionEligibility> rejected = new ArrayList<>();
        for (var promotion : snapshot.promotions()) {
            PromotionEligibility evaluated = eligibility.evaluate(promotion, cart, context);
            if (evaluated.eligible()) {
                candidates.add(new PricingCandidate(promotion, application.apply(promotion, cart, evaluated)));
            } else {
                rejected.add(evaluated);
            }
        }
        var optimized = optimizer.optimize(snapshot.id(), cart, candidates, snapshot.compatibility(),
                snapshot.composition(), priorityDirection, searchBudget);
        if (optimized.outcome() != com.prism.pricing.domain.PricingOptimizationResult.Outcome.SUCCESS) {
            throw new PricingRequestException(optimized.outcome().name());
        }
        var combination = optimized.selectedCombination().orElseThrow();
        Map<String, Long> lineDiscounts = combination.lineDiscountAllocationsMinor();
        ObjectNode result = mapper.createObjectNode();
        result.put("currencyCode", cart.currencyCode());
        result.put("originalTotalMinor", combination.originalTotalMinor());
        result.put("discountMinor", combination.totalDiscountMinor());
        result.put("finalTotalMinor", combination.finalTotalMinor());
        result.put("orderLevelDiscountMinor", combination.orderLevelDiscountMinor());
        result.set("lineDiscountAllocationsMinor", mapper.valueToTree(lineDiscounts));
        result.set("selectedPromotions", mapper.valueToTree(combination.selectedPromotionApplications()));

        ObjectNode explanations = mapper.createObjectNode();
        explanations.set("ineligiblePromotions", mapper.valueToTree(rejected));
        explanations.set("rejectedPairs", mapper.valueToTree(optimized.rejectedPairs()));
        explanations.set("notSelected", mapper.valueToTree(optimized.rejectedCandidates()));
        explanations.put("visitedStates", optimized.visitedStates());
        explanations.put("status", combination.status().name());

        UUID quoteId = UUID.randomUUID();
        Instant expiresAt = now.plus(quoteTtl);
        JsonNode input = mapper.valueToTree(request);
        QuoteEntity saved = quotes.saveAndFlush(new QuoteEntity(quoteId, request.customerId(), cart.currencyCode(), now,
                expiresAt, snapshot.id(), snapshot.evaluatorVersion(), input, result, explanations));
        quoteLines.saveAll(cart.items().stream().map(item -> new QuoteLineEntity(UUID.randomUUID(), quoteId,
                item.lineId(), item.productId(), item.categoryId().orElse(null), item.quantity(), item.unitPriceMinor(),
                lineDiscounts.getOrDefault(item.lineId(), 0L), item.lineTotalMinor())).toList());
        return response(saved);
    }

    @Transactional(readOnly = true)
    public QuoteResponse get(UUID id) {
        return quotes.findById(id).map(this::response).orElseThrow(QuoteNotFoundException::new);
    }

    private PricingContext eligibilityContext(Optional<String> customer, ActiveRuleSetSnapshot snapshot, Instant now) {
        if (customer.isEmpty()) return new PricingContext(customer, now, 0, Map.of());
        String id = customer.orElseThrow();
        var month = YearMonth.from(now.atZone(ZoneOffset.UTC));
        Instant start = month.atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant end = month.plusMonths(1).atDay(1).atStartOfDay(ZoneOffset.UTC).toInstant();
        Integer visits = jdbc.queryForObject("select count(*) from customer_visit where customer_id = ? and visited_at >= ? and visited_at < ?",
                Integer.class, id, OffsetDateTime.ofInstant(start, ZoneOffset.UTC),
                OffsetDateTime.ofInstant(end, ZoneOffset.UTC));
        List<UUID> limited = snapshot.promotions().stream().filter(p -> p.oncePerCustomerPer30Days()).map(p -> p.id()).toList();
        Map<UUID, Instant> redemptions = new HashMap<>();
        if (!limited.isEmpty()) {
            String placeholders = String.join(",", java.util.Collections.nCopies(limited.size(), "?"));
            List<Map<String, Object>> rows = jdbc.queryForList("select promotion_id, max(redeemed_at) as redeemed_at from redemption where customer_id = ? and promotion_id in (" + placeholders + ") and redeemed_at > ? group by promotion_id",
                    concat(List.of(id), limited, List.of(OffsetDateTime.ofInstant(
                            now.minus(Duration.ofDays(30)), ZoneOffset.UTC))).toArray());
            for (var row : rows) {
                Object redeemedAt = row.get("redeemed_at");
                Instant timestamp = redeemedAt instanceof OffsetDateTime offset
                        ? offset.toInstant() : ((java.sql.Timestamp) redeemedAt).toInstant();
                redemptions.put((UUID) row.get("promotion_id"), timestamp);
            }
        }
        return new PricingContext(customer, now, visits == null ? 0 : visits, redemptions);
    }

    private static List<Object> concat(List<?> first, List<?> second, List<?> third) {
        ArrayList<Object> all = new ArrayList<>(first.size() + second.size() + third.size());
        all.addAll(first); all.addAll(second); all.addAll(third); return all;
    }

    private static Cart validateAndBuildCart(CreateQuoteRequest request) {
        if (request == null) throw new IllegalArgumentException("request body is required");
        if (request.currencyCode() == null) throw new IllegalArgumentException("currencyCode is required");
        if (request.items() == null) throw new IllegalArgumentException("items is required");
        if (request.customerId() != null && request.customerId().isBlank()) throw new IllegalArgumentException("customerId must not be blank");
        List<CartItem> items = new ArrayList<>();
        for (var line : request.items()) {
            if (line == null) throw new IllegalArgumentException("cart item must not be null");
            if (line.lineId() == null || line.lineId().isBlank()) throw new IllegalArgumentException("lineId is required");
            if (line.productId() == null || line.productId().isBlank()) throw new IllegalArgumentException("productId is required");
            if (line.categoryId() != null && line.categoryId().isBlank()) throw new IllegalArgumentException("categoryId must not be blank");
            if (line.quantity() == null || line.quantity() <= 0) throw new IllegalArgumentException("quantity must be positive");
            if (line.unitPriceMinor() == null || line.unitPriceMinor() < 0) throw new IllegalArgumentException("unitPriceMinor must be nonnegative");
            items.add(new CartItem(line.lineId(), line.productId(), Optional.ofNullable(line.categoryId()), line.quantity(), line.unitPriceMinor()));
        }
        try {
            return new Cart(request.currencyCode(), items);
        } catch (RuntimeException exception) {
            if (exception instanceof IllegalArgumentException || exception instanceof NullPointerException) {
                throw new IllegalArgumentException("invalid cart: " + exception.getMessage(), exception);
            }
            throw exception;
        }
    }

    private QuoteResponse response(QuoteEntity quote) {
        return new QuoteResponse(quote.getId(), quote.getCurrencyCode(), quote.getCreatedAt(), quote.getExpiresAt(),
                quote.getRuleSetVersionId(), quote.getEvaluatorVersion(), asMap(quote.getInputSnapshot()),
                asMap(quote.getResultSnapshot()), asMap(quote.getExplanationSnapshot()));
    }

    private Map<String, Object> asMap(JsonNode snapshot) {
        Map<String, Object> result = new LinkedHashMap<>();
        snapshot.fields().forEachRemaining(field -> result.put(field.getKey(), plainValue(field.getValue())));
        return result;
    }

    private Object plainValue(JsonNode value) {
        if (value.isObject()) return asMap(value);
        if (value.isArray()) {
            List<Object> values = new ArrayList<>(value.size());
            value.forEach(element -> values.add(plainValue(element)));
            return values;
        }
        if (value.isNumber()) return value.numberValue();
        if (value.isBoolean()) return value.booleanValue();
        if (value.isTextual()) return value.textValue();
        return null;
    }

    public static class QuoteNotFoundException extends RuntimeException { }
    public static class PricingRequestException extends RuntimeException {
        private final String code;
        public PricingRequestException(String code) { this.code = code; }
        public String code() { return code; }
    }
}
