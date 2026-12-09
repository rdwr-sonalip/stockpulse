package com.stockpulse;

import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.stockpulse.repository.InventorySnapshotRepository;
import com.stockpulse.repository.OrderEventRepository;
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
class ProductApiTests extends AuthenticatedMvcTest {
    @Autowired OrderEventRepository orders;
    @Autowired InventorySnapshotRepository snapshots;

    @Test
    void seedAndProductLookup() throws Exception {
        mvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(8)));
        mvc.perform(get("/api/products/PRD-003"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.stockLevel").value(8))
                .andExpect(jsonPath("$.reorderThreshold").value(15));
        mvc.perform(get("/api/products/unknown")).andExpect(status().isNotFound());
    }

    @Test
    void orderRecordsSnapshotAndIdempotentReplay() throws Exception {
        String path = "/api/products/PRD-003/orders";
        long initialOrders = orders.count();
        long initialSnapshots = snapshots.count();
        for (int i = 0; i < 2; i++) {
            mvc.perform(post(path).header("Idempotency-Key", "order-1")
                            .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                    .andExpect(i == 0 ? status().isCreated() : status().isOk())
                    .andExpect(jsonPath("$.stockBefore").value(8))
                    .andExpect(jsonPath("$.stockAfter").value(7));
        }
        mvc.perform(get("/api/products/PRD-003"))
                .andExpect(jsonPath("$.stockLevel").value(7));
        org.junit.jupiter.api.Assertions.assertEquals(initialOrders + 1, orders.count());
        org.junit.jupiter.api.Assertions.assertEquals(initialSnapshots + 1, snapshots.count());
        mvc.perform(post(path).header("Idempotency-Key", "order-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":2}"))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsInvalidOrdersAndUpdatesOutOfStockStatus() throws Exception {
        String path = "/api/products/PRD-003/orders";
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":0}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":9}"))
                .andExpect(status().isConflict());
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":8}"))
                .andExpect(status().isCreated());
        mvc.perform(get("/api/products/PRD-003"))
                .andExpect(jsonPath("$.stockLevel").value(0))
                .andExpect(jsonPath("$.status").value("OUT_OF_STOCK"));
        mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1}"))
                .andExpect(status().isConflict());
    }
}
