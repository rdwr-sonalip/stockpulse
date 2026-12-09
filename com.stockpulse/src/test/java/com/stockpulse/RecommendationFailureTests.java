package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.service.OrderService;
import com.stockpulse.service.RecommendationProcessor;
import com.stockpulse.strategy.PricingStrategy;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:failuretest;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false"
})
class RecommendationFailureTests {
    @Autowired OrderService orders;
    @Autowired RecommendationProcessor processor;
    @Autowired RecommendationJobRepository jobs;
    @Autowired RecommendationGuardRepository guards;
    @Autowired PricingSuggestionRepository pricing;
    @Autowired ReorderSuggestionRepository reorder;
    @MockitoBean PricingStrategy pricingStrategy;

    @Test
    void failureRollsBackPartialSuggestionsAndReleasesGuards() {
        OrderEvent order = orders.place("PRD-003", 1, null);
        RecommendationJob job = jobs.findByOrderId(order.getId()).orElseThrow();
        when(pricingStrategy.recommend(any())).thenThrow(new IllegalStateException("strategy failed"));
        assertThrows(IllegalStateException.class, () -> processor.process(job.getId()));
        processor.fail(job.getId());
        assertEquals("FAILED", jobs.findById(job.getId()).orElseThrow().getStatus());
        assertFalse(pricing.findByJobId(job.getId()).isPresent());
        assertFalse(reorder.findByJobId(job.getId()).isPresent());
        assertFalse(guards.existsById(new RecommendationGuard.Key("PRD-003", "PRICING")));
        assertFalse(guards.existsById(new RecommendationGuard.Key("PRD-003", "REORDER")));
    }
}
