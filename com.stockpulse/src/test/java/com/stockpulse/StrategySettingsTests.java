package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:strategytest;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false"
})
@AutoConfigureMockMvc
@Transactional
class StrategySettingsTests extends AuthenticatedMvcTest {
    @Autowired ObjectMapper mapper;
    @Autowired OrderService orders;
    @Autowired RecommendationJobRepository jobs;

    @Test
    void settingsAreValidatedAndUnavailableAiCannotBeSelected() throws Exception {
        mvc.perform(get("/api/settings/strategy"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pricingStrategy").value("RULE_BASED"));
        mvc.perform(put("/api/settings/strategy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pricingStrategy\":\"RULE_BASED\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.pricingStrategy").value("RULE_BASED"));
        for (String body : new String[] {"{}", "{\"pricingStrategy\":null}"}) {
            mvc.perform(put("/api/settings/strategy").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("pricingStrategy"));
        }
        mvc.perform(put("/api/settings/strategy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pricingStrategy\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(put("/api/settings/strategy").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pricingStrategy\":\"AI\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("AI strategy is not available until the advisor is configured"));
        mvc.perform(get("/api/settings/strategy"))
                .andExpect(jsonPath("$.pricingStrategy").value("RULE_BASED"));
    }

    @Test
    void autoAndManualJobsCaptureSelectedStrategy() throws Exception {
        OrderEvent order = orders.place("PRD-003", 1, null);
        assertEquals("RULE_BASED", jobs.findByOrderId(order.getId()).orElseThrow().getStrategy());
        String response = mvc.perform(post("/api/products/PRD-002/recommendations"))
                .andExpect(status().isAccepted()).andReturn().getResponse().getContentAsString();
        String jobId = mapper.readTree(response).get("jobId").asText();
        assertEquals("RULE_BASED", jobs.findById(jobId).orElseThrow().getStrategy());
    }
}
