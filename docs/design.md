# Prism P3 architecture and data model

## Components

One Spring Boot application; domain packages define future boundaries. `/api/health` remains the only implemented API. No business logic or other endpoints are added here.

```mermaid
flowchart LR
  API["HTTP adapters<br/>health exists; future APIs"]
  PROMO["Promotion module<br/>draft and publish"]
  QUOTE["Quote module<br/>snapshot and replay"]
  PRICE["Pricing module<br/>request orchestration"]
  ENGINE["Pricing engine<br/>deterministic calculation"]
  REDEEM["Redemption module<br/>limits and ledger"]
  SNAP["Rule snapshot loader<br/>compile by version"]
  DB[("PostgreSQL<br/>rules, pointer, quotes,<br/>visits, sales and returns")]

  API --> PROMO
  API --> QUOTE
  API --> REDEEM
  PROMO --> DB
  QUOTE --> PRICE
  PRICE --> SNAP
  SNAP --> DB
  SNAP --> ENGINE
  ENGINE --> PRICE
  PRICE --> DB
  REDEEM --> DB
```

PostgreSQL is authoritative. Each request reads one active version; replicas may cache immutable snapshots by ID. Atomic publication gives each request a complete old or new version.

## Data model

Money uses integer minor units (`BIGINT`), percentages basis points, one ISO currency per quote, and positive integer quantities. Apply FKs, `NOT NULL`, unique keys and checks for amounts, windows, percentages and states.

Schema conventions for V1: internal entity IDs use UUID; customer, sale, line, business and idempotency identifiers use `TEXT`; timestamps use `TIMESTAMPTZ` in UTC. Enumerated values are `TEXT` guarded by `CHECK` constraints. Rule-set states are `DRAFT` and `PUBLISHED`; draft sequence, checksum, and publication timestamp may be unset, while publication assigns a unique sequence and sets its publication metadata. Compatibility pairs store ascending stable promotion IDs and reference both promotions in the same rule-set version. Quote snapshots are JSONB columns (`input_snapshot`, `result_snapshot`, `explanation_snapshot`); quote lines use a stable `line_key`. Return records store `source_sale_id` and a unique `idempotency_key`; return lines use `(return_id, sale_line_key)` as their key. The singleton active pointer is seeded with a null version until the first publish. PostgreSQL triggers reject changes to published rule-set rows and children.

| Entity | Key fields and purpose |
|---|---|
| `rule_set_version` | `id`, `sequence UNIQUE`, state, timestamps, checksum, `evaluator_version`. A published version and its children cannot be updated or deleted. |
| `active_rule_set` | Singleton key, `version_id FK`; the one pointer changed at publish. |
| `promotion` | Stable `id` and unique business key, retained across rule versions for redemption counting. |
| `promotion_version` | `id`, `promotion_id FK`, `rule_set_version_id FK`, name, priority, exclusivity group, validity window, rule type, `once_per_customer_per_30_days`, validated `config JSONB`; unique `(rule_set_version_id, promotion_id)`. Config carries mechanics such as thresholds, X/Y, fixed minor amount or basis points. |
| `promotion_target` | `promotion_version_id FK`, target type and ID; primary key over all three; lookup index `(target_type, target_id)`. |
| `promotion_compatibility` | Versioned pair of promotion versions, overlap case and explicit `COMPATIBLE`/`INCOMPATIBLE` decision; unique sorted pair/case. Missing decision is unresolved, not compatible. |
| `promotion_composition` | Versioned canonical stable promotion pair, overlap case and explicit `ADDITIVE_CAPPED` policy; unique sorted pair/case. Both pair tables reference promotions within the same rule-set version and are immutable after publication. |
| `customer_visit` | Customer ID, completed `source_sale_id UNIQUE`, `visited_at`; index `(customer_id, visited_at)` for calendar-month counts. |
| `quote`, `quote_line` | Quote stores customer, currency, `expires_at`, pinned rule/evaluator versions, canonical input, result and explanations (`JSONB`). Lines retain item/category, quantity, unit price, allocation and total. Immutable after creation. |
| `customer_promotion_guard` | Composite primary key `(customer_id, promotion_id)`; row locked during actual redemption. |
| `redemption` | Customer, stable promotion ID, rule version, `source_sale_id`, `idempotency_key`, `redeemed_at`; unique `(source_sale_id, promotion_id)` and unique idempotency key. Index `(customer_id, promotion_id, redeemed_at DESC)`. |
| `sale_line_allocation` | `source_sale_id`, stable line key, original quantity, allocated discount, cumulative returned quantity and refunded discount; unique sale/line key. |
| `return_record`, `return_line` | Return has unique idempotency key and sale ID; lines reference allocation, quantity and exact refund amount. Unique `(return_id, sale_line_key)`. |

