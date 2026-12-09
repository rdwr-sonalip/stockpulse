package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockpulse.ai.LlmGateway;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.PricingSuggestionRepository;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import java.sql.Timestamp;
import java.time.Instant;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:scheduledai;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=true",
        "stockpulse.worker.delay-ms=100",
        "stockpulse.worker.initial-delay-ms=100",
        "stockpulse.llm.provider=ollama",
        "stockpulse.llm.base-url=http://localhost:11434",
        "stockpulse.llm.model=test-model"
})
@AutoConfigureMockMvc
class ScheduledAiTests extends AuthenticatedMvcTest {
    @Autowired ObjectMapper mapper;
    @Autowired RecommendationJobRepository jobs;
    @Autowired PricingSuggestionRepository pricing;
    @Autowired JdbcTemplate jdbc;
    @MockitoBean LlmGateway gateway;

    @Test
    void configuredStrategyProducesScheduledAiSuggestionsWithConfidence() throws Exception {
        when(gateway.generate(anyString())).thenReturn(
                "{\"recommendedPrice\":27.49,\"pricingConfidence\":0.8,\"pricingReasoning\":\"Low stock\","
                        + "\"reorderQuantity\":20,\"reorderConfidence\":0.7,\"reorderReasoning\":\"Demand\"}");
        mvc.perform(put("/api/settings/strategy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pricingStrategy\":\"AI\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pricingStrategy").value("AI"));
        String response = mvc.perform(post("/api/products/PRD-003/recommendations"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).get("jobId").asText();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline && pricing.findByJobId(id).isEmpty()) Thread.sleep(100);
        assertNotNull(pricing.findByJobId(id).orElse(null));
        assertEquals("COMPLETED", jobs.findById(id).orElseThrow().getStatus());
        mvc.perform(get("/api/recommendations").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.jobId == '" + id + "' && @.type == 'PRICING')].confidence").value(0.8));
    }

    @Test
    void workerPicksUpRetryOnlyAfterItIsDue() throws Exception {
        when(gateway.generate(anyString())).thenReturn("{", 
                "{\"recommendedPrice\":34.99,\"pricingConfidence\":0.8,\"pricingReasoning\":\"No change\","
                        + "\"reorderQuantity\":20,\"reorderConfidence\":0.7,\"reorderReasoning\":\"Demand\"}");
        mvc.perform(put("/api/settings/strategy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pricingStrategy\":\"AI\"}")).andExpect(status().isOk());
        String response = mvc.perform(post("/api/products/PRD-002/recommendations"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).get("jobId").asText();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline && !jobs.findById(id).orElseThrow().getStatus().equals("RETRY_WAIT")) {
            Thread.sleep(100);
        }
        assertEquals("RETRY_WAIT", jobs.findById(id).orElseThrow().getStatus());
        assertEquals(1, jobs.findById(id).orElseThrow().getAttempts());
        jdbc.update("update recommendation_jobs set next_attempt_at = ? where id = ?",
                Timestamp.from(Instant.now().minusSeconds(1)), id);
        deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (System.nanoTime() < deadline && pricing.findByJobId(id).isEmpty()) Thread.sleep(100);
        assertNotNull(pricing.findByJobId(id).orElse(null));
        assertEquals(2, jobs.findById(id).orElseThrow().getAttempts());
        assertEquals("COMPLETED", jobs.findById(id).orElseThrow().getStatus());
    }
}
