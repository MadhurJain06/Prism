package com.prism.persistence.rule;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "active_rule_set")
public class ActiveRuleSetEntity {
    @Id
    private Boolean singleton;
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "version_id")
    private RuleSetVersionEntity version;

    protected ActiveRuleSetEntity() { }

    public Boolean getSingleton() { return singleton; }
    public RuleSetVersionEntity getVersion() { return version; }
    public void activate(RuleSetVersionEntity version) { this.version = version; }
}
