package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.ReorderSuggestion;
import com.stockpulse.domain.recommendation.SuggestionStatus;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.ProductRepository;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.service.OrderService;
import com.stockpulse.service.RecommendationProcessor;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "stockpulse.worker.enabled=false")
@AutoConfigureMockMvc
@Transactional
class RecommendationFlowTests extends AuthenticatedMvcTest {
    @Autowired OrderService orders;
    @Autowired RecommendationProcessor processor;
    @Autowired RecommendationJobRepository jobs;
    @Autowired PricingSuggestionRepository pricing;
    @Autowired ReorderSuggestionRepository reorder;
    @Autowired RecommendationGuardRepository guards;
    @Autowired ProductRepository products;

    @Test
    void processesJobAndAcceptsPriceAndReorder() throws Exception {
        RecommendationJob job = createJob("PRD-003", 1);
        processor.process(job.getId());
        processor.process(job.getId());
        PricingSuggestion price = pricing.findByJobId(job.getId()).orElseThrow();
        ReorderSuggestion stock = reorder.findByJobId(job.getId()).orElseThrow();
        assertEquals(0, price.getRecommendedPrice().compareTo(new BigDecimal("27.49")));
        assertEquals(23, stock.getRecommendedQuantity());
        assertEquals("COMPLETED", job.getStatus());
        mvc.perform(get("/api/recommendations").param("status", "PENDING"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[?(@.jobId == '" + job.getId() + "')]").isArray())
                .andExpect(jsonPath("$[?(@.type == 'PRICING')].recommendedPrice").isNotEmpty())
                .andExpect(jsonPath("$[?(@.type == 'PRICING')].priceAtGeneration").isNotEmpty())
                .andExpect(jsonPath("$[?(@.type == 'REORDER')].recommendedQuantity").isNotEmpty())
                .andExpect(jsonPath("$[?(@.type == 'REORDER')].stockAtGeneration").isNotEmpty())
                .andExpect(jsonPath("$[0].id").isString())
                .andExpect(jsonPath("$[0].productId").isString())
                .andExpect(jsonPath("$[0].source").value("AUTO"))
                .andExpect(jsonPath("$[0].strategy").value("RULE_BASED"))
                .andExpect(jsonPath("$[0].status").value("PENDING"))
                .andExpect(jsonPath("$[0].triggerReasons").isArray())
                .andExpect(jsonPath("$[0].reasoning").isString())
                .andExpect(jsonPath("$[0].createdAt").isString());
        mvc.perform(post("/api/pricing-suggestions/{id}/accept", price.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"note\":\"Approved\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals(0, products.findById("PRD-003").orElseThrow().getCurrentPrice()
                .compareTo(new BigDecimal("27.49")));
        mvc.perform(post("/api/pricing-suggestions/{id}/accept", price.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        mvc.perform(post("/api/reorder-suggestions/{id}/accept", stock.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("ACCEPTED"));
        assertEquals(7, products.findById("PRD-003").orElseThrow().getStockLevel());
        assertFalse(guards.existsById(new RecommendationGuard.Key("PRD-003", "PRICING")));
        assertFalse(guards.existsById(new RecommendationGuard.Key("PRD-003", "REORDER")));
    }

    @Test
    void staleReorderIsCommittedAndGuardReleased() throws Exception {
        RecommendationJob job = createJob("PRD-007", 1);
        processor.process(job.getId());
        ReorderSuggestion stock = reorder.findByJobId(job.getId()).orElseThrow();
        orders.place("PRD-007", 1, null);
        mvc.perform(post("/api/reorder-suggestions/{id}/accept", stock.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        assertEquals(SuggestionStatus.STALE, stock.getStatus());
        assertFalse(guards.existsById(new RecommendationGuard.Key("PRD-007", "REORDER")));
        assertTrue(guards.existsById(new RecommendationGuard.Key("PRD-007", "PRICING")));
    }

    @Test
    void rejectsSuggestionAndValidatesReviewRequest() throws Exception {
        RecommendationJob job = createJob("PRD-005", 13);
        processor.process(job.getId());
        PricingSuggestion price = pricing.findByJobId(job.getId()).orElseThrow();
        mvc.perform(post("/api/pricing-suggestions/{id}/reject", price.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"note\":\"" + "x".repeat(501) + "\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/pricing-suggestions/{id}/reject", price.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("REJECTED"));
        assertEquals(0, products.findById("PRD-005").orElseThrow().getCurrentPrice()
                .compareTo(new BigDecimal("49.99")));
    }

    @Test
    void priceChangeMakesSuggestionStale() throws Exception {
        RecommendationJob job = createJob("PRD-003", 1);
        processor.process(job.getId());
        PricingSuggestion price = pricing.findByJobId(job.getId()).orElseThrow();
        products.findForUpdate("PRD-003").orElseThrow().changePrice(new BigDecimal("30.00"));
        mvc.perform(post("/api/pricing-suggestions/{id}/accept", price.getId())
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isConflict());
        assertEquals(SuggestionStatus.STALE, price.getStatus());
        assertFalse(guards.existsById(new RecommendationGuard.Key("PRD-003", "PRICING")));
        assertEquals(0, products.findById("PRD-003").orElseThrow().getCurrentPrice()
                .compareTo(new BigDecimal("30.00")));
    }

    private RecommendationJob createJob(String productId, int quantity) {
        OrderEvent order = orders.place(productId, quantity, null);
        return jobs.findByOrderId(order.getId()).orElseThrow();
    }
}
