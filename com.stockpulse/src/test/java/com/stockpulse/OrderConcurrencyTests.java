package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.repository.ProductRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.service.OrderService;
import com.stockpulse.service.RecommendationEnqueuer;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = "stockpulse.worker.enabled=false")
class OrderConcurrencyTests {
    @Autowired OrderService orders;
    @Autowired ProductRepository products;
    @Autowired RecommendationJobRepository jobs;
    @Autowired TransactionTemplate transactions;
    @Autowired RecommendationEnqueuer enqueuer;

    @Test
    void simultaneousReplaysDeductStockOnce() throws Exception {
        int initialStock = products.findById("PRD-002").orElseThrow().getStockLevel();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<OrderEvent> first = executor.submit(() -> {
                start.await();
                return orders.place("PRD-002", 1, "concurrent-order");
            });
            Future<OrderEvent> second = executor.submit(() -> {
                start.await();
                return orders.place("PRD-002", 1, "concurrent-order");
            });
            start.countDown();
            assertEquals(first.get(15, TimeUnit.SECONDS).getId(), second.get(15, TimeUnit.SECONDS).getId());
            assertEquals(initialStock - 1, products.findById("PRD-002").orElseThrow().getStockLevel());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void simultaneousLowStockOrdersCreateOneJob() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<OrderEvent> first = executor.submit(() -> {
                start.await();
                return orders.place("PRD-008", 1, "low-concurrent-1");
            });
            Future<OrderEvent> second = executor.submit(() -> {
                start.await();
                return orders.place("PRD-008", 1, "low-concurrent-2");
            });
            start.countDown();
            OrderEvent a = first.get(15, TimeUnit.SECONDS);
            OrderEvent b = second.get(15, TimeUnit.SECONDS);
            long created = java.util.stream.Stream.of(a, b)
                    .filter(order -> jobs.findByOrderId(order.getId()).isPresent()).count();
            assertEquals(1, created);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rollbackDoesNotPersistOrderOrJob() {
        int stock = products.findById("PRD-005").orElseThrow().getStockLevel();
        OrderEvent event = transactions.execute(status -> {
            OrderEvent order = orders.place("PRD-005", 13, "rolled-back-order");
            status.setRollbackOnly();
            return order;
        });
        assertEquals(stock, products.findById("PRD-005").orElseThrow().getStockLevel());
        assertEquals(false, jobs.findByOrderId(event.getId()).isPresent());
    }

    @Test
    void enqueueRequiresAnExistingTransaction() {
        var product = products.findById("PRD-003").orElseThrow();
        assertThrows(org.springframework.transaction.IllegalTransactionStateException.class,
                () -> enqueuer.enqueueManual(product, Instant.now()));
    }
}
