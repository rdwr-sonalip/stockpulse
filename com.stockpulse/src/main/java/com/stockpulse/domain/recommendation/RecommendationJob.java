package com.stockpulse.domain.recommendation;

import com.stockpulse.domain.product.Product;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "recommendation_jobs")
public class RecommendationJob {
    @Id
    @Column(length = 36)
    private String id;
    @Column(nullable = false, length = 32)
    private String productId;
    @Column(unique = true, length = 36)
    private String orderId;
    @Column(nullable = false, length = 16)
    private String source;
    @Column(nullable = false, length = 64)
    private String triggerReasons;
    @Column(nullable = false, length = 32)
    private String strategy;
    @Column(nullable = false, length = 32)
    private String status;
    @Column(nullable = false)
    private String productName;
    @Column(nullable = false, length = 64)
    private String sku;
    @Column(nullable = false, length = 32)
    private String category;
    @Column(nullable = false, precision = 12, scale = 2)
    private BigDecimal priceAtTrigger;
    @Column(nullable = false, length = 3)
    private String currency;
    @Column(nullable = false)
    private int stockAtTrigger;
    @Column(nullable = false)
    private int thresholdAtTrigger;
    @Column(nullable = false, precision = 12, scale = 4)
    private BigDecimal recentVelocity;
    @Column(nullable = false, precision = 12, scale = 4)
    private BigDecimal baselineVelocity;
    @Column(nullable = false)
    private Instant createdAt;
    @Column(length = 500)
    private String lastError;
    @Column(length = 36)
    private String claimToken;
    private Instant leaseUntil;
    @Column(nullable = false)
    private int attempts;
    private Instant nextAttemptAt;

    protected RecommendationJob() {}

    public RecommendationJob(Product product, String orderId, String source, String reasons,
                             BigDecimal recentVelocity, BigDecimal baselineVelocity,
                             PricingStrategyType strategy, Instant now) {
        id = UUID.randomUUID().toString();
        productId = product.getId();
        this.orderId = orderId;
        this.source = source;
        triggerReasons = reasons;
        this.strategy = strategy.name();
        status = "PENDING";
        productName = product.getName();
        sku = product.getSku();
        category = product.getCategory().name();
        priceAtTrigger = product.getCurrentPrice();
        currency = product.getCurrency();
        stockAtTrigger = product.getStockLevel();
        thresholdAtTrigger = product.getReorderThreshold();
        this.recentVelocity = recentVelocity;
        this.baselineVelocity = baselineVelocity;
        createdAt = now;
    }

    public String getId() { return id; }
    public String getProductId() { return productId; }
    public String getOrderId() { return orderId; }
    public String getSource() { return source; }
    public String getTriggerReasons() { return triggerReasons; }
    public String getStrategy() { return strategy; }
    public String getStatus() { return status; }
    public BigDecimal getRecentVelocity() { return recentVelocity; }
    public BigDecimal getBaselineVelocity() { return baselineVelocity; }
    public int getStockAtTrigger() { return stockAtTrigger; }
    public Instant getCreatedAt() { return createdAt; }
    public BigDecimal getPriceAtTrigger() { return priceAtTrigger; }
    public int getThresholdAtTrigger() { return thresholdAtTrigger; }
    public String getLastError() { return lastError; }
    public String getProductName() { return productName; }
    public String getSku() { return sku; }
    public String getCategory() { return category; }
    public String getCurrency() { return currency; }
    public String getClaimToken() { return claimToken; }
    public Instant getLeaseUntil() { return leaseUntil; }
    public int getAttempts() { return attempts; }
    public Instant getNextAttemptAt() { return nextAttemptAt; }
    public void claim(String token, Instant until) {
        requireStatus(JobStatus.PENDING, JobStatus.RETRY_WAIT, JobStatus.PROCESSING);
        status = JobStatus.PROCESSING.name();
        claimToken = token;
        leaseUntil = until;
        nextAttemptAt = null;
        attempts++;
    }
    public void complete() {
        requireStatus(JobStatus.PENDING, JobStatus.PROCESSING);
        status = JobStatus.COMPLETED.name(); lastError = null; claimToken = null; leaseUntil = null; nextAttemptAt = null;
    }
    public void fail(String error) {
        requireStatus(JobStatus.PENDING, JobStatus.PROCESSING, JobStatus.RETRY_WAIT);
        status = JobStatus.FAILED.name(); lastError = error; claimToken = null; leaseUntil = null; nextAttemptAt = null;
    }
    public void retry(String error, Instant nextAttemptAt) {
        requireStatus(JobStatus.PROCESSING);
        status = JobStatus.RETRY_WAIT.name();
        lastError = error;
        claimToken = null;
        leaseUntil = null;
        this.nextAttemptAt = nextAttemptAt;
    }

    private void requireStatus(JobStatus... allowed) {
        for (JobStatus candidate : allowed) {
            if (candidate.name().equals(status)) return;
        }
        throw new IllegalStateException("Invalid recommendation job transition from " + status);
    }
}
