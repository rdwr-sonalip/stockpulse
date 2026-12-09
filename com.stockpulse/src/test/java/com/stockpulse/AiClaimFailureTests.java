package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;

import com.stockpulse.ai.LlmGateway;
import com.stockpulse.domain.recommendation.PricingStrategyType;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.service.AiJobProcessor;
import com.stockpulse.service.RecommendationProcessor;
import com.stockpulse.service.RecommendationRequestService;
import com.stockpulse.service.StrategySettingsService;
import com.stockpulse.worker.RecommendationWorker;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:aiclaimfailure;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false",
        "stockpulse.llm.provider=ollama",
        "stockpulse.llm.base-url=http://localhost:11434",
        "stockpulse.llm.model=test-model"
})
class AiClaimFailureTests {
    @Autowired StrategySettingsService settings;
    @Autowired RecommendationRequestService requests;
    @Autowired RecommendationJobRepository jobs;
    @Autowired RecommendationGuardRepository guards;
    @Autowired RecommendationProcessor processor;
    @MockitoSpyBean AiJobProcessor aiProcessor;
    @MockitoBean LlmGateway gateway;

    @Test
    void aiFailureBeforeClaimKeepsJobAndGuardsForLaterPoll() {
        settings.update(PricingStrategyType.AI);
        RecommendationJob job = requests.requestManual("PRD-004");
        doThrow(new IllegalStateException("claim transaction unavailable"))
                .doCallRealMethod().when(aiProcessor).process(job.getId());
        when(gateway.generate(anyString())).thenReturn(
                "{\"recommendedPrice\":39.99,\"pricingConfidence\":0.8,\"pricingReasoning\":\"No change\","
                + "\"reorderQuantity\":20,\"reorderConfidence\":0.7,\"reorderReasoning\":\"Coverage\"}");
        RecommendationWorker worker = new RecommendationWorker(jobs, processor);

        worker.processPending();
        RecommendationJob pending = jobs.findById(job.getId()).orElseThrow();
        assertEquals("PENDING", pending.getStatus());
        assertEquals(0, pending.getAttempts());
        assertEquals(2, guards.findByJobId(job.getId()).size());

        worker.processPending();
        assertEquals("COMPLETED", jobs.findById(job.getId()).orElseThrow().getStatus());
        assertEquals(2, guards.findByJobId(job.getId()).size());
    }
}
