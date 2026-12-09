package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockpulse.ai.LlmGateway;
import com.stockpulse.ai.AdvisorException;
import com.stockpulse.domain.recommendation.PricingStrategyType;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.ProductRepository;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.service.RecommendationProcessor;
import com.stockpulse.service.RecommendationRequestService;
import com.stockpulse.service.StrategySettingsService;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.sql.Timestamp;
import java.time.Instant;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aitest;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false",
        "stockpulse.llm.provider=ollama",
        "stockpulse.llm.base-url=http://localhost:11434",
        "stockpulse.llm.model=test-model"
})
@AutoConfigureMockMvc
class AiRecommendationTests {
    @Autowired StrategySettingsService settings;
    @Autowired RecommendationRequestService requests;
    @Autowired RecommendationProcessor processor;
    @Autowired RecommendationJobRepository jobs;
    @Autowired PricingSuggestionRepository pricing;
    @Autowired ReorderSuggestionRepository reorder;
    @Autowired RecommendationGuardRepository guards;
    @Autowired ProductRepository products;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @MockitoBean LlmGateway gateway;

    @Test
    void switchingCapturesStrategyAndValidAiOutputCreatesSuggestions() {
        settings.update(PricingStrategyType.RULE_BASED);
        RecommendationJob original = requests.requestManual("PRD-001");
        settings.update(PricingStrategyType.AI);
        RecommendationJob ai = requests.requestManual("PRD-003");
        settings.update(PricingStrategyType.RULE_BASED);
        when(gateway.generate(anyString())).thenAnswer(invocation -> {
            assertFalse(org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive());
            return """
                    {"recommendedPrice":27.49,"pricingConfidence":0.8,"pricingReasoning":"Low stock.",
                     "reorderQuantity":35,"reorderConfidence":0.7,"reorderReasoning":"Demand coverage."}
                    """;
        });
        processor.process(original.getId());
        processor.process(ai.getId());
        assertEquals("RULE_BASED", jobs.findById(original.getId()).orElseThrow().getStrategy());
        assertEquals("AI", jobs.findById(ai.getId()).orElseThrow().getStrategy());
        assertEquals("COMPLETED", jobs.findById(ai.getId()).orElseThrow().getStatus());
        assertEquals(0, pricing.findByJobId(ai.getId()).orElseThrow().getConfidence().compareTo(new BigDecimal("0.8")));
        assertEquals(35, reorder.findByJobId(ai.getId()).orElseThrow().getRecommendedQuantity());
        assertEquals(0, products.findById("PRD-003").orElseThrow().getCurrentPrice().compareTo(new BigDecimal("24.99")));
    }

    @Test
    void invalidOutputRetriesThenFailsAndReleasesGuards() {
        settings.update(PricingStrategyType.AI);
        RecommendationJob job = requests.requestManual("PRD-007");
        when(gateway.generate(anyString())).thenReturn("{\"recommendedPrice\":9999}");
        for (int attempt = 1; attempt <= 3; attempt++) {
            Instant before = Instant.now();
            processor.process(job.getId());
            RecommendationJob updated = jobs.findById(job.getId()).orElseThrow();
            assertEquals(attempt, updated.getAttempts());
            assertEquals(attempt == 3 ? "FAILED" : "RETRY_WAIT", updated.getStatus());
            if (attempt < 3) {
                long seconds = attempt == 1 ? 5 : 30;
                Instant scheduled = updated.getNextAttemptAt();
                assertFalse(scheduled.isBefore(before.plusSeconds(seconds)));
                assertFalse(scheduled.isAfter(Instant.now().plusSeconds(seconds)));
                processor.process(job.getId());
                assertEquals(attempt, jobs.findById(job.getId()).orElseThrow().getAttempts());
                jdbc.update("update recommendation_jobs set next_attempt_at = ? where id = ?",
                        Timestamp.from(Instant.now().minusSeconds(1)), job.getId());
            }
        }
        verify(gateway, times(3)).generate(anyString());
        assertTrue(jobs.findById(job.getId()).orElseThrow().getLastError().contains("Invalid AI"));
        assertFalse(pricing.findByJobId(job.getId()).isPresent());
        assertFalse(reorder.findByJobId(job.getId()).isPresent());
        assertTrue(guards.findByJobId(job.getId()).isEmpty());
        settings.update(PricingStrategyType.RULE_BASED);
    }

