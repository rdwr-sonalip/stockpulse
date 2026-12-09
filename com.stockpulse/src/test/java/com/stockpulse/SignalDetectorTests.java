package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stockpulse.config.SignalProperties;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.recommendation.TriggerReason;
import com.stockpulse.repository.OrderEventRepository;
import com.stockpulse.service.SignalDetector;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class SignalDetectorTests {
    @Test
    void zeroBaselineStillRequiresAbsoluteMinimum() {
        Instant now = Instant.parse("2026-01-03T00:00:00Z");
        Product product = mock(Product.class);
        when(product.getId()).thenReturn("product");
        when(product.getStockLevel()).thenReturn(10);
        when(product.getReorderThreshold()).thenReturn(10);
        when(product.getVelocityObservedSince()).thenReturn(now.minus(Duration.ofHours(26)));
        OrderEventRepository orders = mock(OrderEventRepository.class);
        Instant recentStart = now.minus(Duration.ofHours(1));
        when(orders.unitsSold(eq("product"), eq(recentStart), any())).thenReturn(2L, 3L);
        when(orders.unitsSold("product", recentStart.minus(Duration.ofHours(24)), recentStart)).thenReturn(0L);
        SignalDetector detector = new SignalDetector(orders, new SignalProperties());
        assertFalse(detector.detect(product, now).reasons().contains(TriggerReason.DEMAND_SPIKE));
        assertTrue(detector.detect(product, now).reasons().contains(TriggerReason.DEMAND_SPIKE));
        assertFalse(detector.detect(product, now).reasons().contains(TriggerReason.LOW_STOCK));
    }

    @Test
    void usesMeasuredBaselineAfterFullObservation() {
        Instant now = Instant.parse("2026-01-03T00:00:00Z");
        Product product = mock(Product.class);
        when(product.getId()).thenReturn("product");
        when(product.getVelocityObservedSince()).thenReturn(now.minus(Duration.ofHours(25)));
        when(product.getSeedBaselineVelocity()).thenReturn(new BigDecimal("100"));
        OrderEventRepository orders = mock(OrderEventRepository.class);
        Instant recentStart = now.minus(Duration.ofHours(1));
        when(orders.unitsSold("product", recentStart, now.plusNanos(1000))).thenReturn(4L);
        when(orders.unitsSold("product", recentStart.minus(Duration.ofHours(24)), recentStart)).thenReturn(48L);
        SignalDetector.Result result = new SignalDetector(orders, new SignalProperties()).detect(product, now);
        assertTrue(result.reasons().contains(TriggerReason.DEMAND_SPIKE));
        assertTrue(result.baselineVelocity().compareTo(new BigDecimal("2")) == 0);
    }
}
