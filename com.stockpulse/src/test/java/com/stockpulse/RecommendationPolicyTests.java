package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockpulse.ai.AdvisorException;
import com.stockpulse.ai.AiCommerceAdvisor;
import com.stockpulse.config.RecommendationPolicyProperties;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.strategy.RuleBasedPricingStrategy;
import com.stockpulse.strategy.RuleBasedReorderStrategy;
import jakarta.validation.Validation;
import java.math.BigDecimal;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class RecommendationPolicyTests {
    @Test
    void appliesConfiguredRulesAndLimits() {
        var policy = new RecommendationPolicyProperties();
        policy.setMaxPriceChange(new BigDecimal("0.05"));
        policy.setRulePriceIncrease(new BigDecimal("0.05"));
        policy.setCoverageHours(10);
        policy.setThresholdMultiplier(3);
        policy.setMaxReorderQuantity(12);
        var job = job(new BigDecimal("100.00"));
        assertEquals(new BigDecimal("105.00"), new RuleBasedPricingStrategy(policy).recommend(job).price());
        var reorder = new RuleBasedReorderStrategy(policy).recommend(job);
        assertEquals(12, reorder.quantity());
        assertTrue(reorder.reasoning().contains("10 hours"));
        assertTrue(reorder.reasoning().contains("capped at 12"));

        var small = job(new BigDecimal("0.05"));
        assertEquals(new BigDecimal("0.05"), new RuleBasedPricingStrategy(policy).recommend(small).price());
    }

    @Test
    void aiPromptAndValidationUseSameConfiguredBounds() {
        var policy = new RecommendationPolicyProperties();
        policy.setMaxPriceChange(new BigDecimal("0.05"));
        policy.setMaxReorderQuantity(12);
        AtomicReference<String> prompt = new AtomicReference<>();
        String response = """
                {"recommendedPrice":105,"pricingConfidence":0.8,"pricingReasoning":"reason",
                 "reorderQuantity":12,"reorderConfidence":0.7,"reorderReasoning":"reason"}
                """;
        var advisor = new AiCommerceAdvisor(input -> { prompt.set(input); return response; }, new ObjectMapper(), policy);
        assertEquals(new BigDecimal("105.00"), advisor.recommend(job(new BigDecimal("100.00"))).price());
        assertTrue(prompt.get().contains("within 5%"));
        assertTrue(prompt.get().contains("integer 0 to 12"));
        for (String invalid : new String[] {response.replace("105", "105.01"),
                response.replace("105", "94.99"), response.replace("12", "13")}) {
            var invalidAdvisor = new AiCommerceAdvisor(input -> invalid, new ObjectMapper(), policy);
            assertThrows(AdvisorException.class, () -> invalidAdvisor.recommend(job(new BigDecimal("100.00"))));
        }
    }

    @Test
    void rejectsInvalidPolicyConfiguration() {
        var policy = new RecommendationPolicyProperties();
        policy.setRulePriceIncrease(new BigDecimal("0.3"));
        policy.setCoverageHours(0);
        policy.setMaxReorderQuantity(-1);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var violations = factory.getValidator().validate(policy);
            assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("rulePriceIncreaseWithinLimit")));
            assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("coverageHours")));
            assertTrue(violations.stream().anyMatch(v -> v.getPropertyPath().toString().equals("maxReorderQuantity")));
        }
    }

    private RecommendationJob job(BigDecimal price) {
        RecommendationJob job = mock(RecommendationJob.class);
        when(job.getProductName()).thenReturn("Product");
        when(job.getSku()).thenReturn("SKU");
        when(job.getCategory()).thenReturn("HOME");
        when(job.getCurrency()).thenReturn("USD");
        when(job.getPriceAtTrigger()).thenReturn(price);
        when(job.getRecentVelocity()).thenReturn(new BigDecimal("2"));
        when(job.getBaselineVelocity()).thenReturn(BigDecimal.ONE);
        when(job.getThresholdAtTrigger()).thenReturn(10);
        when(job.getStockAtTrigger()).thenReturn(5);
        when(job.getTriggerReasons()).thenReturn("LOW_STOCK");
        return job;
    }
}
