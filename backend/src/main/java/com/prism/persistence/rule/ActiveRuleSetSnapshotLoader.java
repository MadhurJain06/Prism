package com.prism.persistence.rule;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.pricing.domain.Promotion;
import java.util.Comparator;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ActiveRuleSetSnapshotLoader {
    private final ActiveRuleSetRepository activeRuleSets;
    private final PromotionVersionRepository promotionVersions;
    private final PromotionCompatibilityRepository compatibility;
    private final PromotionCompositionRepository composition;
    private final ObjectMapper objectMapper;

    public ActiveRuleSetSnapshotLoader(ActiveRuleSetRepository activeRuleSets,
            PromotionVersionRepository promotionVersions, PromotionCompatibilityRepository compatibility,
            PromotionCompositionRepository composition, ObjectMapper objectMapper) {
        this.activeRuleSets = activeRuleSets;
        this.promotionVersions = promotionVersions;
        this.compatibility = compatibility;
        this.composition = composition;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ActiveRuleSetSnapshot load() {
        var active = activeRuleSets.findSingletonWithVersion().orElseThrow(NoActiveRuleSetException::new);
        var version = active.getVersion();
        if (version == null || version.getState() != RuleSetState.PUBLISHED) throw new NoActiveRuleSetException();
        UUID versionId = version.getId();
        var promotions = promotionVersions.findByRuleSetVersionId(versionId).stream()
                .map(row -> row.toDomain(objectMapper)).sorted(Comparator.comparing(Promotion::id)).toList();
        return new ActiveRuleSetSnapshot(versionId, version.getSequence(), version.getEvaluatorVersion(),
                promotions, compatibility.findByRuleSetVersionId(versionId).stream().map(PromotionCompatibilityEntity::toDomain).toList(),
                composition.findByRuleSetVersionId(versionId).stream().map(PromotionCompositionEntity::toDomain).toList());
    }

    public static class NoActiveRuleSetException extends RuntimeException {
        public NoActiveRuleSetException() { super("No published active rule set is available"); }
    }
}
