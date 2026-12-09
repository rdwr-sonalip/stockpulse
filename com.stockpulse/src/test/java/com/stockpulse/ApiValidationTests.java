package com.stockpulse;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
class ApiValidationTests extends AuthenticatedMvcTest {

    @Test
    void validatesRequiredPositiveQuantityWithoutChangingStock() throws Exception {
        for (String body : new String[] {"{}", "{\"quantity\":null}", "{\"quantity\":0}", "{\"quantity\":-1}"}) {
            mvc.perform(post("/api/products/PRD-003/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.status").value(400))
                    .andExpect(jsonPath("$.detail").value("Request validation failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("quantity"))
                    .andExpect(jsonPath("$.errors[0].message").isNotEmpty());
        }
        mvc.perform(get("/api/products/PRD-003")).andExpect(jsonPath("$.stockLevel").value(8));
    }

    @Test
    void rejectsMalformedMissingAndNonIntegerBodies() throws Exception {
        for (String body : new String[] {"", "{", "{\"quantity\":1.5}", "{\"quantity\":\"1\"}", "{\"quantity\":true}"}) {
            mvc.perform(post("/api/products/PRD-003/orders").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.detail").value("Request body is missing or malformed"));
        }
        mvc.perform(get("/api/products/PRD-003")).andExpect(jsonPath("$.stockLevel").value(8));
    }

    @Test
    void validatesPathAndIdempotencyHeader() throws Exception {
        for (String key : new String[] {" ", "x".repeat(129)}) {
            mvc.perform(post("/api/products/PRD-003/orders").header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        }
        mvc.perform(get("/api/products/{id}", "x".repeat(33)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("id"));
        mvc.perform(get("/api/recommendation-jobs/{id}", "x".repeat(37)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("id"));
        mvc.perform(get("/api/products/PRD-003")).andExpect(jsonPath("$.stockLevel").value(8));
    }

    @Test
    void reportsQueryParameterAndBusinessErrors() throws Exception {
        mvc.perform(get("/api/recommendation-jobs").param("status", "INVALID"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("status"));
        mvc.perform(get("/api/recommendation-jobs"))
                .andExpect(status().isBadRequest())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
        mvc.perform(get("/api/recommendation-jobs").param("status", "PENDING"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/products/unknown"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.detail").value("Product not found"));
        mvc.perform(post("/api/products/PRD-003/orders").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"quantity\":100}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.detail").value("Insufficient stock"));
        mvc.perform(post("/api/products"))
                .andExpect(status().isForbidden())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON));
    }
}
