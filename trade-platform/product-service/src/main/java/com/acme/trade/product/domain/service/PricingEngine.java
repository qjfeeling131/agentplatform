package com.acme.trade.product.domain.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 确定性定价引擎（纯 Java，无 Spring/DB/Jackson 依赖）。
 *
 * <p>核心语义（实施计划 §3.11）：</p>
 * <ul>
 *   <li>金额一律 long 分，禁止负价（入参负价抛 {@link IllegalArgumentException}）；</li>
 *   <li>条件白名单字段：channelCode / userSegment / categoryId / productId / skuId / minQuantity，
 *       条件全部满足才命中，未知字段抛异常（应用层在规则校验时先行拦截）；</li>
 *   <li>多规则排序：priority 降序 → 特异性（条件字段数）降序 → ruleId 升序；</li>
 *   <li>阶梯选档：{@code minQty <= quantity < maxQty}，maxQty 为 null 表示无穷；</li>
 *   <li>折扣支持 FIXED_PRICE / DISCOUNT_BPS（HALF_UP）/ UNIT_DISCOUNT；</li>
 *   <li>无规则命中时按基础价原价返回，discount=0、appliedRules 为空。</li>
 * </ul>
 */
public final class PricingEngine {

    public static final String CALC_FIXED_PRICE = "FIXED_PRICE";
    public static final String CALC_DISCOUNT_BPS = "DISCOUNT_BPS";
    public static final String CALC_UNIT_DISCOUNT = "UNIT_DISCOUNT";

    private PricingEngine() {
    }

    /**
     * 阶梯定义。
     *
     * @param calculationType 计算类型：FIXED_PRICE / DISCOUNT_BPS / UNIT_DISCOUNT
     * @param maxQty 上界（不含），null 表示无穷
     */
    public record Tier(
            long minQty, Long maxQty, String calculationType,
            Long fixedPrice, Integer discountBps, Long unitDiscount) {

        /**
         * 兼容未显式携带 calculationType 的构造：按已提供的金额分量推断计算类型，
         * 推断优先级与应用层 RuleTierInput 缺省规则保持一致（固定价 → 基点折扣 → 单件减免）。
         */
        public Tier(long minQty, Long maxQty, Long fixedPrice, Integer discountBps, Long unitDiscount) {
            this(minQty, maxQty, deriveCalculationType(fixedPrice, discountBps, unitDiscount),
                    fixedPrice, discountBps, unitDiscount);
        }

        private static String deriveCalculationType(Long fixedPrice, Integer discountBps, Long unitDiscount) {
            if (fixedPrice != null) {
                return PricingEngine.CALC_FIXED_PRICE;
            }
            if (discountBps != null) {
                return PricingEngine.CALC_DISCOUNT_BPS;
            }
            return PricingEngine.CALC_UNIT_DISCOUNT;
        }
    }

    /**
     * 引擎使用的规则规格（由应用层从持久化模型转换）。
     */
    public record RuleSpec(
            String ruleId, String ruleCode, long version, int priority, int specificity,
            Map<String, Object> conditions, Map<String, Object> actions, List<Tier> tiers) {
    }

    /**
     * 单行试算输入。
     */
    public record LineInput(
            String skuId, String productId, String categoryId, int quantity, long baseUnitPrice) {
    }

    /**
     * 报价上下文（渠道 / 用户分群）。
     */
    public record MatchContext(String channelCode, String userSegment) {
    }

    /**
     * 命中规则 trace。
     */
    public record AppliedTrace(
            String ruleId, String ruleCode, long version,
            Long tierMinQty, Long tierMaxQty, int quantity,
            long baseUnitPrice, long finalUnitPrice, long lineTotalAmount, long discountAmount,
            String calculationType, Long calculationValue) {
    }

    /**
     * 单行计算结果。
     */
    public record LineResult(
            String skuId, int quantity, long baseUnitPrice, long finalUnitPrice,
            long totalAmount, long discountAmount, AppliedTrace appliedRule) {
    }

    /**
     * 整单试算结果。
     */
    public record QuoteResult(
            List<LineResult> lines, long totalAmount, long discountAmount, long payableAmount,
            List<AppliedTrace> appliedRules) {
    }

