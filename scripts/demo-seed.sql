-- Prism demo data: publishes one small rule set so the simulator can produce discounted quotes.
--
-- NOT a Flyway migration. Load it manually into a database that Flyway has already migrated
-- (start the backend once first) and that has no published rule set yet. See README "Demo data".
-- Everything runs in one transaction; if anything fails, nothing is written.
--
-- Promotions (valid 2026-01-01 to 2027-12-31 unless noted):
--   summer-apparel-10    10% off category "apparel"                (exclusivity group "seasonal")
--   holiday-apparel-15   15% off category "apparel", once per 30 days (exclusivity group "seasonal")
--   mug-2-off            2.00 off each "mug-ceramic"
--   order-100-5pct       5% off orders of 100.00 or more            (order-level)
--   fifth-visit-5-off    5.00 off on a customer's 5th visit this month
--   spring-clearance-20  20% off "apparel", expired 2026-06-01       (shows as ineligible)
-- Compatibility is explicit for summer+mug, summer+order, mug+order and mug+holiday (all
-- ADDITIVE_CAPPED); holiday+order is deliberately left unresolved so the UI can show it.
-- The "Load sample cart" button (tee-classic, mug-ceramic, hoodie-zip) hits several of these.

BEGIN;

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM active_rule_set WHERE version_id IS NOT NULL) THEN
        RAISE EXCEPTION 'demo-seed: a rule set is already active; load this only into a fresh database';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM active_rule_set) THEN
        RAISE EXCEPTION 'demo-seed: active_rule_set row is missing; start the backend once so Flyway migrates the schema';
    END IF;
END $$;

INSERT INTO rule_set_version (id, state) VALUES ('aaaaaaaa-0000-0000-0000-000000000001', 'DRAFT');

INSERT INTO promotion (id, business_key) VALUES
    ('11111111-0000-0000-0000-000000000001', 'summer-apparel-10'),
    ('11111111-0000-0000-0000-000000000002', 'mug-2-off'),
    ('11111111-0000-0000-0000-000000000003', 'order-100-5pct'),
    ('11111111-0000-0000-0000-000000000004', 'holiday-apparel-15'),
    ('11111111-0000-0000-0000-000000000005', 'fifth-visit-5-off'),
    ('11111111-0000-0000-0000-000000000006', 'spring-clearance-20');

INSERT INTO promotion_version (id, promotion_id, rule_set_version_id, name, priority, exclusivity_group,
                               valid_from, valid_until, rule_type, config, once_per_customer_per_30_days) VALUES
    ('22222222-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000001',
     'Summer apparel 10% off', 10, 'seasonal', '2026-01-01T00:00:00Z', '2027-12-31T00:00:00Z', 'PERCENTAGE_DISCOUNT',
     '{"targets":[{"type":"CATEGORY","id":"apparel"}],"basisPoints":1000}', false),
    ('22222222-0000-0000-0000-000000000002', '11111111-0000-0000-0000-000000000002', 'aaaaaaaa-0000-0000-0000-000000000001',
     'Ceramic mug 2.00 off', 20, NULL, '2026-01-01T00:00:00Z', '2027-12-31T00:00:00Z', 'FIXED_DISCOUNT',
     '{"targets":[{"type":"PRODUCT","id":"mug-ceramic"}],"amountMinor":200}', false),
    ('22222222-0000-0000-0000-000000000003', '11111111-0000-0000-0000-000000000003', 'aaaaaaaa-0000-0000-0000-000000000001',
     'Orders over 100: 5% off', 30, NULL, '2026-01-01T00:00:00Z', '2027-12-31T00:00:00Z', 'ORDER_LEVEL_THRESHOLD',
     '{"minimumOrderValueMinor":10000,"discount":{"type":"PERCENTAGE","basisPoints":500,"amountMinor":null}}', false),
    ('22222222-0000-0000-0000-000000000004', '11111111-0000-0000-0000-000000000004', 'aaaaaaaa-0000-0000-0000-000000000001',
     'Holiday apparel 15% off', 5, 'seasonal', '2026-01-01T00:00:00Z', '2027-12-31T00:00:00Z', 'PERCENTAGE_DISCOUNT',
     '{"targets":[{"type":"CATEGORY","id":"apparel"}],"basisPoints":1500}', true),
    ('22222222-0000-0000-0000-000000000005', '11111111-0000-0000-0000-000000000005', 'aaaaaaaa-0000-0000-0000-000000000001',
     'Fifth visit: 5.00 off', 40, NULL, '2026-01-01T00:00:00Z', '2027-12-31T00:00:00Z', 'NTH_VISIT_IN_MONTH',
     '{"visitNumber":5,"discount":{"type":"FIXED","basisPoints":null,"amountMinor":500}}', false),
    ('22222222-0000-0000-0000-000000000006', '11111111-0000-0000-0000-000000000006', 'aaaaaaaa-0000-0000-0000-000000000001',
     'Spring clearance 20% off', 15, NULL, '2026-03-01T00:00:00Z', '2026-06-01T00:00:00Z', 'PERCENTAGE_DISCOUNT',
     '{"targets":[{"type":"CATEGORY","id":"apparel"}],"basisPoints":2000}', false);