JSONB configs are validated at publish. Published rows are immutable. Customer, catalog, payment and refund execution remain external.

## Publishing and pricing

Publish transaction: lock active pointer first; validate snapshot; assign next sequence; insert and mark the full version; update pointer; commit. Publishers serialize; a stale expected base fails and must rebase. Any failure rolls back. Replicas read the pointer per request; DB outage fails closed.

Filter the at-most-500 rules by validity, targets and customer context; generate item/category, cheapest-free X/Y, bundle and order-level applications. Eligibility (visits and prior redemptions) is separate from compatibility. A shared non-null exclusivity group conflicts (assumption from “exclusivity”); otherwise require an explicit versioned matrix decision. Different or null groups alone never imply compatibility. The supplied assessment has no stacking matrix for overlapping item/item, item/bundle, item/X-Y, item/order, bundle/bundle, bundle/X-Y, bundle/order, X-Y/X-Y, X-Y/order or order/order pairs. Reject potentially overlapping unresolved pairs at publish/pricing; implement no inferred stacking behavior.

Exact branch-and-bound orders applications by maximum possible savings descending, then stable promotion-version ID, line set and application key. Explore only assessment-approved combinations. A safe lower bound is `max(0, current total - sum(remaining candidate maximum savings))`; each maximum is a proven upper bound on that promotion's reduction in any remaining state, capped at current payable total. Prune only when this bound is at least the best complete total. Overcounting conflicts is loose but safe. Winner order: lowest total, fewest promotions, assessment-defined priority direction, then stable IDs. The supplied assessment omits priority direction; provisional assumption: lower numeric value ranks first. Record applied/rejected reasons; use no floating point or unordered iteration.

Combinations can grow exponentially. Use an observable deterministic state ceiling; on exhaustion return `PRICING_SEARCH_BUDGET_EXCEEDED`, never a best-so-far total. Measure candidates, states and latency; benchmark 30 lines, 500 active rules and 200 requests/second before claiming p95 below 50 ms. If reached, constrain publishing or revisit requirements; never silently approximate.

Use integer basis-point discounts, rounding down to a minor unit (assumption). Allocate order discounts proportionally: floor each eligible line share, then distribute remainder units by descending fractional remainder and stable line key. Persist allocations at sale. A return transaction inserts a unique idempotency key, locks sale-line allocations in stable order, checks returned quantity ≤ sold quantity, calculates the refund and updates cumulative quantities/amounts plus return lines, then commits together. For allocation `D` on quantity `Q`, cumulative refunded discount at returned quantity `r` is `floor(D*r/Q)`; refund only the increase since the previous return. The last return gets the remainder. Duplicate return keys return the prior result; rollback leaves no partial allocation. External refund execution must reuse the key idempotently.

## Transactions, quotes and limits

Quote creation is read-only: save input, result, explanation and pinned immutable rule/evaluator versions; consume/reserve nothing. Replay uses only those exact versions. If the evaluator is unavailable, replay waits until its release is restored; the snapshot remains auditable. Checkout validates quote identity, matching cart and `expires_at`, then rechecks promotion windows and time-sensitive eligibility against pinned rules. Expired quotes fail; expired promotions are not guaranteed redeemable. Only completed sales record redemptions.

Nth-visit rules count completed sales within a calendar month; timezone and whether checkout counts as the Nth visit are assumptions. `source_sale_id` makes visit insertion idempotent. The separate once-per-30-days limit uses actual redemption timestamps over a rolling 30×24 hours, per customer/promotion.

After sale completion, one transaction checks for an existing redemption, upserts the guard with `ON CONFLICT DO NOTHING`, locks it `FOR UPDATE`, then rechecks for duplicates and the rolling limit before inserting. Unique `(source_sale_id, promotion_id)` and idempotency keys prevent duplicate redemption. Concurrent first guard inserts serialize on the primary key; later requests serialize on the row lock. Ineligible promotions write no redemption. Rollback consumes no limit; retry with the same key. Quotes and checkout do not consume limits.

## Failure modes and assumptions

- Database outage: fail closed with bounded retries; publish rollback preserves the active version. Search limit returns its explicit error. Missing evaluator permits audit only, not replay.
- Confirm/assumptions: the assessment omits overlap stacking and priority direction; lower numeric priority is provisional. Confirm tie order, exclusivity-group meaning, visit timezone/current-sale counting, percentage rounding, fixed-discount scope and quote-validity duration. No expired promotion is promised; checkout rechecks validity and eligibility against pinned rules.
- Assumed: completed order defines a visit; pending checkout counts as the next visit, recorded only on completion. The 30-day limit is per customer/promotion on actual redemptions.
- Deliberately excluded: auth, external customer/catalog systems, payments/refund execution, distributed locks, Redis, Kafka, microservices, and REST endpoints beyond health.
