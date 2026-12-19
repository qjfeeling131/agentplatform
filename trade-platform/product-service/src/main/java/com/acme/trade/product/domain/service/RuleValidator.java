package com.acme.trade.product.domain.service;

import com.acme.trade.product.domain.model.ProductModels.PriceRule;
import com.acme.trade.product.domain.model.ProductModels.RuleTier;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 定价规则结构白名单校验（纯 Java）：条件字段白名单、动作合法性、阶梯区间合法性与内部重叠。
 */
public final class RuleValidator {

    public static final Set<String> CONDITION_FIELDS =
            Set.of("channelCode", "userSegment", "categoryId", "productId", "skuId", "minQuantity");

    public static final Set<String> RULE_TYPES = Set.of("DISCOUNT", "LADDER");
    public static final Set<String> CALC_TYPES =
            Set.of(PricingEngine.CALC_FIXED_PRICE, PricingEngine.CALC_DISCOUNT_BPS,
                    PricingEngine.CALC_UNIT_DISCOUNT);

    private RuleValidator() {
    }

    public static List<String> validate(PriceRule rule) {
        List<String> messages = new ArrayList<>();
        if (rule == null) {
            messages.add("规则不能为空");
            return messages;
        }
        if (rule.ruleCode() == null || rule.ruleCode().isBlank()) {
            messages.add("ruleCode 不能为空");
        }
        if (rule.name() == null || rule.name().isBlank()) {
            messages.add("name 不能为空");
        }
        if (!RULE_TYPES.contains(rule.ruleType())) {
            messages.add("ruleType 仅支持 DISCOUNT / LADDER，实际: " + rule.ruleType());
        }
        if (rule.priority() < 0 || rule.priority() > 1_000_000) {
            messages.add("priority 必须在 0..1000000 之间");
        }

        Map<String, Object> conditions = rule.conditions();
        if (conditions != null) {
            for (Map.Entry<String, Object> e : conditions.entrySet()) {
                if (!CONDITION_FIELDS.contains(e.getKey())) {
                    messages.add("不支持的条件字段: " + e.getKey());
                }
                if ("minQuantity".equals(e.getKey())) {
                    Long minQty = asLong(e.getValue());
                    if (minQty == null || minQty < 1) {
                        messages.add("minQuantity 必须是 >=1 的整数");
                    }
                }
            }
        }

        List<RuleTier> tiers = rule.tiers() == null ? List.of() : rule.tiers();
        if ("LADDER".equals(rule.ruleType()) && tiers.isEmpty()) {
            messages.add("LADDER 规则至少需要一个阶梯 tiers");
        }
        for (RuleTier tier : tiers) {
            String prefix = "阶梯[minQty=" + tier.minQty() + "]";
            if (tier.minQty() < 1) {
                messages.add(prefix + " minQty 必须 >= 1");
            }
            if (tier.maxQty() != null && tier.maxQty() <= tier.minQty()) {
                messages.add(prefix + " maxQty 必须大于 minQty（上界不含）");
            }
            String calc = tier.calculationType() == null
                    ? PricingEngine.CALC_FIXED_PRICE : tier.calculationType();
            if (!CALC_TYPES.contains(calc)) {
                messages.add(prefix + " 计算类型不合法: " + calc);
                continue;
            }
            if (PricingEngine.CALC_FIXED_PRICE.equals(calc)) {
                if (tier.priceAmount() == null || tier.priceAmount() < 0) {
                    messages.add(prefix + " 缺少非负 price 金额");
                }
            } else if (PricingEngine.CALC_UNIT_DISCOUNT.equals(calc)) {
                if (tier.unitDiscount() == null || tier.unitDiscount() < 0) {
                    messages.add(prefix + " 缺少非负 unitDiscount 金额");
                }
            } else if (tier.discountBps() == null || tier.discountBps() < 0 || tier.discountBps() > 10_000) {
                messages.add(prefix + " discountBps 必须在 0..10000 之间");
            }
        }
        // 阶梯内部区间不得重叠（相邻区间端点相接是允许的：[1,10) 与 [10,∞)）。
        List<RuleTier> sorted = tiers.stream()
                .sorted(Comparator.comparingLong(RuleTier::minQty)).toList();
        for (int i = 1; i < sorted.size(); i++) {
            RuleTier prev = sorted.get(i - 1);
            RuleTier cur = sorted.get(i);
            long prevUpper = prev.maxQty() == null ? Long.MAX_VALUE : prev.maxQty();
            if (cur.minQty() < prevUpper) {
                messages.add("阶梯区间存在重叠: minQty=" + prev.minQty() + " 与 minQty=" + cur.minQty());
            }
        }

        if (tiers.isEmpty()) {
            Map<String, Object> actions = rule.actions();
            if (actions == null || actions.get("type") == null) {
                messages.add("非阶梯规则必须提供 actions.type 与 value");
            } else {
                String type = String.valueOf(actions.get("type"));
                if (!CALC_TYPES.contains(type)) {
                    messages.add("actions.type 不合法: " + type);
                } else if (asLong(actions.get("value")) == null) {
                    messages.add("actions.value 必须是整数金额/基点");
                }
            }
        }
        return messages;
    }

    private static Long asLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? null : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
