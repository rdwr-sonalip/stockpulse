package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import com.stockpulse.api.ApiException;
import com.stockpulse.domain.order.OrderEvent;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.SuggestionStatus;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.service.OrderService;
import com.stockpulse.service.SuggestionReviewService;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:scheduledtest;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=true",
        "stockpulse.worker.delay-ms=100",
        "stockpulse.worker.initial-delay-ms=100"
})
class ScheduledRecommendationTests {
    @Autowired OrderService orders;
    @Autowired RecommendationJobRepository jobs;
    @Autowired PricingSuggestionRepository pricing;
    @Autowired ReorderSuggestionRepository reorder;
    @Autowired SuggestionReviewService review;

    @Test
    void workerProcessesCommittedJobAndOnlyOneConcurrentReviewSucceeds() throws Exception {
        OrderEvent order = orders.place("PRD-003", 1, null);
        RecommendationJob job = jobs.findByOrderId(order.getId()).orElseThrow();
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        PricingSuggestion price = null;
        while (System.nanoTime() < deadline) {
            price = pricing.findByJobId(job.getId()).orElse(null);
            if (price != null) break;
            Thread.sleep(100);
        }
        assertNotNull(price, "Scheduled worker should create pricing suggestion");
        assertEquals("COMPLETED", jobs.findById(job.getId()).orElseThrow().getStatus());
        assertNotNull(reorder.findByJobId(job.getId()).orElse(null));

        String priceId = price.getId();
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            java.util.concurrent.Callable<String> action = () -> {
                start.await();
                try {
                    return review.reviewPricing(priceId, true, null).name();
                } catch (ApiException exception) {
                    return exception.getStatus().toString();
                }
            };
            Future<String> first = executor.submit(action);
            Future<String> second = executor.submit(action);
            start.countDown();
            java.util.Set<String> outcomes = java.util.Set.of(first.get(15, TimeUnit.SECONDS),
                    second.get(15, TimeUnit.SECONDS));
            assertEquals(java.util.Set.of("ACCEPTED", "409 CONFLICT"), outcomes);
            assertEquals(SuggestionStatus.ACCEPTED, pricing.findById(priceId).orElseThrow().getStatus());
        } finally {
            executor.shutdownNow();
        }
    }
}
