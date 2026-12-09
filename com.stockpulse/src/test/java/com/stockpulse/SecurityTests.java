package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpSession;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:securitytest;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false"
})
@AutoConfigureMockMvc
class SecurityTests {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper mapper;

    @Test
    void anonymousRequestsCannotReadOrMutateProtectedResources() throws Exception {
        mvc.perform(get("/api/products")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/settings/strategy")).andExpect(status().isUnauthorized());
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(post("/api/products/PRD-003/orders").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/settings/strategy").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pricingStrategy\":\"RULE_BASED\"}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void viewerCannotMutateMerchandiserCannotChangeSettingsAndMissingCsrfIsRejected() throws Exception {
        mvc.perform(get("/api/products").with(user("viewer").roles("VIEWER")))
                .andExpect(status().isOk());
        mvc.perform(post("/api/products/PRD-003/orders").with(user("viewer").roles("VIEWER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/products/PRD-003/recommendations").with(user("viewer").roles("VIEWER")).with(csrf()))
                .andExpect(status().isForbidden());
        for (String type : new String[] {"pricing", "reorder"}) {
            for (String decision : new String[] {"accept", "reject"}) {
                mvc.perform(post("/api/" + type + "-suggestions/example/" + decision)
                                .with(user("viewer").roles("VIEWER")).with(csrf())
                                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                        .andExpect(status().isForbidden());
            }
        }
        mvc.perform(put("/api/settings/strategy").with(user("merchandiser").roles("MERCHANDISER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pricingStrategy\":\"RULE_BASED\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/products/PRD-003/orders").with(user("admin").roles("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/products/PRD-003/orders").with(user("admin").roles("ADMIN")).with(csrf().useInvalidToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/settings/strategy").with(user("admin").roles("ADMIN")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"pricingStrategy\":\"RULE_BASED\"}"))
                .andExpect(status().isOk());
        mvc.perform(get("/api/products/PRD-003").with(user("viewer").roles("VIEWER")))
                .andExpect(jsonPath("$.stockLevel").value(8));
    }

    @Test
    void merchandiserCanPlaceOrdersAndRequestAdvice() throws Exception {
        mvc.perform(post("/api/products/PRD-002/orders").with(user("merchandiser").roles("MERCHANDISER")).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isCreated());
        mvc.perform(post("/api/products/PRD-004/recommendations").with(user("merchandiser").roles("MERCHANDISER")).with(csrf()))
                .andExpect(status().isAccepted());
    }

    @Test
    void loginSessionCsrfAndLogoutWorkEndToEnd() throws Exception {
        MvcResult csrfResult = mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        JsonNode csrf = mapper.readTree(csrfResult.getResponse().getContentAsString());
        MockHttpSession before = (MockHttpSession) csrfResult.getRequest().getSession(false);
        String oldId = before.getId();
        mvc.perform(post("/api/auth/login").session(before)
                        .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                        .param("username", "admin").param("password", "incorrect"))
                .andExpect(status().isUnauthorized());
        MvcResult login = mvc.perform(post("/api/auth/login").session(before)
                        .header(csrf.get("headerName").asText(), csrf.get("token").asText())
                        .param("username", "admin").param("password", "admin-test-password"))
                .andExpect(status().isOk()).andReturn();
        HttpSession authenticated = login.getRequest().getSession(false);
        assertNotEquals(oldId, authenticated.getId());
        MockHttpSession session = (MockHttpSession) authenticated;
        mvc.perform(get("/api/auth/me").session(session))
                .andExpect(status().isOk()).andExpect(jsonPath("$.username").value("admin"))
                .andExpect(jsonPath("$.roles[0]").value("ROLE_ADMIN"));
        mvc.perform(post("/api/auth/logout").session(session)).andExpect(status().isForbidden());
        MvcResult newCsrf = mvc.perform(get("/api/auth/csrf").session(session)).andReturn();
        JsonNode token = mapper.readTree(newCsrf.getResponse().getContentAsString());
        mvc.perform(post("/api/auth/logout").session(session)
                        .header(token.get("headerName").asText(), token.get("token").asText()))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me").session(session)).andExpect(status().isUnauthorized());
    }
}
