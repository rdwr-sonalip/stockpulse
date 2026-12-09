package com.stockpulse;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.stockpulse.api.ApiException;
import com.stockpulse.service.RecommendationRequestService;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:manualconcurrency;DB_CLOSE_DELAY=-1",
        "stockpulse.worker.enabled=false"
})
class ManualRequestConcurrencyTests {
    @Autowired RecommendationRequestService recommendations;

    @Test
    void simultaneousManualRequestsCannotCreateDuplicateWork() throws Exception {
        var executor = Executors.newFixedThreadPool(2);
        var start = new CountDownLatch(1);
        try {
            java.util.concurrent.Callable<String> request = () -> {
                start.await();
                try {
                    recommendations.requestManual("PRD-001");
                    return "CREATED";
                } catch (ApiException exception) {
                    return exception.getStatus().toString();
                }
            };
            var first = executor.submit(request);
            var second = executor.submit(request);
            start.countDown();
            assertEquals(Set.of("CREATED", "409 CONFLICT"),
                    Set.of(first.get(15, TimeUnit.SECONDS), second.get(15, TimeUnit.SECONDS)));
        } finally {
            executor.shutdownNow();
        }
    }
}
