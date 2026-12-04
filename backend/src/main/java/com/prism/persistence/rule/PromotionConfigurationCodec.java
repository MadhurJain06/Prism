package com.prism.persistence.rule;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.prism.pricing.domain.PromotionConfiguration;
import com.prism.pricing.domain.PromotionType;
import java.util.List;

/** Stable JSONB representation for the sealed domain configuration records. */
final class PromotionConfigurationCodec {
    private PromotionConfigurationCodec() { }

    static JsonNode encode(ObjectMapper mapper, PromotionConfiguration configuration) {
        Object value;
        if (configuration instanceof PromotionConfiguration.PercentageDiscount rule) {
            value = new StoredPercentageDiscount(targets(rule.targets()), rule.basisPoints());
        } else if (configuration instanceof PromotionConfiguration.FixedDiscount rule) {
            value = new StoredFixedDiscount(targets(rule.targets()), rule.amountMinor());
        } else if (configuration instanceof PromotionConfiguration.BuyXGetY rule) {
            value = new StoredBuyXGetY(rule.buyQuantity(), rule.getQuantity(), rule.repeatable(),
                    targets(rule.qualifyingTargets()), targets(rule.rewardTargets()));
        } else if (configuration instanceof PromotionConfiguration.BundlePricing rule) {
            value = new StoredBundlePricing(rule.components().stream()
                    .map(component -> new StoredBundleComponent(target(component.target()), component.quantity())).toList(),
                    rule.bundlePriceMinor());
        } else if (configuration instanceof PromotionConfiguration.OrderThreshold rule) {
            value = new StoredOrderThreshold(rule.minimumOrderValueMinor(), discount(rule.discount()));
        } else if (configuration instanceof PromotionConfiguration.NthVisitInMonth rule) {
            value = new StoredNthVisit(rule.visitNumber(), discount(rule.discount()));
        } else {
            throw new IllegalArgumentException("unsupported promotion configuration: " + configuration.getClass());
        }
        return mapper.valueToTree(value);
    }

    static PromotionConfiguration decode(ObjectMapper mapper, PromotionType type, JsonNode json) {
        try {
            return switch (type) {
                case PERCENTAGE_DISCOUNT -> {
                    StoredPercentageDiscount rule = mapper.treeToValue(json, StoredPercentageDiscount.class);
                    yield new PromotionConfiguration.PercentageDiscount(domainTargets(rule.targets()), rule.basisPoints());
                }
                case FIXED_DISCOUNT -> {
                    StoredFixedDiscount rule = mapper.treeToValue(json, StoredFixedDiscount.class);
                    yield new PromotionConfiguration.FixedDiscount(domainTargets(rule.targets()), rule.amountMinor());
                }
                case BUY_X_GET_Y_CHEAPEST_FREE -> {
                    StoredBuyXGetY rule = mapper.treeToValue(json, StoredBuyXGetY.class);
                    yield new PromotionConfiguration.BuyXGetY(rule.buyQuantity(), rule.getQuantity(), rule.repeatable(),
                            domainTargets(rule.qualifyingTargets()), domainTargets(rule.rewardTargets()));
                }
                case BUNDLE_PRICING -> {
                    StoredBundlePricing rule = mapper.treeToValue(json, StoredBundlePricing.class);
                    yield new PromotionConfiguration.BundlePricing(rule.components().stream()
                            .map(component -> new PromotionConfiguration.BundleComponent(
                                    domainTarget(component.target()), component.quantity())).toList(),
                            rule.bundlePriceMinor());
                }
                case ORDER_LEVEL_THRESHOLD -> {
                    StoredOrderThreshold rule = mapper.treeToValue(json, StoredOrderThreshold.class);
                    yield new PromotionConfiguration.OrderThreshold(rule.minimumOrderValueMinor(),
                            domainDiscount(rule.discount()));
                }
                case NTH_VISIT_IN_MONTH -> {
                    StoredNthVisit rule = mapper.treeToValue(json, StoredNthVisit.class);
                    yield new PromotionConfiguration.NthVisitInMonth(rule.visitNumber(), domainDiscount(rule.discount()));
                }
            };
        } catch (Exception exception) {
            throw new IllegalStateException("Persisted promotion configuration is invalid", exception);
        }
    }

    private static List<StoredTarget> targets(List<PromotionConfiguration.Target> targets) {
        return targets.stream().map(PromotionConfigurationCodec::target).toList();
    }

    private static StoredTarget target(PromotionConfiguration.Target target) {
        return new StoredTarget(target.type().name(), target.id());
    }

    private static List<PromotionConfiguration.Target> domainTargets(List<StoredTarget> targets) {
        return targets.stream().map(PromotionConfigurationCodec::domainTarget).toList();
    }

    private static PromotionConfiguration.Target domainTarget(StoredTarget target) {
        return new PromotionConfiguration.Target(PromotionConfiguration.TargetType.valueOf(target.type()), target.id());
    }

    private static StoredDiscount discount(PromotionConfiguration.DiscountAmount discount) {
        if (discount instanceof PromotionConfiguration.PercentageAmount percentage) {
            return new StoredDiscount("PERCENTAGE", percentage.basisPoints(), null);
        }
        if (discount instanceof PromotionConfiguration.FixedAmount fixed) {
            return new StoredDiscount("FIXED", null, fixed.amountMinor());
        }
        throw new IllegalArgumentException("unsupported discount amount: " + discount.getClass());
    }

    private static PromotionConfiguration.DiscountAmount domainDiscount(StoredDiscount discount) {
        return switch (discount.type()) {
            case "PERCENTAGE" -> new PromotionConfiguration.PercentageAmount(discount.basisPoints());
            case "FIXED" -> new PromotionConfiguration.FixedAmount(discount.amountMinor());
            default -> throw new IllegalArgumentException("unknown discount amount type: " + discount.type());
        };
    }

    private record StoredTarget(String type, String id) { }
    private record StoredDiscount(String type, Integer basisPoints, Long amountMinor) { }
    private record StoredPercentageDiscount(List<StoredTarget> targets, int basisPoints) { }
    private record StoredFixedDiscount(List<StoredTarget> targets, long amountMinor) { }
    private record StoredBuyXGetY(int buyQuantity, int getQuantity, boolean repeatable,
                                  List<StoredTarget> qualifyingTargets, List<StoredTarget> rewardTargets) { }
    private record StoredBundleComponent(StoredTarget target, int quantity) { }
    private record StoredBundlePricing(List<StoredBundleComponent> components, long bundlePriceMinor) { }
    private record StoredOrderThreshold(long minimumOrderValueMinor, StoredDiscount discount) { }
    private record StoredNthVisit(int visitNumber, StoredDiscount discount) { }
}
