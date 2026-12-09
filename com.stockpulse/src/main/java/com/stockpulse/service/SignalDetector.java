package com.stockpulse.service;

import com.stockpulse.config.SignalProperties;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.recommendation.TriggerReason;
import com.stockpulse.repository.OrderEventRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.Set;
import org.springframework.stereotype.Service;

@Service
public class SignalDetector {
    private final OrderEventRepository orders;
    private final SignalProperties config;

    public SignalDetector(OrderEventRepository orders, SignalProperties config) {
        this.orders = orders;
        this.config = config;
    }

    public Result detect(Product product, Instant now) {
        Instant recentStart = now.minus(Duration.ofHours(config.getRecentWindowHours()));
        Instant baselineStart = recentStart.minus(Duration.ofHours(config.getBaselineWindowHours()));
        // Include orders timestamped exactly at the observation time.
        Instant end = now.plusNanos(1000);
        BigDecimal recent = rate(orders.unitsSold(product.getId(), recentStart, end), config.getRecentWindowHours());
        BigDecimal baseline = product.getVelocityObservedSince().isAfter(baselineStart)
                ? product.getSeedBaselineVelocity().setScale(4)
                : rate(orders.unitsSold(product.getId(), baselineStart, recentStart), config.getBaselineWindowHours());
        Set<TriggerReason> reasons = EnumSet.noneOf(TriggerReason.class);
        if (product.getStockLevel() < product.getReorderThreshold()) {
            reasons.add(TriggerReason.LOW_STOCK);
        }
        if (recent.compareTo(config.getMinimumUnitsPerHour()) >= 0
                && recent.compareTo(baseline.multiply(config.getSpikeMultiplier())) >= 0) {
            reasons.add(TriggerReason.DEMAND_SPIKE);
        }
        return new Result(recent, baseline, Set.copyOf(reasons));
    }

    private BigDecimal rate(long units, int hours) {
        return BigDecimal.valueOf(units).divide(BigDecimal.valueOf(hours), 4, RoundingMode.HALF_UP);
    }

    public record Result(BigDecimal recentVelocity, BigDecimal baselineVelocity, Set<TriggerReason> reasons) {}
}
