package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockpulse.ai.AdvisorException;
import com.stockpulse.ai.AiCommerceAdvisor;
import com.stockpulse.ai.LlmGateway;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.config.RecommendationPolicyProperties;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class AiAdvisorValidationTests {
    @Test
    void rejectsMalformedAndOutOfBoundsResults() {
        RecommendationJob job = mock(RecommendationJob.class);
        when(job.getProductName()).thenReturn("Product");
        when(job.getSku()).thenReturn("SKU");
        when(job.getCategory()).thenReturn("HOME");
        when(job.getCurrency()).thenReturn("USD");
        when(job.getPriceAtTrigger()).thenReturn(new BigDecimal("100.00"));
        when(job.getRecentVelocity()).thenReturn(BigDecimal.ONE);
        when(job.getBaselineVelocity()).thenReturn(BigDecimal.ONE);
        when(job.getTriggerReasons()).thenReturn("LOW_STOCK");
        String valid = "{\"recommendedPrice\":110,\"pricingConfidence\":0.8,\"pricingReasoning\":\"reason\","
                + "\"reorderQuantity\":5,\"reorderConfidence\":0.5,\"reorderReasoning\":\"reason\"}";
        for (String invalid : new String[] {
                "{", valid.replace("110", "121"), valid.replace("110", "110.123"),
                valid.replace("0.8", "1.1"), valid.replace("\"reason\"", "\" \""),
                valid.replace("\"reorderQuantity\":5", "\"reorderQuantity\":5.5"),
                valid.replace("\"reorderQuantity\":5", "\"reorderQuantity\":10001")}) {
            LlmGateway gateway = prompt -> invalid;
            assertThrows(AdvisorException.class, () -> new AiCommerceAdvisor(gateway, new ObjectMapper(),
                    new RecommendationPolicyProperties()).recommend(job));
        }
    }
}
