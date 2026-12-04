package com.prism.persistence.rule;

import com.prism.pricing.domain.PromotionCompatibilityDecision;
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
@Table(name = "promotion_compatibility")
public class PromotionCompatibilityEntity {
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
    private PromotionCompatibilityDecision.Decision decision;

    protected PromotionCompatibilityEntity() { }

    public PromotionCompatibilityEntity(UUID id, RuleSetVersionEntity ruleSetVersion,
                                        PromotionCompatibilityDecision decision) {
        this.id = id;
        this.ruleSetVersion = ruleSetVersion;
        UUID firstId = decision.firstPromotionId();
        UUID secondId = decision.secondPromotionId();
        this.promotionAId = firstId.toString().compareTo(secondId.toString()) < 0 ? firstId : secondId;
        this.promotionBId = firstId.toString().compareTo(secondId.toString()) < 0 ? secondId : firstId;
        this.overlapCase = decision.overlapCase();
        this.decision = decision.decision();
    }

    public PromotionCompatibilityDecision toDomain() {
        return new PromotionCompatibilityDecision(ruleSetVersion.getId(), promotionAId, promotionBId,
                overlapCase, decision);
    }
}
