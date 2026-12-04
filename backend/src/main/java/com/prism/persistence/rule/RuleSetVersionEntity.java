package com.prism.persistence.rule;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "rule_set_version")
public class RuleSetVersionEntity {
    @Id
    private UUID id;
    @Column(name = "sequence")
    private Long sequence;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RuleSetState state;
    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
    @Column(name = "published_at")
    private Instant publishedAt;
    private String checksum;
    @Column(name = "evaluator_version")
    private String evaluatorVersion;

    protected RuleSetVersionEntity() { }

    public RuleSetVersionEntity(UUID id, Instant createdAt) {
        this.id = id;
        this.createdAt = createdAt;
        this.state = RuleSetState.DRAFT;
    }

    public void publish(long sequence, Instant publishedAt, String checksum, String evaluatorVersion) {
        this.sequence = sequence;
        this.publishedAt = publishedAt;
        this.checksum = checksum;
        this.evaluatorVersion = evaluatorVersion;
        this.state = RuleSetState.PUBLISHED;
    }

    public UUID getId() { return id; }
    public Long getSequence() { return sequence; }
    public RuleSetState getState() { return state; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getPublishedAt() { return publishedAt; }
    public String getChecksum() { return checksum; }
    public String getEvaluatorVersion() { return evaluatorVersion; }
}
