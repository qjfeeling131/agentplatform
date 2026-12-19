package com.acme.trade.product.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.acme.trade.product.domain.service.PricingEngine;
import com.acme.trade.product.domain.service.PricingEngine.AppliedTrace;
import com.acme.trade.product.domain.service.PricingEngine.LineInput;
import com.acme.trade.product.domain.service.PricingEngine.LineResult;
import com.acme.trade.product.domain.service.PricingEngine.MatchContext;
import com.acme.trade.product.domain.service.PricingEngine.QuoteResult;
import com.acme.trade.product.domain.service.PricingEngine.RuleSpec;
import com.acme.trade.product.domain.service.PricingEngine.Tier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 定价引擎纯单测：阶梯半开区间、优先级/具体度/ruleId 排序、
 * 负价拒绝、HALF_UP 取整、无规则原价、minQuantity 门槛与整单金额口径。
 */
class PricingEngineTest {

    private final MatchContext webContext = new MatchContext("WEB", "VIP");

    private LineInput line(int quantity, long baseUnitPrice) {
        return new LineInput("SKU-1", "PRD-1", "CAT-1", quantity, baseUnitPrice);
    }

    private Tier fixedTier(long minQty, Long maxQty, long fixedPrice) {
        return new Tier(minQty, maxQty, fixedPrice, null, null);
    }

    private RuleSpec rule(String ruleId, int priority, int specificity,
                          Map<String, Object> conditions, List<Tier> tiers) {
        return new RuleSpec(ruleId, "RUL-" + ruleId, 1L, priority, specificity,
                conditions, Map.of(), tiers);
    }

    @Test
    void lowerBoundIsInclusive() {
        RuleSpec rule = rule("R1", 100, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, 10L, 10000L), fixedTier(10, null, 9000L)));

        QuoteResult result = PricingEngine.quote(webContext, List.of(line(1, 10000L)), List.of(rule));

        LineResult lineResult = result.lines().get(0);
        assertThat(lineResult.finalUnitPrice()).isEqualTo(10000L);
        assertThat(lineResult.appliedRule()).isNotNull();
        assertThat(lineResult.appliedRule().tierMinQty()).isEqualTo(1L);
    }

    @Test
    void upperBoundIsExclusiveSoTenFallsIntoNextTier() {
        RuleSpec rule = rule("R1", 100, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, 10L, 10000L), fixedTier(10, null, 9000L)));

        QuoteResult result = PricingEngine.quote(webContext, List.of(line(10, 10000L)), List.of(rule));
        LineResult lineResult = result.lines().get(0);

        assertThat(lineResult.finalUnitPrice()).isEqualTo(9000L);
        assertThat(lineResult.totalAmount()).isEqualTo(90000L);
        assertThat(lineResult.discountAmount()).isEqualTo(10000L);
        assertThat(lineResult.appliedRule().tierMinQty()).isEqualTo(10L);
        // 整单口径：total 为折后净额，discount 为展示用优惠，payable 等于应付净额。
        assertThat(result.totalAmount()).isEqualTo(90000L);
        assertThat(result.discountAmount()).isEqualTo(10000L);
        assertThat(result.payableAmount()).isEqualTo(90000L);
        assertThat(result.appliedRules()).hasSize(1);
    }

    @Test
    void higherPriorityRuleWins() {
        RuleSpec low = rule("R-LOW", 100, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, null, 10000L)));
        RuleSpec high = rule("R-HIGH", 200, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, null, 8000L)));

        QuoteResult result = PricingEngine.quote(webContext, List.of(line(1, 10000L)),
                List.of(low, high));

        LineResult lineResult = result.lines().get(0);
        assertThat(lineResult.finalUnitPrice()).isEqualTo(8000L);
        assertThat(result.appliedRules()).extracting(AppliedTrace::ruleId)
                .containsExactly("R-HIGH");
    }

    @Test
    void moreSpecificRuleWinsAtSamePriority() {
        RuleSpec broad = rule("R-BROAD", 100, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, null, 10000L)));
        RuleSpec specific = rule("R-SPEC", 100, 2,
                Map.of("channelCode", "WEB", "skuId", "SKU-1"),
                List.of(fixedTier(1, null, 9500L)));

        QuoteResult result = PricingEngine.quote(webContext, List.of(line(1, 10000L)),
                List.of(broad, specific));

        assertThat(result.lines().get(0).finalUnitPrice()).isEqualTo(9500L);
        assertThat(result.appliedRules().get(0).ruleId()).isEqualTo("R-SPEC");
    }

    @Test
    void ruleIdLexicographicOrderBreaksTie() {
        RuleSpec zeta = rule("R-ZZZ", 100, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, null, 10000L)));
        RuleSpec alpha = rule("R-AAA", 100, 1, Map.of("channelCode", "WEB"),
                List.of(fixedTier(1, null, 9900L)));

        QuoteResult result = PricingEngine.quote(webContext, List.of(line(1, 10000L)),
                List.of(zeta, alpha));

        assertThat(result.lines().get(0).finalUnitPrice()).isEqualTo(9900L);
        assertThat(result.appliedRules().get(0).ruleId()).isEqualTo("R-AAA");
    }

    @Test
    void negativeBaseUnitPriceRejected() {
        assertThatThrownBy(() -> PricingEngine.quote(webContext, List.of(line(1, -1L)), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void halfUpRoundingIsUsedForBps() {
        // 10001 的 50.00% = 5000.5 分，HALF_UP → 5001
        assertThat(PricingEngine.applyBps(10001L, 5000)).isEqualTo(5001L);
        assertThat(PricingEngine.applyBps(10000L, 9000)).isEqualTo(9000L);
        assertThat(PricingEngine.applyBps(10000L, 0)).isZero();
        assertThatThrownBy(() -> PricingEngine.applyBps(10000L, 10_001))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void noMatchingRulesKeepsOriginalPrice() {
        RuleSpec appOnly = rule("R-APP", 100, 1, Map.of("channelCode", "APP"),
                List.of(fixedTier(1, null, 1L)));

        QuoteResult result = PricingEngine.quote(webContext, List.of(line(2, 12900L)),
                List.of(appOnly));

        LineResult lineResult = result.lines().get(0);
        assertThat(lineResult.finalUnitPrice()).isEqualTo(12900L);
        assertThat(lineResult.totalAmount()).isEqualTo(25800L);
        assertThat(lineResult.discountAmount()).isZero();
        assertThat(lineResult.appliedRule()).isNull();
        assertThat(result.totalAmount()).isEqualTo(25800L);
        assertThat(result.discountAmount()).isZero();
        assertThat(result.payableAmount()).isEqualTo(25800L);
        assertThat(result.appliedRules()).isEmpty();
    }

    @Test
    void minQuantityConditionIsEvaluatedAgainstLineQuantity() {
        RuleSpec minFive = rule("R-MIN5", 100, 2,
                Map.of("channelCode", "WEB", "minQuantity", 5),
                List.of(fixedTier(1, null, 9000L)));

        QuoteResult below = PricingEngine.quote(webContext, List.of(line(3, 10000L)),
                List.of(minFive));
        assertThat(below.lines().get(0).finalUnitPrice()).isEqualTo(10000L);
        assertThat(below.appliedRules()).isEmpty();

        QuoteResult meets = PricingEngine.quote(webContext, List.of(line(5, 10000L)),
                List.of(minFive));
        assertThat(meets.lines().get(0).finalUnitPrice()).isEqualTo(9000L);
        assertThat(meets.appliedRules()).hasSize(1);
    }
}
