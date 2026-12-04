CREATE TABLE rule_set_version (
    id UUID PRIMARY KEY,
    sequence BIGINT UNIQUE,
    state TEXT NOT NULL DEFAULT 'DRAFT' CHECK (state IN ('DRAFT', 'PUBLISHED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ,
    checksum TEXT,
    evaluator_version TEXT,
    CONSTRAINT rule_set_version_lifecycle_ck CHECK (
        (state = 'DRAFT' AND sequence IS NULL AND published_at IS NULL)
        OR (state = 'PUBLISHED' AND sequence IS NOT NULL AND published_at IS NOT NULL
            AND checksum IS NOT NULL AND evaluator_version IS NOT NULL)
    )
);

CREATE TABLE active_rule_set (
    singleton BOOLEAN PRIMARY KEY DEFAULT TRUE CHECK (singleton),
    version_id UUID REFERENCES rule_set_version(id) ON DELETE RESTRICT
);

CREATE TABLE promotion (
    id UUID PRIMARY KEY,
    business_key TEXT NOT NULL UNIQUE
);

CREATE TABLE promotion_version (
    id UUID PRIMARY KEY,
    promotion_id UUID NOT NULL REFERENCES promotion(id) ON DELETE RESTRICT,
    rule_set_version_id UUID NOT NULL REFERENCES rule_set_version(id) ON DELETE RESTRICT,
    name TEXT NOT NULL,
    priority INTEGER NOT NULL,
    exclusivity_group TEXT,
    valid_from TIMESTAMPTZ NOT NULL,
    valid_until TIMESTAMPTZ NOT NULL,
    rule_type TEXT NOT NULL,
    config JSONB NOT NULL,
    CONSTRAINT promotion_version_window_ck CHECK (valid_from < valid_until),
    CONSTRAINT promotion_version_pair_uq UNIQUE (promotion_id, rule_set_version_id)
);

CREATE TABLE promotion_target (
    promotion_version_id UUID NOT NULL REFERENCES promotion_version(id) ON DELETE RESTRICT,
    target_type TEXT NOT NULL CHECK (target_type IN ('PRODUCT', 'CATEGORY')),
    target_id TEXT NOT NULL,
    PRIMARY KEY (promotion_version_id, target_type, target_id)
);
CREATE INDEX promotion_target_lookup_idx ON promotion_target (target_type, target_id);

CREATE TABLE promotion_compatibility (
    id UUID PRIMARY KEY,
    rule_set_version_id UUID NOT NULL REFERENCES rule_set_version(id) ON DELETE RESTRICT,
    promotion_a_id UUID NOT NULL,
    promotion_b_id UUID NOT NULL,
    overlap_case TEXT NOT NULL,
    decision TEXT NOT NULL CHECK (decision IN ('COMPATIBLE', 'INCOMPATIBLE')),
    CONSTRAINT promotion_compatibility_canonical_ck CHECK (promotion_a_id < promotion_b_id),
    CONSTRAINT promotion_compatibility_pair_uq UNIQUE
        (rule_set_version_id, promotion_a_id, promotion_b_id, overlap_case),
    CONSTRAINT promotion_compatibility_a_fk FOREIGN KEY (promotion_a_id, rule_set_version_id)
        REFERENCES promotion_version (promotion_id, rule_set_version_id) ON DELETE RESTRICT,
    CONSTRAINT promotion_compatibility_b_fk FOREIGN KEY (promotion_b_id, rule_set_version_id)
        REFERENCES promotion_version (promotion_id, rule_set_version_id) ON DELETE RESTRICT
);

CREATE TABLE customer_visit (
    id UUID PRIMARY KEY,
    customer_id TEXT NOT NULL,
    source_sale_id TEXT NOT NULL UNIQUE,
    visited_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX customer_visit_month_lookup_idx ON customer_visit (customer_id, visited_at);

CREATE TABLE quote (
    id UUID PRIMARY KEY,
    customer_id TEXT,
    currency_code TEXT NOT NULL CHECK (currency_code ~ '^[A-Z]{3}$'),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ NOT NULL,
    rule_set_version_id UUID NOT NULL REFERENCES rule_set_version(id) ON DELETE RESTRICT,
    evaluator_version TEXT NOT NULL,
    input_snapshot JSONB NOT NULL,
    result_snapshot JSONB NOT NULL,
    explanation_snapshot JSONB NOT NULL,
    CONSTRAINT quote_expiry_ck CHECK (expires_at > created_at)
);

CREATE TABLE quote_line (
    id UUID PRIMARY KEY,
    quote_id UUID NOT NULL REFERENCES quote(id) ON DELETE RESTRICT,
    line_key TEXT NOT NULL,
    product_id TEXT,
    category_id TEXT,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price_minor BIGINT NOT NULL CHECK (unit_price_minor >= 0),
    allocated_discount_minor BIGINT NOT NULL CHECK (allocated_discount_minor >= 0),
    line_total_minor BIGINT NOT NULL CHECK (line_total_minor >= 0),
    CONSTRAINT quote_line_key_uq UNIQUE (quote_id, line_key)
);
CREATE INDEX quote_customer_created_idx ON quote (customer_id, created_at DESC);

CREATE TABLE customer_promotion_guard (
    customer_id TEXT NOT NULL,
    promotion_id UUID NOT NULL REFERENCES promotion(id) ON DELETE RESTRICT,
    PRIMARY KEY (customer_id, promotion_id)
);

CREATE TABLE redemption (
    id UUID PRIMARY KEY,
    customer_id TEXT NOT NULL,
    promotion_id UUID NOT NULL REFERENCES promotion(id) ON DELETE RESTRICT,
    rule_set_version_id UUID NOT NULL REFERENCES rule_set_version(id) ON DELETE RESTRICT,
    source_sale_id TEXT NOT NULL,
    idempotency_key TEXT NOT NULL UNIQUE,
    redeemed_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT redemption_sale_promotion_uq UNIQUE (source_sale_id, promotion_id)
);
CREATE INDEX redemption_customer_promotion_time_idx
    ON redemption (customer_id, promotion_id, redeemed_at DESC);

CREATE TABLE sale_line_allocation (
    source_sale_id TEXT NOT NULL,
    sale_line_key TEXT NOT NULL,
    original_sold_quantity INTEGER NOT NULL CHECK (original_sold_quantity > 0),
    original_allocated_discount_minor BIGINT NOT NULL CHECK (original_allocated_discount_minor >= 0),
    cumulative_returned_quantity INTEGER NOT NULL DEFAULT 0,
    cumulative_refunded_discount_minor BIGINT NOT NULL DEFAULT 0,
    PRIMARY KEY (source_sale_id, sale_line_key),
    CONSTRAINT sale_line_returned_quantity_ck CHECK (
        cumulative_returned_quantity >= 0 AND cumulative_returned_quantity <= original_sold_quantity
    ),
    CONSTRAINT sale_line_refunded_discount_ck CHECK (
        cumulative_refunded_discount_minor >= 0
        AND cumulative_refunded_discount_minor <= original_allocated_discount_minor
    ),
    CONSTRAINT sale_line_refund_allocation_ck CHECK (
        cumulative_refunded_discount_minor = floor(
            original_allocated_discount_minor::NUMERIC * cumulative_returned_quantity
            / original_sold_quantity
        )::BIGINT
    )
);

CREATE TABLE return_record (
    id UUID PRIMARY KEY,
    source_sale_id TEXT NOT NULL,
    idempotency_key TEXT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT return_record_id_sale_uq UNIQUE (id, source_sale_id)
);

CREATE TABLE return_line (
    return_id UUID NOT NULL,
    source_sale_id TEXT NOT NULL,
    sale_line_key TEXT NOT NULL,
    returned_quantity INTEGER NOT NULL CHECK (returned_quantity > 0),
    refund_minor BIGINT NOT NULL CHECK (refund_minor >= 0),
    PRIMARY KEY (return_id, sale_line_key),
    CONSTRAINT return_line_record_fk FOREIGN KEY (return_id, source_sale_id)
        REFERENCES return_record (id, source_sale_id) ON DELETE RESTRICT,
    CONSTRAINT return_line_allocation_fk FOREIGN KEY (source_sale_id, sale_line_key)
        REFERENCES sale_line_allocation (source_sale_id, sale_line_key) ON DELETE RESTRICT
);

CREATE FUNCTION reject_published_rule_set_change() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
BEGIN
    IF OLD.state = 'PUBLISHED' THEN
        RAISE EXCEPTION 'published rule set % is immutable', OLD.id;
    END IF;
    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$;

CREATE TRIGGER rule_set_version_immutable
    BEFORE UPDATE OR DELETE ON rule_set_version
    FOR EACH ROW EXECUTE FUNCTION reject_published_rule_set_change();

CREATE FUNCTION require_draft_rule_set(p_rule_set_version_id UUID) RETURNS VOID
LANGUAGE plpgsql AS $$
DECLARE
    rule_state TEXT;
BEGIN
    SELECT state INTO rule_state
    FROM rule_set_version
    WHERE id = p_rule_set_version_id
    FOR UPDATE;

    IF rule_state IS DISTINCT FROM 'DRAFT' THEN
        RAISE EXCEPTION 'rule set % is missing or published and cannot be changed', p_rule_set_version_id;
    END IF;
END;
$$;

CREATE FUNCTION guard_rule_set_child_change() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
DECLARE
    old_rule_set_id UUID;
    new_rule_set_id UUID;
    old_promotion_version_id UUID;
    new_promotion_version_id UUID;
BEGIN
    IF TG_TABLE_NAME = 'promotion_target' THEN
        IF TG_OP <> 'INSERT' THEN
            old_promotion_version_id := OLD.promotion_version_id;
            SELECT rule_set_version_id INTO old_rule_set_id
            FROM promotion_version WHERE id = old_promotion_version_id;
        END IF;
        IF TG_OP <> 'DELETE' THEN
            new_promotion_version_id := NEW.promotion_version_id;
            SELECT rule_set_version_id INTO new_rule_set_id
            FROM promotion_version WHERE id = new_promotion_version_id;
        END IF;
    ELSE
        IF TG_OP <> 'INSERT' THEN old_rule_set_id := OLD.rule_set_version_id; END IF;
        IF TG_OP <> 'DELETE' THEN new_rule_set_id := NEW.rule_set_version_id; END IF;
    END IF;

    IF old_rule_set_id IS NOT NULL THEN
        PERFORM require_draft_rule_set(old_rule_set_id);
    END IF;
    IF new_rule_set_id IS NOT NULL AND new_rule_set_id IS DISTINCT FROM old_rule_set_id THEN
        PERFORM require_draft_rule_set(new_rule_set_id);
    ELSIF new_rule_set_id IS NULL AND TG_OP <> 'DELETE' THEN
        RAISE EXCEPTION 'promotion target must reference a promotion version';
    END IF;

    RETURN CASE WHEN TG_OP = 'DELETE' THEN OLD ELSE NEW END;
END;
$$;

CREATE TRIGGER promotion_version_draft_only
    BEFORE INSERT OR UPDATE OR DELETE ON promotion_version
    FOR EACH ROW EXECUTE FUNCTION guard_rule_set_child_change();
CREATE TRIGGER promotion_target_draft_only
    BEFORE INSERT OR UPDATE OR DELETE ON promotion_target
    FOR EACH ROW EXECUTE FUNCTION guard_rule_set_child_change();
CREATE TRIGGER promotion_compatibility_draft_only
    BEFORE INSERT OR UPDATE OR DELETE ON promotion_compatibility
    FOR EACH ROW EXECUTE FUNCTION guard_rule_set_child_change();

CREATE FUNCTION require_published_active_rule_set() RETURNS TRIGGER
LANGUAGE plpgsql AS $$
DECLARE
    rule_state TEXT;
BEGIN
    IF NEW.version_id IS NOT NULL THEN
        SELECT state INTO rule_state FROM rule_set_version WHERE id = NEW.version_id FOR UPDATE;
        IF rule_state IS DISTINCT FROM 'PUBLISHED' THEN
            RAISE EXCEPTION 'active rule set must reference a published version';
        END IF;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER active_rule_set_published_only
    BEFORE INSERT OR UPDATE ON active_rule_set
    FOR EACH ROW EXECUTE FUNCTION require_published_active_rule_set();

INSERT INTO active_rule_set (singleton, version_id) VALUES (TRUE, NULL);
