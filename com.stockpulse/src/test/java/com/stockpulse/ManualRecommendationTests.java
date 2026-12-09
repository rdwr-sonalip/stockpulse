package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.service.OrderService;
import com.stockpulse.service.RecommendationProcessor;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:manualtest;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false"
})
@AutoConfigureMockMvc
@Transactional
class ManualRecommendationTests extends AuthenticatedMvcTest {
    @Autowired ObjectMapper mapper;
    @Autowired RecommendationJobRepository jobs;
    @Autowired PricingSuggestionRepository pricing;
    @Autowired ReorderSuggestionRepository reorder;
    @Autowired RecommendationProcessor processor;
    @Autowired OrderService orders;

    @Test
    void manualRequestCapturesContextAndCreatesSuggestionsWithoutOrder() throws Exception {
        String response = mvc.perform(post("/api/products/PRD-002/recommendations"))
                .andExpect(status().isAccepted())
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).get("jobId").asText();
        RecommendationJob job = jobs.findById(id).orElseThrow();
        assertEquals(null, job.getOrderId());
        assertEquals("MANUAL", job.getTriggerReasons());
        mvc.perform(get("/api/recommendation-jobs/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("MANUAL"))
                .andExpect(jsonPath("$.triggerReasons[0]").value("MANUAL"));
        processor.process(id);
        PricingSuggestion suggestion = pricing.findByJobId(id).orElseThrow();
        assertEquals(0, suggestion.getRecommendedPrice().compareTo(new BigDecimal("34.99")));
        assertTrue(reorder.findByJobId(id).isPresent());
        mvc.perform(get("/api/recommendations").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.jobId == '" + id + "' && @.source == 'MANUAL')]").isArray());
    }

    @Test
    void manualLowStockRetainsSignalAndConflictsWithActiveWork() throws Exception {
        String response = mvc.perform(post("/api/products/PRD-003/recommendations"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String id = mapper.readTree(response).get("jobId").asText();
        assertEquals("LOW_STOCK,MANUAL", jobs.findById(id).orElseThrow().getTriggerReasons());
        mvc.perform(post("/api/products/PRD-003/recommendations"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString(id)));
        var order = orders.place("PRD-003", 1, null);
        assertFalse(jobs.findByOrderId(order.getId()).isPresent());
        processor.process(id);
        assertEquals(0, pricing.findByJobId(id).orElseThrow().getRecommendedPrice()
                .compareTo(new BigDecimal("27.49")));
    }

    @Test
    void rejectsUnknownOrInvalidProductId() throws Exception {
        mvc.perform(post("/api/products/unknown/recommendations")).andExpect(status().isNotFound());
        mvc.perform(post("/api/products/{id}/recommendations", "x".repeat(33)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void multipleProductsCanHaveManualJobsWithoutOrders() throws Exception {
        mvc.perform(post("/api/products/PRD-001/recommendations")).andExpect(status().isAccepted());
        mvc.perform(post("/api/products/PRD-002/recommendations")).andExpect(status().isAccepted());
    }

    @Test
    void aSingleOutstandingSuggestionStillBlocksAManualPair() throws Exception {
        var order = orders.place("PRD-003", 1, null);
        RecommendationJob job = jobs.findByOrderId(order.getId()).orElseThrow();
        processor.process(job.getId());
        String priceId = pricing.findByJobId(job.getId()).orElseThrow().getId();
        mvc.perform(post("/api/pricing-suggestions/{id}/reject", priceId)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());
        mvc.perform(post("/api/products/PRD-003/recommendations"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value(org.hamcrest.Matchers.containsString("REORDER: " + job.getId())));
    }

    @Test
    void automaticOrderCreatesOnlyTheSuggestionTypeWhoseGuardWasReleased() throws Exception {
        var firstOrder = orders.place("PRD-003", 1, null);
        RecommendationJob firstJob = jobs.findByOrderId(firstOrder.getId()).orElseThrow();
        processor.process(firstJob.getId());
        String priceId = pricing.findByJobId(firstJob.getId()).orElseThrow().getId();
        mvc.perform(post("/api/pricing-suggestions/{id}/reject", priceId)
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk());

        var nextOrder = orders.place("PRD-003", 1, null);
        RecommendationJob nextJob = jobs.findByOrderId(nextOrder.getId()).orElseThrow();
        processor.process(nextJob.getId());
        assertTrue(pricing.findByJobId(nextJob.getId()).isPresent());
        assertFalse(reorder.findByJobId(nextJob.getId()).isPresent());
        assertTrue(reorder.findByJobId(firstJob.getId()).isPresent());
    }
}
