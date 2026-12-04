package com.prism.persistence.rule;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.pricing.domain.Promotion;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "promotion_version")
public class PromotionVersionEntity {
    @Id
    private UUID id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "promotion_id", nullable = false)
    private PromotionEntity promotion;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "rule_set_version_id", nullable = false)
    private RuleSetVersionEntity ruleSetVersion;
    @Column(nullable = false)
    private String name;
    @Column(nullable = false)
    private int priority;
    @Column(name = "exclusivity_group")
    private String exclusivityGroup;
    @Column(name = "valid_from", nullable = false)
    private Instant validFrom;
    @Column(name = "valid_until", nullable = false)
    private Instant validUntil;
    @Column(name = "rule_type", nullable = false)
    private String ruleType;
    @Column(name = "once_per_customer_per_30_days", nullable = false)
    private boolean oncePerCustomerPer30Days;
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "config", nullable = false, columnDefinition = "jsonb")
    private JsonNode config;

    protected PromotionVersionEntity() { }

    public PromotionVersionEntity(UUID id, PromotionEntity promotion, RuleSetVersionEntity ruleSetVersion,
                                  String name, Promotion domainPromotion, JsonNode config) {
        this.id = id;
        this.promotion = promotion;
        this.ruleSetVersion = ruleSetVersion;
        this.name = name;
        this.priority = domainPromotion.priority();
        this.exclusivityGroup = domainPromotion.exclusivityGroup().orElse(null);
        this.validFrom = domainPromotion.validFrom();
        this.validUntil = domainPromotion.validUntil();
        this.ruleType = domainPromotion.type().name();
        this.oncePerCustomerPer30Days = domainPromotion.oncePerCustomerPer30Days();
        this.config = config;
    }

    public Promotion toDomain(ObjectMapper mapper) {
        try {
            PromotionType type = PromotionType.valueOf(ruleType);
            PromotionConfiguration configuration = PromotionConfigurationCodec.decode(mapper, type, config);
            return new Promotion(promotion.getId(), type, priority, Optional.ofNullable(exclusivityGroup),
                    validFrom, validUntil, oncePerCustomerPer30Days, configuration);
        } catch (Exception exception) {
            throw new IllegalStateException("Persisted promotion configuration is invalid", exception);
        }
    }

    public UUID getId() { return id; }
    public PromotionEntity getPromotion() { return promotion; }
    public RuleSetVersionEntity getRuleSetVersion() { return ruleSetVersion; }
    public String getName() { return name; }
    public int getPriority() { return priority; }
    public String getExclusivityGroup() { return exclusivityGroup; }
    public Instant getValidFrom() { return validFrom; }
    public Instant getValidUntil() { return validUntil; }
    public String getRuleType() { return ruleType; }
    public boolean isOncePerCustomerPer30Days() { return oncePerCustomerPer30Days; }
    public JsonNode getConfig() { return config; }
}