    /**
     * 对全部条目执行确定性试算。
     */
    public static QuoteResult quote(MatchContext context, List<LineInput> inputs, List<RuleSpec> rules) {
        if (inputs == null || inputs.isEmpty()) {
            throw new IllegalArgumentException("报价条目不能为空");
        }
        List<RuleSpec> sortedRules = rules == null ? List.of() : rules.stream()
                .sorted(Comparator
                        .comparingInt(RuleSpec::priority).reversed()
                        .thenComparing(Comparator.comparingInt(RuleSpec::specificity).reversed())
                        .thenComparing(r -> r.ruleId() == null ? "" : r.ruleId()))
                .toList();

        List<LineResult> lines = new ArrayList<>();
        List<AppliedTrace> traces = new ArrayList<>();
        long totalAmount = 0L;
        long discountAmount = 0L;

        for (LineInput input : inputs) {
            LineResult result = quoteLine(context, input, sortedRules);
            lines.add(result);
            totalAmount = Math.addExact(totalAmount, result.totalAmount());
            discountAmount = Math.addExact(discountAmount, result.discountAmount());
            if (result.appliedRule() != null) {
                traces.add(result.appliedRule());
            }
        }
        // 每行 totalAmount 已经是折后净额（finalUnitPrice * quantity），因此整单 totalAmount 即应付总额；
        // discountAmount 仅作为“共优惠多少”的展示口径累加，不能再次从 totalAmount 中扣减。
        long payableAmount = totalAmount;
        if (payableAmount < 0) {
            throw new IllegalStateException("应付金额不能为负");
        }
        return new QuoteResult(List.copyOf(lines), totalAmount, discountAmount, payableAmount, List.copyOf(traces));
    }

    private static LineResult quoteLine(MatchContext context, LineInput input, List<RuleSpec> sortedRules) {
        if (input.quantity() <= 0) {
            throw new IllegalArgumentException("购买数量必须为正整数: " + input.quantity());
        }
        if (input.baseUnitPrice() < 0) {
            throw new IllegalArgumentException("基础单价不能为负: " + input.baseUnitPrice());
        }

        for (RuleSpec rule : sortedRules) {
            if (!matchesAllConditions(rule.conditions(), input, context)) {
                continue;
            }
            Computed computation = applyRule(rule, input.baseUnitPrice(), input.quantity());
            if (computation == null) {
                // 阶梯规则但数量未落入任何阶梯：该规则对本行不适用，继续尝试下一条。
                continue;
            }
            long gross = Math.multiplyExact(input.baseUnitPrice(), (long) input.quantity());
            long net = Math.multiplyExact(computation.finalUnitPrice(), (long) input.quantity());
            long lineDiscount = Math.subtractExact(gross, net);
            if (lineDiscount < 0) {
                throw new IllegalArgumentException("优惠后金额高于原价，规则不允许加价: ruleId=" + rule.ruleId());
            }
            AppliedTrace trace = new AppliedTrace(
                    rule.ruleId(), rule.ruleCode(), rule.version(),
                    computation.tierMinQty(), computation.tierMaxQty(), input.quantity(),
                    input.baseUnitPrice(), computation.finalUnitPrice(), net, lineDiscount,
                    computation.calculationType(), computation.calculationValue());
            return new LineResult(input.skuId(), input.quantity(), input.baseUnitPrice(),
                    computation.finalUnitPrice(), net, lineDiscount, trace);
        }

        long gross = Math.multiplyExact(input.baseUnitPrice(), (long) input.quantity());
        return new LineResult(input.skuId(), input.quantity(), input.baseUnitPrice(),
                input.baseUnitPrice(), gross, 0L, null);
    }

    private record Computed(long finalUnitPrice, Long tierMinQty, Long tierMaxQty,
                            String calculationType, Long calculationValue) {
    }

    private static Computed applyRule(RuleSpec rule, long baseUnitPrice, int quantity) {
        List<Tier> tiers = rule.tiers() == null ? List.of() : rule.tiers();
        if (!tiers.isEmpty()) {
            Tier tier = tiers.stream()
                    .sorted(Comparator.comparingLong(Tier::minQty))
                    .filter(t -> quantity >= t.minQty() && (t.maxQty() == null || quantity < t.maxQty()))
                    .findFirst()
                    .orElse(null);
            if (tier == null) {
                return null;
            }
            long finalPrice = computeTierPrice(tier, baseUnitPrice);
            return new Computed(finalPrice, tier.minQty(), tier.maxQty(),
                    tier.calculationType(), tierValue(tier));
        }
        Map<String, Object> actions = rule.actions();
        if (actions == null || actions.isEmpty()) {
            return new Computed(baseUnitPrice, null, null, "NONE", 0L);
        }
        String type = String.valueOf(actions.getOrDefault("type", CALC_DISCOUNT_BPS));
        return switch (type) {
            case CALC_FIXED_PRICE -> {
                long fixed = asLong(actions.get("value"), "actions.value");
                validateNonNegative(fixed, "固定价");
                yield new Computed(fixed, null, null, CALC_FIXED_PRICE, fixed);
            }
            case CALC_UNIT_DISCOUNT -> {
                long off = asLong(actions.get("value"), "actions.value");
                validateNonNegative(off, "单件减免");
                long finalPrice = Math.max(0L, Math.subtractExact(baseUnitPrice, off));
                yield new Computed(finalPrice, null, null, CALC_UNIT_DISCOUNT, off);
            }
            case CALC_DISCOUNT_BPS -> {
                int bps = (int) asLong(actions.get("value"), "actions.value");
                long finalPrice = applyBps(baseUnitPrice, bps);
                yield new Computed(finalPrice, null, null, CALC_DISCOUNT_BPS, (long) bps);
            }
            default -> throw new IllegalArgumentException("不支持的动作类型: " + type);
        };
    }

