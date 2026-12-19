package com.acme.trade.product.domain.service;

import com.acme.trade.product.domain.model.ProductModels.PriceRule;
import com.acme.trade.product.domain.model.ProductModels.RuleTier;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 已发布规则冲突的最小可用判定（纯 Java）。
 *
 * <p>冲突条件：ruleType 相同、priority 相同、作用域维度
 * （channelCode/categoryId/productId/skuId/userSegment）完全相同，且数量区间存在重叠。
 * 区间采用半开语义 [min, max)，端点相接（如 [1,10) 与 [10,∞)）不算重叠。</p>
 */
public final class RuleConflictDetector {

    private RuleConflictDetector() {
    }

    public record Conflict(String ruleId, String ruleCode, int priority, String reason) {
    }

    public static List<Conflict> detect(PriceRule candidate, List<PriceRule> publishedOthers) {
        List<Conflict> conflicts = new ArrayList<>();
        if (candidate == null || publishedOthers == null) {
            return conflicts;
        }
        ScopeKey candidateScope = ScopeKey.from(candidate.conditions());
        List<long[]> candidateIntervals = quantityIntervals(candidate);

        for (PriceRule other : publishedOthers) {
            if (Objects.equals(other.ruleId(), candidate.ruleId())) {
                continue;
            }
            if (!Objects.equals(other.ruleType(), candidate.ruleType())
                    || other.priority() != candidate.priority()) {
                continue;
            }
            ScopeKey otherScope = ScopeKey.from(other.conditions());
            if (!Objects.equals(otherScope, candidateScope)) {
                continue;
            }
            List<long[]> otherIntervals = quantityIntervals(other);
            for (long[] a : candidateIntervals) {
                for (long[] b : otherIntervals) {
                    if (overlaps(a, b)) {
                        conflicts.add(new Conflict(other.ruleId(), other.ruleCode(), other.priority(),
                                "与已发布规则 " + other.ruleCode() + " 的作用域和数量区间重叠"));
                    }
                }
            }
        }
        return conflicts;
    }

    /**
     * 半开区间重叠：max(下界) &lt; min(上界)。
     */
    static boolean overlaps(long[] a, long[] b) {
        long lower = Math.max(a[0], b[0]);
        long upper = Math.min(a[1], b[1]);
        return lower < upper;
    }

    /**
     * 规则覆盖的数量区间集合：阶梯规则取各阶梯；无阶梯规则取条件 minQuantity（缺省 1）到无穷。
     */
    static List<long[]> quantityIntervals(PriceRule rule) {
        List<long[]> intervals = new ArrayList<>();
        List<RuleTier> tiers = rule.tiers();
        if (tiers != null && !tiers.isEmpty()) {
            for (RuleTier tier : tiers) {
                long upper = tier.maxQty() == null ? Long.MAX_VALUE : tier.maxQty();
                intervals.add(new long[]{tier.minQty(), upper});
            }
            return intervals;
        }
        long minQuantity = 1L;
        Map<String, Object> cond = rule.conditions();
        if (cond != null && cond.get("minQuantity") instanceof Number n) {
            minQuantity = Math.max(1L, n.longValue());
        }
        intervals.add(new long[]{minQuantity, Long.MAX_VALUE});
        return intervals;
    }

    /**
     * 作用域身份：仅包含渠道/类目/商品/SKU/分群五个维度；minQuantity 属于数量维度不参与作用域。
     */
    public record ScopeKey(
            String channelCode, String categoryId, String productId, String skuId, String userSegment) {

        static ScopeKey from(Map<String, Object> conditions) {
            if (conditions == null) {
                return new ScopeKey(null, null, null, null, null);
            }
            return new ScopeKey(
                    asString(conditions.get("channelCode")),
                    asString(conditions.get("categoryId")),
                    asString(conditions.get("productId")),
                    asString(conditions.get("skuId")),
                    asString(conditions.get("userSegment")));
        }

        private static String asString(Object value) {
            return value == null ? null : String.valueOf(value);
        }
    }
}
