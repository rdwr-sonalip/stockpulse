package com.stockpulse.domain.recommendation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

@Entity
@Table(name = "strategy_settings")
public class StrategySettings {
    @Id
    private Integer id;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private PricingStrategyType pricingStrategy;
    @Column(nullable = false)
    private Instant updatedAt;
    @Version
    private long version;

    protected StrategySettings() {}

    public PricingStrategyType getPricingStrategy() { return pricingStrategy; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }

    public void changeStrategy(PricingStrategyType strategy, Instant now) {
        pricingStrategy = strategy;
        updatedAt = now;
    }
}