    private static long computeTierPrice(Tier tier, long baseUnitPrice) {
        if (CALC_FIXED_PRICE.equals(tier.calculationType())) {
            if (tier.fixedPrice() == null) {
                throw new IllegalArgumentException("FIXED_PRICE 阶梯缺少 price 金额");
            }
            validateNonNegative(tier.fixedPrice(), "阶梯价");
            return tier.fixedPrice();
        }
        if (CALC_UNIT_DISCOUNT.equals(tier.calculationType())) {
            if (tier.unitDiscount() == null) {
                throw new IllegalArgumentException("UNIT_DISCOUNT 阶梯缺少 unitDiscount 金额");
            }
            validateNonNegative(tier.unitDiscount(), "阶梯减免");
            return Math.max(0L, Math.subtractExact(baseUnitPrice, tier.unitDiscount()));
        }
        // 默认 DISCOUNT_BPS
        if (tier.discountBps() == null) {
            throw new IllegalArgumentException("DISCOUNT_BPS 阶梯缺少 discountBps");
        }
        return applyBps(baseUnitPrice, tier.discountBps());
    }

    private static Long tierValue(Tier tier) {
        if (CALC_FIXED_PRICE.equals(tier.calculationType())) {
            return tier.fixedPrice();
        }
        if (CALC_UNIT_DISCOUNT.equals(tier.calculationType())) {
            return tier.unitDiscount();
        }
        return tier.discountBps() == null ? null : tier.discountBps().longValue();
    }

    /**
     * 基点折扣：10000 = 原价（不打折），9000 = 9 折；HALF_UP 舍入到整分。
     */
    public static long applyBps(long baseAmount, int bps) {
        validateNonNegative(baseAmount, "基础金额");
        if (bps < 0 || bps > 10_000) {
            throw new IllegalArgumentException("折扣基点必须在 0..10000 之间，实际: " + bps);
        }
        return new BigDecimal(baseAmount)
                .multiply(BigDecimal.valueOf(bps))
                .divide(BigDecimal.valueOf(10_000L), RoundingMode.HALF_UP)
                .longValueExact();
    }

    private static void validateNonNegative(long value, String label) {
        if (value < 0) {
            throw new IllegalArgumentException(label + "不能为负: " + value);
        }
    }

    private static boolean matchesAllConditions(Map<String, Object> conditions,
                                                 LineInput line, MatchContext context) {
        if (conditions == null || conditions.isEmpty()) {
            return true;
        }
        for (Map.Entry<String, Object> entry : conditions.entrySet()) {
            if (!conditionMatches(entry.getKey(), entry.getValue(), line, context)) {
                return false;
            }
        }
        return true;
    }

    /**
     * 白名单条件匹配。包级可见便于单元测试直接覆盖。
     */
    static boolean conditionMatches(String field, Object expected, LineInput line, MatchContext context) {
        if (expected == null) {
            return true;
        }
        return switch (field) {
            case "channelCode" -> stringEquals(context == null ? null : context.channelCode(), expected);
            case "userSegment" -> stringEquals(context == null ? null : context.userSegment(), expected);
            case "skuId" -> stringEquals(line.skuId(), expected);
            case "productId" -> stringEquals(line.productId(), expected);
            case "categoryId" -> stringEquals(line.categoryId(), expected);
            case "minQuantity" -> line.quantity() >= (int) asLong(expected, "minQuantity");
            default -> throw new IllegalArgumentException("不支持的条件字段: " + field);
        };
    }

    private static boolean stringEquals(String actual, Object expected) {
        return actual != null && actual.equals(String.valueOf(expected));
    }

    private static long asLong(Object value, String field) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + " 不是合法整数: " + value);
        }
    }
}
