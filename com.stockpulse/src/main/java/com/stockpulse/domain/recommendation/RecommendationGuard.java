package com.stockpulse.domain.recommendation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;

@Entity
@Table(name = "recommendation_guards")
@IdClass(RecommendationGuard.Key.class)
public class RecommendationGuard {
    @Id
    @Column(length = 32)
    private String productId;
    @Id
    @Column(length = 16)
    private String suggestionType;
    @Column(nullable = false, length = 36)
    private String jobId;

    protected RecommendationGuard() {}

    public RecommendationGuard(String productId, String suggestionType, String jobId) {
        this.productId = productId;
        this.suggestionType = suggestionType;
        this.jobId = jobId;
    }

    public String getSuggestionType() { return suggestionType; }
    public String getJobId() { return jobId; }
    public record Key(String productId, String suggestionType) implements Serializable {}
}
