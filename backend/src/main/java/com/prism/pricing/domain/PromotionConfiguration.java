package com.prism.pricing.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/** Immutable rule data. Evaluation and promotion-combination behavior live elsewhere. */
public sealed interface PromotionConfiguration permits
        PromotionConfiguration.PercentageDiscount,
        PromotionConfiguration.FixedDiscount,
        PromotionConfiguration.BuyXGetY,
        PromotionConfiguration.BundlePricing,
        PromotionConfiguration.OrderThreshold,
        PromotionConfiguration.NthVisitInMonth {

    enum TargetType { PRODUCT, CATEGORY }

    record Target(TargetType type, String id) {
        public Target {
            Objects.requireNonNull(type, "type");
            requireText(id, "id");
        }
    }

    sealed interface DiscountAmount permits PercentageAmount, FixedAmount { }

    record PercentageAmount(int basisPoints) implements DiscountAmount {
        public PercentageAmount {
            if (basisPoints < 1 || basisPoints > 10_000) {
                throw new IllegalArgumentException("basisPoints must be between 1 and 10000");
            }
        }
    }

    record FixedAmount(long amountMinor) implements DiscountAmount {
        public FixedAmount {
            if (amountMinor <= 0) {
                throw new IllegalArgumentException("amountMinor must be positive");
            }
        }
    }

    record PercentageDiscount(List<Target> targets, int basisPoints) implements PromotionConfiguration {
        public PercentageDiscount {
            targets = immutableTargets(targets);
            if (basisPoints < 1 || basisPoints > 10_000) {
                throw new IllegalArgumentException("basisPoints must be between 1 and 10000");
            }
        }
    }

    record FixedDiscount(List<Target> targets, long amountMinor) implements PromotionConfiguration {
        public FixedDiscount {
            targets = immutableTargets(targets);
            if (amountMinor <= 0) {
                throw new IllegalArgumentException("amountMinor must be positive");
            }
        }
    }

    /** Cheapest-free behavior is named by the promotion type; this record only stores its rule data. */
    record BuyXGetY(int buyQuantity, int getQuantity, boolean repeatable,
                    List<Target> qualifyingTargets, List<Target> rewardTargets)
            implements PromotionConfiguration {
        public BuyXGetY {
            if (buyQuantity <= 0 || getQuantity <= 0) {
                throw new IllegalArgumentException("buy and get quantities must be positive");
            }
            qualifyingTargets = immutableTargets(qualifyingTargets);
            rewardTargets = immutableTargets(rewardTargets);
        }
    }

    record BundleComponent(Target target, int quantity) {
        public BundleComponent {
            Objects.requireNonNull(target, "target");
            if (quantity <= 0) {
                throw new IllegalArgumentException("quantity must be positive");
            }
        }
    }

    record BundlePricing(List<BundleComponent> components, long bundlePriceMinor)
            implements PromotionConfiguration {
        public BundlePricing {
            Objects.requireNonNull(components, "components");
            components = List.copyOf(components);
            if (components.isEmpty()) {
                throw new IllegalArgumentException("components must not be empty");
            }
            if (new HashSet<>(components.stream().map(BundleComponent::target).toList()).size() != components.size()) {
                throw new IllegalArgumentException("bundle targets must be unique");
            }
            if (bundlePriceMinor < 0) {
                throw new IllegalArgumentException("bundlePriceMinor must be nonnegative");
            }
        }
    }

    record OrderThreshold(long minimumOrderValueMinor, DiscountAmount discount)
            implements PromotionConfiguration {
        public OrderThreshold {
            if (minimumOrderValueMinor < 0) {
                throw new IllegalArgumentException("minimumOrderValueMinor must be nonnegative");
            }
            Objects.requireNonNull(discount, "discount");
        }
    }

    record NthVisitInMonth(int visitNumber, DiscountAmount discount) implements PromotionConfiguration {
        public NthVisitInMonth {
            if (visitNumber <= 0) {
                throw new IllegalArgumentException("visitNumber must be positive");
            }
            Objects.requireNonNull(discount, "discount");
        }
    }

    private static List<Target> immutableTargets(List<Target> targets) {
        Objects.requireNonNull(targets, "targets");
        List<Target> copy = List.copyOf(targets);
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("targets must not be empty");
        }
        if (new HashSet<>(copy).size() != copy.size()) {
            throw new IllegalArgumentException("targets must be unique");
        }
        return copy;
    }

    private static void requireText(String value, String name) {
        Objects.requireNonNull(value, name);
        if (value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
