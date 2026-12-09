package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.product.ProductCategory;
import com.stockpulse.domain.recommendation.PricingStrategyType;
import com.stockpulse.domain.recommendation.RecommendationJob;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class RecommendationJobStateTests {
    @Test
    void aiRetryReclaimAndCompletionFollowAllowedTransitions() {
        RecommendationJob job = job();
        Instant now = Instant.now();
        assertThrows(IllegalStateException.class, () -> job.retry("failure", now));
        job.claim("first", now);
        job.retry("failure", now);
        job.claim("second", now);
        job.claim("recovered", now);
        assertEquals(3, job.getAttempts());
        job.complete();
        assertEquals("COMPLETED", job.getStatus());
        assertThrows(IllegalStateException.class, () -> job.claim("late", now));
        assertThrows(IllegalStateException.class, () -> job.fail("late"));
        assertThrows(IllegalStateException.class, job::complete);
    }

    @Test
    void ruleJobsCanCompleteOrFailDirectlyFromPending() {
        RecommendationJob completed = job();
        completed.complete();
        assertEquals("COMPLETED", completed.getStatus());
        RecommendationJob failed = job();
        failed.fail("failure");
        assertEquals("FAILED", failed.getStatus());
        assertThrows(IllegalStateException.class, failed::complete);
        assertThrows(IllegalStateException.class, () -> failed.retry("failure", Instant.now()));
    }

    private RecommendationJob job() {
        Product product = mock(Product.class);
        when(product.getCategory()).thenReturn(ProductCategory.HOME);
        return new RecommendationJob(product, null, "MANUAL", "MANUAL",
                BigDecimal.ZERO, BigDecimal.ZERO, PricingStrategyType.RULE_BASED, Instant.now());
    }
}
