package com.stockpulse.api.dto;

import com.stockpulse.domain.recommendation.PricingStrategyType;
import jakarta.validation.constraints.NotNull;

public record StrategyRequest(@NotNull(message = "Pricing strategy is required") PricingStrategyType pricingStrategy) {}
