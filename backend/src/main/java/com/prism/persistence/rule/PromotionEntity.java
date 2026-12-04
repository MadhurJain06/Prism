package com.prism.persistence.rule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "promotion")
public class PromotionEntity {
    @Id
    private UUID id;
    @Column(name = "business_key", nullable = false, unique = true)
    private String businessKey;

    protected PromotionEntity() { }

    public PromotionEntity(UUID id, String businessKey) {
        this.id = id;
        this.businessKey = businessKey;
    }

    public UUID getId() { return id; }
    public String getBusinessKey() { return businessKey; }
}
