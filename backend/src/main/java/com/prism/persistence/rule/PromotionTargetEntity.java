package com.prism.persistence.rule;

import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.MapsId;
import jakarta.persistence.Table;

@Entity
@Table(name = "promotion_target")
public class PromotionTargetEntity {
    @EmbeddedId
    private PromotionTargetKey id;
    @MapsId("promotionVersionId")
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "promotion_version_id", nullable = false)
    private PromotionVersionEntity promotionVersion;

    protected PromotionTargetEntity() { }

    public PromotionTargetEntity(PromotionVersionEntity promotionVersion, String targetType, String targetId) {
        this.id = new PromotionTargetKey(promotionVersion.getId(), targetType, targetId);
        this.promotionVersion = promotionVersion;
    }
}
