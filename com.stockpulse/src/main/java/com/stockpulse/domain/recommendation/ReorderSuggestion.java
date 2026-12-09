package com.stockpulse.domain.recommendation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.math.BigDecimal;
import java.util.UUID;

@Entity
@Table(name = "reorder_suggestions")
public class ReorderSuggestion {
    @Id @Column(length = 36) private String id;
    @Column(nullable = false, unique = true, length = 36) private String jobId;
    @Column(nullable = false, length = 32) private String productId;
    @Column(nullable = false) private int stockAtGeneration;
    @Column(nullable = false) private int recommendedQuantity;
    @Column(nullable = false, length = 1000) private String reasoning;
    @Enumerated(EnumType.STRING) @Column(nullable = false, length = 16) private SuggestionStatus status;
    @Column(nullable = false) private Instant createdAt;
    private Instant reviewedAt;
    @Column(length = 500) private String reviewNote;
    @Column(precision = 4, scale = 3) private BigDecimal confidence;

    protected ReorderSuggestion() {}

    public ReorderSuggestion(RecommendationJob job, int quantity, String reasoning, Instant now) {
        id = UUID.randomUUID().toString();
        jobId = job.getId();
        productId = job.getProductId();
        stockAtGeneration = job.getStockAtTrigger();
        recommendedQuantity = quantity;
        this.reasoning = reasoning;
        status = SuggestionStatus.PENDING;
        createdAt = now;
    }

    public ReorderSuggestion(RecommendationJob job, int quantity, String reasoning, BigDecimal confidence, Instant now) {
        this(job, quantity, reasoning, now);
        this.confidence = confidence;
    }

    public void review(SuggestionStatus decision, String note, Instant now) {
        if (status != SuggestionStatus.PENDING || decision == SuggestionStatus.PENDING) {
            throw new IllegalStateException("Invalid suggestion transition");
        }
        status = decision;
        reviewNote = note;
        reviewedAt = now;
    }
    public String getId() { return id; }
    public String getJobId() { return jobId; }
    public String getProductId() { return productId; }
    public int getStockAtGeneration() { return stockAtGeneration; }
    public int getRecommendedQuantity() { return recommendedQuantity; }
    public String getReasoning() { return reasoning; }
    public SuggestionStatus getStatus() { return status; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getReviewedAt() { return reviewedAt; }
    public String getReviewNote() { return reviewNote; }
    public BigDecimal getConfidence() { return confidence; }
}
