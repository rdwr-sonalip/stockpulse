package com.stockpulse.api;

import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.JobStatus;
import com.stockpulse.repository.RecommendationJobRepository;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/recommendation-jobs")
public class RecommendationJobController {
    private final RecommendationJobRepository jobs;

    public RecommendationJobController(RecommendationJobRepository jobs) {
        this.jobs = jobs;
    }

    @GetMapping("/{id}")
    public JobResponse get(@PathVariable("id") @NotBlank @Size(max = 36) String id) {
        RecommendationJob job = jobs.findById(id)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Recommendation job not found"));
        return toResponse(job);
    }

    @GetMapping
    public List<JobResponse> list(@RequestParam("status") JobStatus status) {
        return jobs.findByStatusOrderByCreatedAtDesc(status.name()).stream()
                .map(RecommendationJobController::toResponse).toList();
    }

    private static JobResponse toResponse(RecommendationJob job) {
        return new JobResponse(job.getId(), job.getProductId(), job.getOrderId(), job.getSource(),
                List.of(job.getTriggerReasons().split(",")), job.getStrategy(), job.getStatus(),
                job.getStockAtTrigger(), job.getRecentVelocity(), job.getBaselineVelocity(), job.getCreatedAt(),
                job.getLastError(), job.getAttempts(), job.getNextAttemptAt());
    }

    public record JobResponse(String id, String productId, String orderId, String source,
                              List<String> triggerReasons, String strategy, String status,
                              int stockAtTrigger, BigDecimal recentVelocity, BigDecimal baselineVelocity,
                              Instant createdAt, String lastError, int attempts, Instant nextAttemptAt) {}
}
