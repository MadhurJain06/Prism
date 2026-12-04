package com.prism.persistence.rule;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;

@Embeddable
public class PromotionTargetKey implements Serializable {
    @Column(name = "promotion_version_id")
    private UUID promotionVersionId;
    @Column(name = "target_type")
    private String targetType;
    @Column(name = "target_id")
    private String targetId;

    protected PromotionTargetKey() { }

    public PromotionTargetKey(UUID promotionVersionId, String targetType, String targetId) {
        this.promotionVersionId = promotionVersionId;
        this.targetType = targetType;
        this.targetId = targetId;
    }

    @Override public boolean equals(Object other) {
        if (this == other) return true;
        if (!(other instanceof PromotionTargetKey that)) return false;
        return Objects.equals(promotionVersionId, that.promotionVersionId)
                && Objects.equals(targetType, that.targetType) && Objects.equals(targetId, that.targetId);
    }

    @Override public int hashCode() { return Objects.hash(promotionVersionId, targetType, targetId); }
}
