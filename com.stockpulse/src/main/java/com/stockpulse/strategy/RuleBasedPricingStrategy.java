package com.stockpulse.strategy;

import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.config.RecommendationPolicyProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

@Component
public class RuleBasedPricingStrategy implements PricingStrategy {
    private final RecommendationPolicyProperties policy;

    public RuleBasedPricingStrategy(RecommendationPolicyProperties policy) {
        this.policy = policy;
    }

    @Override
    public Result recommend(RecommendationJob job) {
        if ("MANUAL".equals(job.getTriggerReasons())) {
            return new Result(job.getPriceAtTrigger(),
                    "Rule-based: keep the current price because no low-stock or demand-spike signal was detected.");
        }
        BigDecimal upperBound = job.getPriceAtTrigger().multiply(BigDecimal.ONE.add(policy.getMaxPriceChange()))
                .setScale(2, RoundingMode.DOWN).min(new BigDecimal("9999999999.99"));
        BigDecimal price = job.getPriceAtTrigger().multiply(BigDecimal.ONE.add(policy.getRulePriceIncrease()))
                .setScale(2, RoundingMode.HALF_UP).min(upperBound);
        return new Result(price, "Rule-based: increase the price by up to "
                + policy.getRulePriceIncrease().movePointRight(2).stripTrailingZeros().toPlainString()
                + "% in response to "
                + job.getTriggerReasons().replace(",", " and ") + ".");
    }
}
