package com.stockpulse.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@Validated
@ConfigurationProperties(prefix = "stockpulse.recommendation")
public class RecommendationPolicyProperties {
    @NotNull @DecimalMin("0.0") @DecimalMax("1.0")
    private BigDecimal maxPriceChange = new BigDecimal("0.20");
    @NotNull @DecimalMin("0.0") @DecimalMax("1.0")
    private BigDecimal rulePriceIncrease = new BigDecimal("0.10");
    @Positive
    private int coverageHours = 24;
    @Positive
    private int thresholdMultiplier = 2;
    @PositiveOrZero
    private int maxReorderQuantity = 10000;

    @AssertTrue(message = "rule-price-increase must not exceed max-price-change")
    public boolean isRulePriceIncreaseWithinLimit() {
        return rulePriceIncrease == null || maxPriceChange == null
                || rulePriceIncrease.compareTo(maxPriceChange) <= 0;
    }

    public BigDecimal getMaxPriceChange() { return maxPriceChange; }
    public void setMaxPriceChange(BigDecimal value) { maxPriceChange = value; }
    public BigDecimal getRulePriceIncrease() { return rulePriceIncrease; }
    public void setRulePriceIncrease(BigDecimal value) { rulePriceIncrease = value; }
    public int getCoverageHours() { return coverageHours; }
    public void setCoverageHours(int value) { coverageHours = value; }
    public int getThresholdMultiplier() { return thresholdMultiplier; }
    public void setThresholdMultiplier(int value) { thresholdMultiplier = value; }
    public int getMaxReorderQuantity() { return maxReorderQuantity; }
    public void setMaxReorderQuantity(int value) { maxReorderQuantity = value; }
}
