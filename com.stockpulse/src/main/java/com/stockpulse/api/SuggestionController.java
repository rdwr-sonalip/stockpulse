package com.stockpulse.api;

import com.stockpulse.api.dto.ReviewRequest;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.ReorderSuggestion;
import com.stockpulse.domain.recommendation.SuggestionStatus;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.service.SuggestionReviewService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class SuggestionController {
    private final PricingSuggestionRepository pricing;
    private final ReorderSuggestionRepository reorder;
    private final RecommendationJobRepository jobs;
    private final SuggestionReviewService review;

    public SuggestionController(PricingSuggestionRepository pricing, ReorderSuggestionRepository reorder,
                                RecommendationJobRepository jobs, SuggestionReviewService review) {
        this.pricing = pricing;
        this.reorder = reorder;
        this.jobs = jobs;
        this.review = review;
    }

    @GetMapping("/recommendations")
    public List<SuggestionResponse> list(@RequestParam(value = "status", defaultValue = "PENDING")
                                         SuggestionStatus status) {
        List<SuggestionResponse> result = new ArrayList<>();
        for (PricingSuggestion suggestion : pricing.findByStatusOrderByCreatedAtDesc(status)) {
            RecommendationJob job = jobs.findById(suggestion.getJobId()).orElseThrow();
            result.add(new SuggestionResponse(suggestion.getId(), "PRICING", suggestion.getProductId(),
                    job.getId(), job.getSource(), List.of(job.getTriggerReasons().split(",")), job.getStrategy(),
                    suggestion.getStatus(), suggestion.getPriceAtGeneration(), suggestion.getRecommendedPrice(),
                    null, null, suggestion.getConfidence(), suggestion.getReasoning(), suggestion.getCreatedAt(),
                    suggestion.getReviewedAt(), suggestion.getReviewNote()));
        }
        for (ReorderSuggestion suggestion : reorder.findByStatusOrderByCreatedAtDesc(status)) {
            RecommendationJob job = jobs.findById(suggestion.getJobId()).orElseThrow();
            result.add(new SuggestionResponse(suggestion.getId(), "REORDER", suggestion.getProductId(),
                    job.getId(), job.getSource(), List.of(job.getTriggerReasons().split(",")), job.getStrategy(),
                    suggestion.getStatus(), null, null, suggestion.getStockAtGeneration(),
                    suggestion.getRecommendedQuantity(), suggestion.getConfidence(), suggestion.getReasoning(), suggestion.getCreatedAt(),
                    suggestion.getReviewedAt(), suggestion.getReviewNote()));
        }
        result.sort(Comparator.comparing(SuggestionResponse::createdAt).reversed());
        return result;
    }

    @PostMapping("/pricing-suggestions/{id}/{decision}")
    public ReviewResponse pricing(@PathVariable("id") @NotBlank @Size(max = 36) String id,
                                  @PathVariable("decision") ReviewDecision decision,
                                  @Valid @RequestBody ReviewRequest request) {
        SuggestionStatus status = review.reviewPricing(id, decision == ReviewDecision.accept, request.note());
        return response(id, status);
    }

    @PostMapping("/reorder-suggestions/{id}/{decision}")
    public ReviewResponse reorder(@PathVariable("id") @NotBlank @Size(max = 36) String id,
                                  @PathVariable("decision") ReviewDecision decision,
                                  @Valid @RequestBody ReviewRequest request) {
        SuggestionStatus status = review.reviewReorder(id, decision == ReviewDecision.accept, request.note());
        return response(id, status);
    }

    private ReviewResponse response(String id, SuggestionStatus status) {
        if (status == SuggestionStatus.STALE) {
            throw new ApiException(HttpStatus.CONFLICT, "Suggestion is stale; request a new recommendation");
        }
        return new ReviewResponse(id, status);
    }

    public enum ReviewDecision { accept, reject }
    public record ReviewResponse(String id, SuggestionStatus status) {}
    public record SuggestionResponse(String id, String type, String productId, String jobId, String source,
                                     List<String> triggerReasons, String strategy, SuggestionStatus status,
                                     BigDecimal priceAtGeneration, BigDecimal recommendedPrice,
                                     Integer stockAtGeneration, Integer recommendedQuantity, BigDecimal confidence, String reasoning,
                                     Instant createdAt, Instant reviewedAt, String reviewNote) {}
}
