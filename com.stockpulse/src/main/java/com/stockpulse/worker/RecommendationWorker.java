package com.stockpulse.worker;

import com.stockpulse.domain.recommendation.JobStatus;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.service.RecommendationProcessor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import java.time.Instant;
import java.util.ArrayList;

@Component
@ConditionalOnProperty(name = "stockpulse.worker.enabled", havingValue = "true", matchIfMissing = true)
public class RecommendationWorker {
    private static final Logger log = LoggerFactory.getLogger(RecommendationWorker.class);
    private final RecommendationJobRepository jobs;
    private final RecommendationProcessor processor;

    public RecommendationWorker(RecommendationJobRepository jobs, RecommendationProcessor processor) {
        this.jobs = jobs;
        this.processor = processor;
    }

    @Scheduled(fixedDelayString = "${stockpulse.worker.delay-ms:2000}",
            initialDelayString = "${stockpulse.worker.initial-delay-ms:2000}")
    public void processPending() {
        var due = new ArrayList<>(jobs.findByStatusAndLeaseUntilLessThanEqualOrderByCreatedAtAsc(
                JobStatus.PROCESSING.name(), Instant.now(), PageRequest.of(0, 20)));
        due.addAll(jobs.findByStatusAndNextAttemptAtLessThanEqualOrderByCreatedAtAsc(
                JobStatus.RETRY_WAIT.name(), Instant.now(), PageRequest.of(0, 20)));
        due.addAll(jobs.findByStatusOrderByCreatedAtAsc(JobStatus.PENDING.name(), PageRequest.of(0, 20)));
        due.forEach(job -> {
                    try {
                        processor.process(job.getId());
                    } catch (RuntimeException exception) {
                        log.error("Recommendation job {} failed", job.getId(), exception);
                        try {
                            processor.fail(job.getId());
                        } catch (RuntimeException failure) {
                            log.error("Could not mark recommendation job {} failed; it remains eligible for retry",
                                    job.getId(), failure);
                        }
                    }
                });
    }
}
