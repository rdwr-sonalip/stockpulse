package com.stockpulse.domain.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "products")
public class Product {
    @Id
    @Column(length = 32)
    private String id;
    @Column(nullable = false, unique = true, length = 64)
    private String sku;
    @Column(nullable = false)
    private String name;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ProductCategory category;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal currentPrice;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false)
    private int stockLevel;
    @Column(nullable = false)
    private int reorderThreshold;
    @Column(nullable = false, precision = 10, scale = 2)
    private BigDecimal seedBaselineVelocity;
    @Column(nullable = false)
    private Instant velocityObservedSince;
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ProductStatus status;
    @Version
    private long version;

    protected Product() {}

    public void sell(int quantity) {
        if (quantity <= 0 || quantity > stockLevel || status != ProductStatus.ACTIVE) {
            throw new IllegalArgumentException("Invalid sale for the current product state");
        }

        stockLevel -= quantity;
        if (stockLevel == 0) {
            status = ProductStatus.OUT_OF_STOCK;
        }
    }

    public void changePrice(BigDecimal price) {
        if (price == null || price.signum() <= 0 || price.scale() > 2 || price.precision() > 12) {
            throw new IllegalArgumentException("Invalid price");
        }
        currentPrice = price;
    }

    public String getId() { return id; }
    public String getSku() { return sku; }
    public String getName() { return name; }
    public ProductCategory getCategory() { return category; }
    public BigDecimal getCurrentPrice() { return currentPrice; }
    public String getCurrency() { return currency; }
    public int getStockLevel() { return stockLevel; }
    public int getReorderThreshold() { return reorderThreshold; }
    public BigDecimal getSeedBaselineVelocity() { return seedBaselineVelocity; }
    public Instant getVelocityObservedSince() { return velocityObservedSince; }
    public ProductStatus getStatus() { return status; }
}
