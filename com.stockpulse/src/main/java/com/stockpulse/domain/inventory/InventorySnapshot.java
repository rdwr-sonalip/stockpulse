package com.stockpulse.domain.inventory;

import com.stockpulse.domain.order.OrderEvent;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "inventory_snapshots")
public class InventorySnapshot {
    @Id
    @Column(length = 36)
    private String id;
    @Column(nullable = false, length = 32)
    private String productId;
    @Column(nullable = false, unique = true, length = 36)
    private String orderId;
    @Column(nullable = false)
    private int stockBefore;
    @Column(nullable = false)
    private int stockAfter;
    @Column(nullable = false)
    private int quantitySold;
    @Column(nullable = false)
    private Instant recordedAt;
    @Column(nullable = false, precision = 12, scale = 4)
    private BigDecimal recentVelocity;
    @Column(nullable = false, precision = 12, scale = 4)
    private BigDecimal baselineVelocity;

    protected InventorySnapshot() {}

    public InventorySnapshot(OrderEvent order, Instant now, BigDecimal recentVelocity, BigDecimal baselineVelocity) {
        id = UUID.randomUUID().toString();
        productId = order.getProductId();
        orderId = order.getId();
        stockBefore = order.getStockBefore();
        stockAfter = order.getStockAfter();
        quantitySold = order.getQuantity();
        recordedAt = now;
        this.recentVelocity = recentVelocity;
        this.baselineVelocity = baselineVelocity;
    }
}
