package com.prism.pricing.domain;

import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

public record PromotionEligibility(UUID promotionId, boolean eligible, Set<RejectionReason> rejectionReasons) {

    public enum RejectionReason {
        OUTSIDE_VALIDITY_WINDOW,
        VISIT_COUNT_NOT_MET,
        RECENT_REDEMPTION_LIMIT,
        CUSTOMER_REQUIRED,
        CART_TARGET_NOT_PRESENT,
        BUY_GET_QUANTITY_NOT_MET,
        BUNDLE_COMPONENTS_NOT_MET,
        ORDER_THRESHOLD_NOT_MET,
        EXCLUSIVITY_CONFLICT,
        UNRESOLVED_COMPATIBILITY
    }

    public PromotionEligibility {
        Objects.requireNonNull(promotionId, "promotionId");
        Objects.requireNonNull(rejectionReasons, "rejectionReasons");
        rejectionReasons = Collections.unmodifiableSet(new TreeSet<>(rejectionReasons));
        if ((eligible && !rejectionReasons.isEmpty()) || (!eligible && rejectionReasons.isEmpty())) {
            throw new IllegalArgumentException("eligible results have no rejection reasons; ineligible results need at least one");
        }
    }

    public static PromotionEligibility eligible(UUID promotionId) {
        return new PromotionEligibility(promotionId, true, Set.of());
    }

    public static PromotionEligibility ineligible(UUID promotionId, Set<RejectionReason> reasons) {
        return new PromotionEligibility(promotionId, false, reasons);
    }
}