    @Test
    void permanentProviderFailureFailsImmediatelyWithoutFallback() throws Exception {
        settings.update(PricingStrategyType.AI);
        try {
            RecommendationJob job = requests.requestManual("PRD-004");
            when(gateway.generate(anyString())).thenThrow(AdvisorException.permanent("LLM provider returned HTTP 401"));
            processor.process(job.getId());
            RecommendationJob failed = jobs.findById(job.getId()).orElseThrow();
            assertEquals("FAILED", failed.getStatus());
            assertEquals(1, failed.getAttempts());
            assertEquals("Permanent: LLM provider returned HTTP 401", failed.getLastError());
            assertEquals(null, failed.getNextAttemptAt());
            assertTrue(guards.findByJobId(job.getId()).isEmpty());
            assertTrue(pricing.findByJobId(job.getId()).isEmpty());
            assertTrue(reorder.findByJobId(job.getId()).isEmpty());
            verify(gateway, times(1)).generate(anyString());
            mvc.perform(get("/api/recommendation-jobs").param("status", "FAILED")
                            .with(user("viewer").roles("VIEWER")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$[?(@.id == '" + job.getId() + "')].lastError")
                            .value(org.hamcrest.Matchers.hasItem("Permanent: LLM provider returned HTTP 401")))
                    .andExpect(jsonPath("$[?(@.id == '" + job.getId() + "')].attempts")
                            .value(org.hamcrest.Matchers.hasItem(1)));
        } finally {
            settings.update(PricingStrategyType.RULE_BASED);
        }
    }

    @Test
    void expiredLeasePreventsOldWorkerFromOverwritingNewResult() throws Exception {
        settings.update(PricingStrategyType.AI);
        RecommendationJob job = requests.requestManual("PRD-005");
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        String oldOutput = "{\"recommendedPrice\":50,\"pricingConfidence\":0.8,\"pricingReasoning\":\"old\","
                + "\"reorderQuantity\":1,\"reorderConfidence\":0.8,\"reorderReasoning\":\"old\"}";
        String newOutput = "{\"recommendedPrice\":55,\"pricingConfidence\":0.9,\"pricingReasoning\":\"new\","
                + "\"reorderQuantity\":2,\"reorderConfidence\":0.9,\"reorderReasoning\":\"new\"}";
        java.util.concurrent.atomic.AtomicInteger calls = new java.util.concurrent.atomic.AtomicInteger();
        when(gateway.generate(anyString())).thenAnswer(invocation -> {
            if (calls.incrementAndGet() == 1) {
                firstStarted.countDown();
                if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Timed out");
                return oldOutput;
            }
            return newOutput;
        });
        var executor = Executors.newSingleThreadExecutor();
        try {
            var oldWorker = executor.submit(() -> processor.process(job.getId()));
            assertTrue(firstStarted.await(10, TimeUnit.SECONDS));
            jdbc.update("update recommendation_jobs set lease_until = ? where id = ?",
                    Timestamp.from(Instant.now().minusSeconds(1)), job.getId());
            processor.process(job.getId());
            release.countDown();
            oldWorker.get(10, TimeUnit.SECONDS);
            assertEquals(0, pricing.findByJobId(job.getId()).orElseThrow().getRecommendedPrice()
                    .compareTo(new BigDecimal("55.00")));
            assertEquals(2, reorder.findByJobId(job.getId()).orElseThrow().getRecommendedQuantity());
            assertEquals(2, jobs.findById(job.getId()).orElseThrow().getAttempts());
        } finally {
            release.countDown();
            executor.shutdownNow();
            settings.update(PricingStrategyType.RULE_BASED);
        }
    }
}
