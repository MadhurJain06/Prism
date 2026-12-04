package com.prism.persistence.rule;

import com.prism.pricing.domain.PromotionCompatibilityDecision;
import com.prism.pricing.domain.PromotionCompositionDecision;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "promotion_composition")
public class PromotionCompositionEntity {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_set_version_id", nullable = false)
    private RuleSetVersionEntity ruleSetVersion;
    @Column(name = "promotion_a_id", nullable = false)
    private UUID promotionAId;
    @Column(name = "promotion_b_id", nullable = false)
    private UUID promotionBId;
    @Enumerated(EnumType.STRING)
    @Column(name = "overlap_case", nullable = false)
    private PromotionCompatibilityDecision.OverlapCase overlapCase;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private PromotionCompositionDecision.Policy policy;

    protected PromotionCompositionEntity() { }

    public PromotionCompositionEntity(UUID id, RuleSetVersionEntity ruleSetVersion,
                                      PromotionCompositionDecision decision) {
        this.id = id;
        this.ruleSetVersion = ruleSetVersion;
        UUID firstId = decision.firstPromotionId();
        UUID secondId = decision.secondPromotionId();
        this.promotionAId = firstId.toString().compareTo(secondId.toString()) < 0 ? firstId : secondId;
        this.promotionBId = firstId.toString().compareTo(secondId.toString()) < 0 ? secondId : firstId;
        this.overlapCase = decision.overlapCase();
        this.policy = decision.policy();
    }

    public PromotionCompositionDecision toDomain() {
        return new PromotionCompositionDecision(ruleSetVersion.getId(), promotionAId, promotionBId,
                overlapCase, policy);
    }
}
