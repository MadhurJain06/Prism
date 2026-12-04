ALTER TABLE promotion_version
    ADD COLUMN once_per_customer_per_30_days BOOLEAN NOT NULL DEFAULT FALSE;

CREATE TABLE promotion_composition (
    id UUID PRIMARY KEY,
    rule_set_version_id UUID NOT NULL REFERENCES rule_set_version(id) ON DELETE RESTRICT,
    promotion_a_id UUID NOT NULL,
    promotion_b_id UUID NOT NULL,
    overlap_case TEXT NOT NULL CHECK (overlap_case IN ('DISJOINT_LINES', 'OVERLAPPING_LINES', 'ORDER_WIDE')),
    policy TEXT NOT NULL CHECK (policy IN ('ADDITIVE_CAPPED')),
    CONSTRAINT promotion_composition_canonical_ck CHECK (promotion_a_id < promotion_b_id),
    CONSTRAINT promotion_composition_pair_uq UNIQUE
        (rule_set_version_id, promotion_a_id, promotion_b_id, overlap_case),
    CONSTRAINT promotion_composition_a_fk FOREIGN KEY (promotion_a_id, rule_set_version_id)
        REFERENCES promotion_version (promotion_id, rule_set_version_id) ON DELETE RESTRICT,
    CONSTRAINT promotion_composition_b_fk FOREIGN KEY (promotion_b_id, rule_set_version_id)
        REFERENCES promotion_version (promotion_id, rule_set_version_id) ON DELETE RESTRICT
);

CREATE TRIGGER promotion_composition_draft_only
    BEFORE INSERT OR UPDATE OR DELETE ON promotion_composition
    FOR EACH ROW EXECUTE FUNCTION guard_rule_set_child_change();