INSERT INTO promotion_target (promotion_version_id, target_type, target_id) VALUES
    ('22222222-0000-0000-0000-000000000001', 'CATEGORY', 'apparel'),
    ('22222222-0000-0000-0000-000000000002', 'PRODUCT', 'mug-ceramic'),
    ('22222222-0000-0000-0000-000000000004', 'CATEGORY', 'apparel'),
    ('22222222-0000-0000-0000-000000000006', 'CATEGORY', 'apparel');

-- Pairs are canonical: promotion_a_id < promotion_b_id.
INSERT INTO promotion_compatibility (id, rule_set_version_id, promotion_a_id, promotion_b_id, overlap_case, decision) VALUES
    ('33333333-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', 'DISJOINT_LINES', 'COMPATIBLE'),
    ('33333333-0000-0000-0000-000000000002', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000003', 'ORDER_WIDE', 'COMPATIBLE'),
    ('33333333-0000-0000-0000-000000000003', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', '11111111-0000-0000-0000-000000000003', 'ORDER_WIDE', 'COMPATIBLE'),
    ('33333333-0000-0000-0000-000000000004', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', '11111111-0000-0000-0000-000000000004', 'DISJOINT_LINES', 'COMPATIBLE'),
    ('33333333-0000-0000-0000-000000000005', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', '11111111-0000-0000-0000-000000000006', 'DISJOINT_LINES', 'INCOMPATIBLE');

INSERT INTO promotion_composition (id, rule_set_version_id, promotion_a_id, promotion_b_id, overlap_case, policy) VALUES
    ('44444444-0000-0000-0000-000000000001', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', 'DISJOINT_LINES', 'ADDITIVE_CAPPED'),
    ('44444444-0000-0000-0000-000000000002', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000003', 'ORDER_WIDE', 'ADDITIVE_CAPPED'),
    ('44444444-0000-0000-0000-000000000003', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', '11111111-0000-0000-0000-000000000003', 'ORDER_WIDE', 'ADDITIVE_CAPPED'),
    ('44444444-0000-0000-0000-000000000004', 'aaaaaaaa-0000-0000-0000-000000000001', '11111111-0000-0000-0000-000000000002', '11111111-0000-0000-0000-000000000004', 'DISJOINT_LINES', 'ADDITIVE_CAPPED');

-- Publish (children must be inserted while the version is still DRAFT), then activate it.
UPDATE rule_set_version
   SET state = 'PUBLISHED', sequence = 1, published_at = now(), checksum = 'demo-seed', evaluator_version = 'pricing-v1'
 WHERE id = 'aaaaaaaa-0000-0000-0000-000000000001';
UPDATE active_rule_set SET version_id = 'aaaaaaaa-0000-0000-0000-000000000001';

COMMIT;
