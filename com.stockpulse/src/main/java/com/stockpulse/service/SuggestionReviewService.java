package com.stockpulse.service;

import com.stockpulse.api.ApiException;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.ReorderSuggestion;
import com.stockpulse.domain.recommendation.SuggestionStatus;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.ProductRepository;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuggestionReviewService {
    private final ProductRepository products;
    private final PricingSuggestionRepository pricing;
    private final ReorderSuggestionRepository reorder;
    private final RecommendationGuardRepository guards;

    public SuggestionReviewService(ProductRepository products, PricingSuggestionRepository pricing,
                                   ReorderSuggestionRepository reorder, RecommendationGuardRepository guards) {
        this.products = products;
        this.pricing = pricing;
        this.reorder = reorder;
        this.guards = guards;
    }

    @Transactional
    public SuggestionStatus reviewPricing(String id, boolean accept, String note) {
        String productId = pricing.findProductId(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Pricing suggestion not found"));
        Product product = products.findForUpdate(productId).orElseThrow();
        PricingSuggestion suggestion = pricing.findForUpdate(id).orElseThrow();
        requirePending(suggestion.getStatus());
        SuggestionStatus decision = !accept ? SuggestionStatus.REJECTED
                : product.getCurrentPrice().compareTo(suggestion.getPriceAtGeneration()) != 0
                ? SuggestionStatus.STALE : SuggestionStatus.ACCEPTED;
        if (decision == SuggestionStatus.ACCEPTED) product.changePrice(suggestion.getRecommendedPrice());
        suggestion.review(decision, note, Instant.now());
        releaseGuard(suggestion.getProductId(), "PRICING", suggestion.getJobId());
        return decision;
    }

    @Transactional
    public SuggestionStatus reviewReorder(String id, boolean accept, String note) {
        String productId = reorder.findProductId(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Reorder suggestion not found"));
        Product product = products.findForUpdate(productId).orElseThrow();
        ReorderSuggestion suggestion = reorder.findForUpdate(id).orElseThrow();
        requirePending(suggestion.getStatus());
        SuggestionStatus decision = !accept ? SuggestionStatus.REJECTED
                : product.getStockLevel() != suggestion.getStockAtGeneration()
                ? SuggestionStatus.STALE : SuggestionStatus.ACCEPTED;
        suggestion.review(decision, note, Instant.now());
        releaseGuard(suggestion.getProductId(), "REORDER", suggestion.getJobId());
        return decision;
    }

    private void requirePending(SuggestionStatus status) {
        if (status != SuggestionStatus.PENDING) {
            throw new ApiException(HttpStatus.CONFLICT, "Suggestion has already been reviewed or is stale");
        }
    }

    private void releaseGuard(String productId, String type, String jobId) {
        RecommendationGuard guard = guards.findById(new RecommendationGuard.Key(productId, type)).orElseThrow();
        if (!guard.getJobId().equals(jobId)) throw new IllegalStateException("Recommendation guard owner mismatch");
        guards.delete(guard);
    }
}
