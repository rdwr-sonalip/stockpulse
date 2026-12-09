package com.stockpulse.strategy;

import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.config.RecommendationPolicyProperties;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

@Component
public class RuleBasedReorderStrategy implements ReorderStrategy {
    private final RecommendationPolicyProperties policy;

    public RuleBasedReorderStrategy(RecommendationPolicyProperties policy) {
        this.policy = policy;
    }

    @Override
    public Result recommend(RecommendationJob job) {
        BigDecimal coverage = job.getRecentVelocity().multiply(BigDecimal.valueOf(policy.getCoverageHours())).setScale(0, RoundingMode.CEILING);
        BigDecimal threshold = BigDecimal.valueOf(job.getThresholdAtTrigger()).multiply(BigDecimal.valueOf(policy.getThresholdMultiplier()));
        int quantity = coverage.max(threshold).subtract(BigDecimal.valueOf(job.getStockAtTrigger()))
                .max(BigDecimal.ZERO).min(BigDecimal.valueOf(policy.getMaxReorderQuantity())).intValueExact();
        return new Result(quantity, "Rule-based: target the greater of " + policy.getCoverageHours()
                + " hours of recent demand or " + policy.getThresholdMultiplier() + " times the threshold,"
                + " minus current stock; capped at " + policy.getMaxReorderQuantity() + " units.");
    }
}
