package com.prism.persistence.rule;

import java.util.UUID;

public record PublishedRuleSet(UUID ruleSetVersionId, long sequence, String checksum) { }
