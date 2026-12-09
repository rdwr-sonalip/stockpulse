package com.stockpulse.strategy;

import com.stockpulse.domain.recommendation.RecommendationJob;
import java.math.BigDecimal;

public interface PricingStrategy {
    Result recommend(RecommendationJob job);
    record Result(BigDecimal price, String reasoning) {}
}
