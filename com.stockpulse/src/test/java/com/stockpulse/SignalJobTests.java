package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.service.OrderService;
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
class SignalJobTests extends AuthenticatedMvcTest {
    @Autowired OrderService orders;
    @Autowired RecommendationJobRepository jobs;
    @Autowired RecommendationGuardRepository guards;

    @Test
    void lowStockCreatesOneJobAndReplayKeepsOriginalJob() throws Exception {
        OrderEvent first = orders.place("PRD-003", 1, "low-stock-test");
        RecommendationJob job = jobs.findByOrderId(first.getId()).orElseThrow();
        assertEquals("LOW_STOCK", first.getTriggerReasons());
        assertEquals(7, job.getStockAtTrigger());
        assertEquals("PENDING", job.getStatus());
        assertTrue(guards.existsById(new RecommendationGuard.Key("PRD-003", "PRICING")));
        assertTrue(guards.existsById(new RecommendationGuard.Key("PRD-003", "REORDER")));
        OrderEvent second = orders.place("PRD-003", 1, "low-stock-second");
        assertFalse(jobs.findByOrderId(second.getId()).isPresent());
        assertEquals(first.getId(), orders.place("PRD-003", 1, "low-stock-test").getId());
        mvc.perform(get("/api/recommendation-jobs/{id}", job.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.triggerReasons[0]").value("LOW_STOCK"))
                .andExpect(jsonPath("$.stockAtTrigger").value(7));
        mvc.perform(post("/api/products/PRD-003/orders")
                        .header("Idempotency-Key", "low-stock-third")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.activeWorkSuppressed").value(true))
                .andExpect(jsonPath("$.triggerReasons[0]").value("LOW_STOCK"));
    }

    @Test
    void spikeRequiresMinimumAndRelativeVelocity() {
        OrderEvent first = orders.place("PRD-001", 2, null);
        assertEquals("", first.getTriggerReasons());
        assertTrue(jobs.findByOrderId(first.getId()).isEmpty());
        OrderEvent second = orders.place("PRD-001", 4, null);
        assertEquals("DEMAND_SPIKE", second.getTriggerReasons());
        RecommendationJob job = jobs.findByOrderId(second.getId()).orElseThrow();
        assertEquals(0, job.getRecentVelocity().compareTo(new java.math.BigDecimal("6")));
        assertEquals(0, job.getBaselineVelocity().compareTo(new java.math.BigDecimal("3")));
    }

    @Test
    void combinedSignalsProduceOneJob() {
        OrderEvent order = orders.place("PRD-007", 16, null);
        assertEquals("LOW_STOCK,DEMAND_SPIKE", order.getTriggerReasons());
        assertTrue(jobs.findByOrderId(order.getId()).isPresent());
        assertTrue(guards.existsById(new RecommendationGuard.Key("PRD-007", "PRICING")));
        assertTrue(guards.existsById(new RecommendationGuard.Key("PRD-007", "REORDER")));
    }
}
