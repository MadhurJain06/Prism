package com.prism.persistence.quote;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Table(name = "quote")
public class QuoteEntity {
    @Id private UUID id;
    @Column(name = "customer_id") private String customerId;
    @Column(name = "currency_code", nullable = false) private String currencyCode;
    @Column(name = "created_at", nullable = false) private Instant createdAt;
    @Column(name = "expires_at", nullable = false) private Instant expiresAt;
    @Column(name = "rule_set_version_id", nullable = false) private UUID ruleSetVersionId;
    @Column(name = "evaluator_version", nullable = false) private String evaluatorVersion;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "input_snapshot", nullable = false, columnDefinition = "jsonb") private JsonNode inputSnapshot;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "result_snapshot", nullable = false, columnDefinition = "jsonb") private JsonNode resultSnapshot;
    @JdbcTypeCode(SqlTypes.JSON) @Column(name = "explanation_snapshot", nullable = false, columnDefinition = "jsonb") private JsonNode explanationSnapshot;

    protected QuoteEntity() { }

    public QuoteEntity(UUID id, String customerId, String currencyCode, Instant createdAt, Instant expiresAt,
                       UUID ruleSetVersionId, String evaluatorVersion, JsonNode inputSnapshot,
                       JsonNode resultSnapshot, JsonNode explanationSnapshot) {
        this.id = id;
        this.customerId = customerId;
        this.currencyCode = currencyCode;
        this.createdAt = createdAt;
        this.expiresAt = expiresAt;
        this.ruleSetVersionId = ruleSetVersionId;
        this.evaluatorVersion = evaluatorVersion;
        this.inputSnapshot = inputSnapshot;
        this.resultSnapshot = resultSnapshot;
        this.explanationSnapshot = explanationSnapshot;
    }

    public UUID getId() { return id; }
    public String getCustomerId() { return customerId; }
    public String getCurrencyCode() { return currencyCode; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getExpiresAt() { return expiresAt; }
    public UUID getRuleSetVersionId() { return ruleSetVersionId; }
    public String getEvaluatorVersion() { return evaluatorVersion; }
    public JsonNode getInputSnapshot() { return inputSnapshot; }
    public JsonNode getResultSnapshot() { return resultSnapshot; }
    public JsonNode getExplanationSnapshot() { return explanationSnapshot; }
}
