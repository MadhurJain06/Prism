package com.prism.persistence.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompositionDecision;
import com.prism.pricing.domain.PromotionConfiguration;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RulePublishingService {
    private final ActiveRuleSetRepository activeRuleSets;
    private final RuleSetVersionRepository ruleSetVersions;
    private final PromotionRepository promotions;
    private final PromotionVersionRepository promotionVersions;
    private final PromotionTargetRepository promotionTargets;
    private final PromotionCompatibilityRepository compatibilityDecisions;
    private final PromotionCompositionRepository compositionDecisions;
    private final ObjectMapper objectMapper;

    public RulePublishingService(ActiveRuleSetRepository activeRuleSets,
                                 RuleSetVersionRepository ruleSetVersions,
                                 PromotionRepository promotions,
                                 PromotionVersionRepository promotionVersions,
                                 PromotionTargetRepository promotionTargets,
                                 PromotionCompatibilityRepository compatibilityDecisions,
                                 PromotionCompositionRepository compositionDecisions,
                                 ObjectMapper objectMapper) {
        this.activeRuleSets = activeRuleSets;
        this.ruleSetVersions = ruleSetVersions;
        this.promotions = promotions;
        this.promotionVersions = promotionVersions;
        this.promotionTargets = promotionTargets;
        this.compatibilityDecisions = compatibilityDecisions;
        this.compositionDecisions = compositionDecisions;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public PublishedRuleSet publish(RuleSetPublication publication) {
        ActiveRuleSetEntity active = activeRuleSets.lockSingleton()
                .orElseThrow(() -> new IllegalStateException("active rule-set pointer is missing"));
        UUID currentBaseId = active.getVersion() == null ? null : active.getVersion().getId();
        if (!java.util.Objects.equals(publication.expectedBaseVersionId(), currentBaseId)) {
            throw new StaleRuleSetBaseException("rule-set base changed; reload and rebase before publishing");
        }
        validate(publication);
        if (ruleSetVersions.existsById(publication.ruleSetVersionId())) {
            throw new IllegalArgumentException("rule-set version ID already exists");
        }

        String checksum = checksum(publication);
        RuleSetVersionEntity version = ruleSetVersions.saveAndFlush(
                new RuleSetVersionEntity(publication.ruleSetVersionId(), Instant.now()));

        List<PromotionEntity> stablePromotionRows = new ArrayList<>();
        for (RuleSetPromotion item : publication.promotions()) {
            var existing = promotions.findById(item.promotion().id());
            if (existing.isPresent()) {
                if (!existing.get().getBusinessKey().equals(item.businessKey())) {
                    throw new IllegalArgumentException("stable promotion business key cannot change");
                }
                stablePromotionRows.add(existing.get());
            } else {
                stablePromotionRows.add(new PromotionEntity(item.promotion().id(), item.businessKey()));
            }
        }
        stablePromotionRows = promotions.saveAllAndFlush(stablePromotionRows);
        Map<UUID, PromotionEntity> stableById = new HashMap<>();
        stablePromotionRows.forEach(row -> stableById.put(row.getId(), row));

        List<PromotionVersionEntity> versionRows = new ArrayList<>();
        Map<UUID, PromotionVersionEntity> versionByPromotionId = new HashMap<>();
        for (RuleSetPromotion item : publication.promotions()) {
            Promotion promotion = item.promotion();
            var config = PromotionConfigurationCodec.encode(objectMapper, promotion.configuration());
            PromotionVersionEntity row = new PromotionVersionEntity(UUID.randomUUID(),
                    stableById.get(promotion.id()), version, item.name(), promotion, config);
            versionRows.add(row);
            versionByPromotionId.put(promotion.id(), row);
        }
        versionRows = promotionVersions.saveAllAndFlush(versionRows);
        versionByPromotionId.clear();
        versionRows.forEach(row -> versionByPromotionId.put(row.getPromotion().getId(), row));

        List<PromotionTargetEntity> targetRows = new ArrayList<>();
        for (RuleSetPromotion item : publication.promotions()) {
            PromotionVersionEntity promotionVersion = versionByPromotionId.get(item.promotion().id());
            for (PromotionConfiguration.Target target : targets(item.promotion().configuration())) {
                targetRows.add(new PromotionTargetEntity(promotionVersion, target.type().name(), target.id()));
            }
        }
        promotionTargets.saveAllAndFlush(targetRows);

        compatibilityDecisions.saveAllAndFlush(publication.compatibilityDecisions().stream()
                .map(decision -> new PromotionCompatibilityEntity(UUID.randomUUID(), version, decision)).toList());
        compositionDecisions.saveAllAndFlush(publication.compositionDecisions().stream()
                .map(decision -> new PromotionCompositionEntity(UUID.randomUUID(), version, decision)).toList());

        long sequence = Math.addExact(ruleSetVersions.maximumSequence(), 1);
        version.publish(sequence, Instant.now(), checksum, publication.evaluatorVersion());
        ruleSetVersions.flush();
        active.activate(version);
        return new PublishedRuleSet(version.getId(), sequence, checksum);
    }

    private static void validate(RuleSetPublication publication) {
        Map<UUID, Promotion> byId = new HashMap<>();
        for (RuleSetPromotion item : publication.promotions()) {
            if (byId.putIfAbsent(item.promotion().id(), item.promotion()) != null) {
                throw new IllegalArgumentException("duplicate stable promotion ID");
            }
        }

        Set<String> compatibilityKeys = new HashSet<>();
        Map<String, PromotionCompatibilityDecision.Decision> pairDecisions = new HashMap<>();
        for (PromotionCompatibilityDecision decision : publication.compatibilityDecisions()) {
            validatePair(publication.ruleSetVersionId(), byId, decision.ruleSetVersionId(),
                    decision.firstPromotionId(), decision.secondPromotionId());
            String key = pairKey(decision.firstPromotionId(), decision.secondPromotionId(), decision.overlapCase().name());
            if (!compatibilityKeys.add(key)) throw new IllegalArgumentException("duplicate compatibility decision");
            Promotion first = byId.get(decision.firstPromotionId());
            Promotion second = byId.get(decision.secondPromotionId());
            if (sameGroup(first, second) && decision.decision() != PromotionCompatibilityDecision.Decision.INCOMPATIBLE) {
                throw new IllegalArgumentException("promotions in the same exclusivity group are incompatible");
            }
            pairDecisions.put(key, decision.decision());
        }

        Set<String> compositionKeys = new HashSet<>();
        for (PromotionCompositionDecision decision : publication.compositionDecisions()) {
            validatePair(publication.ruleSetVersionId(), byId, decision.ruleSetVersionId(),
                    decision.firstPromotionId(), decision.secondPromotionId());
            String key = pairKey(decision.firstPromotionId(), decision.secondPromotionId(), decision.overlapCase().name());
            if (!compositionKeys.add(key)) throw new IllegalArgumentException("duplicate composition decision");
            if (pairDecisions.get(key) != PromotionCompatibilityDecision.Decision.COMPATIBLE) {
                throw new IllegalArgumentException("composition requires an explicit compatible decision for the same pair and overlap case");
            }
        }
    }

    private static void validatePair(UUID expectedVersionId, Map<UUID, Promotion> promotions,
                                     UUID decisionVersionId, UUID firstId, UUID secondId) {
        if (!expectedVersionId.equals(decisionVersionId)) {
            throw new IllegalArgumentException("decision belongs to a different rule-set version");
        }
        if (firstId.equals(secondId) || !promotions.containsKey(firstId) || !promotions.containsKey(secondId)) {
            throw new IllegalArgumentException("decision pair must contain two promotions in this publication");
        }
    }

    private static boolean sameGroup(Promotion first, Promotion second) {
        return first.exclusivityGroup().isPresent()
                && first.exclusivityGroup().equals(second.exclusivityGroup());
    }

    private static String pairKey(UUID first, UUID second, String overlap) {
        UUID a = first.compareTo(second) < 0 ? first : second;
        UUID b = first.compareTo(second) < 0 ? second : first;
        return a + ":" + b + ":" + overlap;
    }

    private static Set<PromotionConfiguration.Target> targets(PromotionConfiguration configuration) {
        Set<PromotionConfiguration.Target> result = new java.util.TreeSet<>(Comparator
                .comparing((PromotionConfiguration.Target target) -> target.type().name())
                .thenComparing(PromotionConfiguration.Target::id));
        if (configuration instanceof PromotionConfiguration.PercentageDiscount rule) result.addAll(rule.targets());
        else if (configuration instanceof PromotionConfiguration.FixedDiscount rule) result.addAll(rule.targets());
        else if (configuration instanceof PromotionConfiguration.BuyXGetY rule) {
            result.addAll(rule.qualifyingTargets());
            result.addAll(rule.rewardTargets());
        } else if (configuration instanceof PromotionConfiguration.BundlePricing rule) {
            rule.components().forEach(component -> result.add(component.target()));
        }
        return result;
    }

    private String checksum(RuleSetPublication publication) {
        try {
            List<ChecksumPromotion> orderedPromotions = canonicalPromotions(publication.promotions());
            List<PromotionCompatibilityDecision> orderedCompatibility = publication.compatibilityDecisions().stream()
                    .sorted(Comparator.comparing(PromotionCompatibilityDecision::firstPromotionId)
                            .thenComparing(PromotionCompatibilityDecision::secondPromotionId)
                            .thenComparing(PromotionCompatibilityDecision::overlapCase)
                            .thenComparing(PromotionCompatibilityDecision::decision)).toList();
            List<PromotionCompositionDecision> orderedComposition = publication.compositionDecisions().stream()
                    .sorted(Comparator.comparing(PromotionCompositionDecision::firstPromotionId)
                            .thenComparing(PromotionCompositionDecision::secondPromotionId)
                            .thenComparing(PromotionCompositionDecision::overlapCase)
                            .thenComparing(PromotionCompositionDecision::policy)).toList();
            byte[] canonical = objectMapper.writeValueAsBytes(new ChecksumInput(publication.evaluatorVersion(),
                    orderedPromotions, orderedCompatibility, orderedComposition));
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(canonical));
        } catch (Exception exception) {
            throw new IllegalStateException("Could not compute rule-set checksum", exception);
        }
    }

    private record ChecksumPromotion(String promotionId, String businessKey, String name, String type,
                                    int priority, String exclusivityGroup, String validFrom, String validUntil,
                                    boolean oncePerCustomerPer30Days, Object config) { }

    private record ChecksumInput(String evaluatorVersion, List<ChecksumPromotion> promotions,
                                 List<PromotionCompatibilityDecision> compatibility,
                                 List<PromotionCompositionDecision> composition) { }

    private List<ChecksumPromotion> canonicalPromotions(List<RuleSetPromotion> promotions) {
        return promotions.stream().sorted(Comparator.comparing(item -> item.promotion().id()))
                .map(item -> {
                    Promotion promotion = item.promotion();
                    return new ChecksumPromotion(promotion.id().toString(), item.businessKey(), item.name(),
                            promotion.type().name(), promotion.priority(), promotion.exclusivityGroup().orElse(null),
                            promotion.validFrom().toString(), promotion.validUntil().toString(),
                            promotion.oncePerCustomerPer30Days(),
                            PromotionConfigurationCodec.encode(objectMapper, promotion.configuration()));
                }).toList();
    }
}
