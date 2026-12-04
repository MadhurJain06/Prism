# Prism architecture and data model

## Component boundaries and implementation status

Prism is one modular Spring Boot application. The current quote path and rule publishing service are shown below; checkout, redemption, sale and return workflows are schema/design boundaries only.

```mermaid
flowchart LR
  UI["React/Vite UI"] -->|"/api/quotes"| API["Spring HTTP adapters<br/>health + quote create/retrieve"]
  API --> QS["Quote service<br/>snapshot, price, store"]
  QS --> SNAP["Active rule snapshot loader"]
  SNAP --> DB[("PostgreSQL")]
  QS --> PE["Pricing domain<br/>eligibility, applications,<br/>compatibility, composition, optimizer"]
  PE --> QS
  PUB["RulePublishingService<br/>Java service; no REST API"] --> DB
  DB -. "future workflow tables" .-> SALE["Checkout, redemption,<br/>sale allocation and returns"]
```

The API currently implements `GET /api/health`, `POST /api/quotes`, and `GET /api/quotes/{id}`. Rule publishing is an internal Java service, not an HTTP API. A quote request loads the active snapshot once; snapshots are not cached across requests. PostgreSQL is the source of truth.

## PostgreSQL schema

V1 and V2 define 15 tables. Money is `BIGINT` in integer minor units, rates use basis points, internal IDs use UUID, external identifiers use `TEXT`, and instants use `TIMESTAMPTZ`. Checks enforce positive quantities, nonnegative money, validity windows, canonical pair ordering and lifecycle/state values. FKs use restrictive deletion where historical references must remain. Quote snapshots are JSONB.

| Tables | Stored data and safeguards |
|---|---|
| `rule_set_version`, `active_rule_set` | Version UUID, unique published sequence, lifecycle state, checksum/evaluator version and the singleton active pointer. The pointer may initially be null. |
| `promotion`, `promotion_version`, `promotion_target` | Stable promotion ID/business key; rule-version-specific metadata, validity, type and JSONB configuration; normalized product/category targets. Version/promotion pair is unique. |
| `promotion_compatibility`, `promotion_composition` | Rule-version-scoped canonical promotion pairs, overlap case, compatibility decision and `ADDITIVE_CAPPED` policy. Unique per pair/case; composition migration is V2. |
| `customer_visit`, `customer_promotion_guard`, `redemption` | Completed-sale visit key; per-customer/promotion guard key; redemption sale/idempotency keys and lookup index. The quote path reads visit and redemption history; it does not write these rows. |
| `quote`, `quote_line` | Customer/currency, expiry, pinned rule/evaluator versions, input/result/explanation snapshots and line details. Quote creation writes quote and lines in one transaction. |
| `sale_line_allocation`, `return_record`, `return_line` | Original and cumulative sale/return quantities and discounts; unique return idempotency key, restrictive references and checks preventing over-return/refund. These tables have no application persistence workflow yet. |

PostgreSQL triggers reject updates/deletes to published rule-set versions and changes to their child rules/decisions. Draft rows can be changed at the database level, but the current publishing service accepts a complete snapshot and publishes it atomically; there is no draft-management API or workflow.

## Publishing, quotes and pricing

`RulePublishingService.publish` runs in one transaction. It locks the active pointer before validating the expected base version and assigning the next sequence, stores the version and all children, marks it published, then updates the pointer. Competing publishers serialize; a stale base fails. Any exception rolls the transaction back. Previously published versions remain immutable. The application currently has no rule-publishing endpoint.

Quote creation reads one active snapshot, checks eligibility, calculates single-promotion applications, and sends combinations through the compatibility evaluator, composition evaluator and exact optimizer. It stores the original request and result/explanation snapshots with the rule-set ID and `evaluator_version`. `GET` returns that stored result; computational historical replay, checkout validation, and evaluator-version availability management are not implemented. The default quote TTL is 15 minutes; retrieval does not enforce expiry. Quotes neither reserve nor consume redemptions.

The optimizer uses deterministic include-first exact branch-and-bound, ordering candidates by descending individual discount then promotion UUID. It composes candidates only through the existing evaluators. Same non-null exclusivity groups are incompatible; otherwise each multi-promotion pair needs an explicit compatible decision and explicit composition policy. Missing or incompatible decisions reject the whole combination. `ADDITIVE_CAPPED` sums line discounts capped at original line values, then order discounts capped at the remaining cart total. Single promotions need no pair decision.

The safe lower bound subtracts the sum of remaining single-candidate discount upper bounds from the current total, floored at zero. Conflicts and caps can only reduce actual savings, so this bound cannot exceed the best attainable final total. It prunes only when `lowerBound > incumbentTotal`; equality is explored. Every visited state, including root and terminal states, counts against a deterministic budget. Exhaustion returns `PRICING_SEARCH_BUDGET_EXCEEDED` without an incumbent. Results rank by lowest total, fewest promotions, sorted priority vector (lexicographically according to configured `LOWER_FIRST` or `HIGHER_FIRST`), then sorted stable promotion IDs. The direction is optional; if a tie needs priority comparison and it is absent, pricing returns `UNRESOLVED_PRIORITY`.

Order discounts remain distinct from line discounts in pricing results. `OrderLevelDiscountAllocator` provides proportional integer largest-remainder allocation with line-ID tie-breaking, but quote persistence currently stores the combination's line-level allocations and does not invoke this allocator for order-level amounts. Sale/return persistence does not yet use those allocations. The domain `ReturnRefundCalculator` is also standalone; it does not prevent duplicate persisted returns.

## Eligibility, transactions and limits

Promotion validity is start-inclusive/end-exclusive. Percentage calculations use integer basis points and round down to a minor unit; fixed discounts apply per eligible unit and are capped at unit price. Combination compatibility is never inferred from different/null exclusivity groups. Missing pair decisions remain unresolved.

For Nth-visit eligibility, the quote service counts `customer_visit` rows in the current UTC calendar month and evaluates `completed count + 1` as the proposed visit. This assumes the quote is for the next completed visit; visit writes on completed sale are not implemented. Rolling once-per-30-days eligibility reads the latest redemption over the preceding 30×24 hours; actual redemption insertion, guard-row locking and duplicate-sale handling are not implemented. The schema provides the keys and guard table, but no checkout/redemption transaction service exists.

## Failure handling, assumptions and exclusions

Invalid quote input returns HTTP 400, missing quote HTTP 404, missing active rules HTTP 503, and optimizer errors HTTP 422. Pricing fails closed on unresolved combinations or search-budget exhaustion. Publishing rolls back on validation, stale-base or persistence failure. Database outage prevents quote/publish work. The API has no auth; do not expose it beyond trusted local development without adding an access-control design.

Assessment details not fully specified remain assumptions: UTC calendar month for visits; the quote represents the next visit (`count + 1`); basis-point rounding is down; percentage/fixed mechanics follow the approved domain rules. Priority direction must be configured when needed; no default direction is assumed. Pair compatibility and composition must be explicit; unspecified overlapping combinations are rejected. The p95 target (under 50 ms for 30 lines, 500 active rules and 200 requests/second) is unbenchmarked and must not be claimed as met.

Deliberate exclusions include authentication, catalog/customer integrations, checkout, completed-sale/redemption recording, persisted return/refund workflows, payment/refund execution, Redis, Kafka, Kubernetes and microservices.
