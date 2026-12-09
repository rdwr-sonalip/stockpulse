package com.stockpulse.config;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;
import org.springframework.validation.annotation.Validated;

@Component
@Validated
@ConfigurationProperties(prefix = "stockpulse.signal")
public class SignalProperties {
    @Positive
    private int recentWindowHours = 1;
    @Positive
    private int baselineWindowHours = 24;
    @DecimalMin(value = "0.0", inclusive = false)
    private BigDecimal spikeMultiplier = new BigDecimal("2.0");
    @DecimalMin(value = "0.0", inclusive = false)
    private BigDecimal minimumUnitsPerHour = new BigDecimal("3");

    public int getRecentWindowHours() { return recentWindowHours; }
    public void setRecentWindowHours(int value) { recentWindowHours = value; }
    public int getBaselineWindowHours() { return baselineWindowHours; }
    public void setBaselineWindowHours(int value) { baselineWindowHours = value; }
    public BigDecimal getSpikeMultiplier() { return spikeMultiplier; }
    public void setSpikeMultiplier(BigDecimal value) { spikeMultiplier = value; }
    public BigDecimal getMinimumUnitsPerHour() { return minimumUnitsPerHour; }
    public void setMinimumUnitsPerHour(BigDecimal value) { minimumUnitsPerHour = value; }
}
