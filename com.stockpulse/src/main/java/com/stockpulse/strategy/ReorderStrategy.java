package com.stockpulse.strategy;

import com.stockpulse.domain.recommendation.RecommendationJob;

public interface ReorderStrategy {
    Result recommend(RecommendationJob job);
    record Result(int quantity, String reasoning) {}
}
