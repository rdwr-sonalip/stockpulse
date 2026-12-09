package com.stockpulse.domain.order;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "order_events")
public class OrderEvent {
    @Id
    @Column(length = 36)
    private String id;
    @Column(nullable = false, length = 32)
    private String productId;
    @Column(nullable = false)
    private int quantity;
    @Column(nullable = false)
    private int stockBefore;
    @Column(nullable = false)
    private int stockAfter;
    @Column(unique = true, length = 128)
    private String idempotencyKey;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(nullable = false, length = 64)
    private String triggerReasons = "";

    protected OrderEvent() {}

    public OrderEvent(String productId, int quantity, int stockBefore, int stockAfter, String key, Instant now) {
        this.id = UUID.randomUUID().toString();
        this.productId = productId;
        this.quantity = quantity;
        this.stockBefore = stockBefore;
        this.stockAfter = stockAfter;
        this.idempotencyKey = key;
        this.createdAt = now;
    }

    public String getId() { return id; }
    public String getProductId() { return productId; }
    public int getQuantity() { return quantity; }
    public int getStockBefore() { return stockBefore; }
    public int getStockAfter() { return stockAfter; }
    public String getTriggerReasons() { return triggerReasons; }
    public void setTriggerReasons(String triggerReasons) { this.triggerReasons = triggerReasons; }
}
