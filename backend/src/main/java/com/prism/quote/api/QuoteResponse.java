package com.prism.quote.api;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record QuoteResponse(UUID id, String currencyCode, Instant createdAt, Instant expiresAt,
                            UUID ruleSetVersionId, String evaluatorVersion,
                            Map<String, Object> input, Map<String, Object> result,
                            Map<String, Object> explanations) { }
