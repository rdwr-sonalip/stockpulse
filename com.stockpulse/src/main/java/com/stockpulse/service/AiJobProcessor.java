package com.stockpulse.service;

import com.stockpulse.ai.AdvisorException;
import com.stockpulse.ai.AiCommerceAdvisor;
import com.stockpulse.domain.recommendation.JobStatus;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.ReorderSuggestion;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AiJobProcessor {
    private static final Logger log = LoggerFactory.getLogger(AiJobProcessor.class);
    private static final int MAX_ATTEMPTS = 3;
    private final RecommendationJobRepository jobs;
    private final RecommendationGuardRepository guards;
    private final PricingSuggestionRepository pricing;
    private final ReorderSuggestionRepository reorder;
    private final AiCommerceAdvisor advisor;
    private final TransactionTemplate transactions;

    public AiJobProcessor(RecommendationJobRepository jobs, RecommendationGuardRepository guards,
                          PricingSuggestionRepository pricing, ReorderSuggestionRepository reorder,
                          AiCommerceAdvisor advisor, PlatformTransactionManager manager) {
        this.jobs = jobs;
        this.guards = guards;
        this.pricing = pricing;
        this.reorder = reorder;
        this.advisor = advisor;
        transactions = new TransactionTemplate(manager);
        transactions.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public void process(String id) {
        Claim claim = transactions.execute(status -> claim(id));
        if (claim == null) return;
        try {
            AiCommerceAdvisor.Advice advice = advisor.recommend(claim.job());
            transactions.executeWithoutResult(status -> complete(claim, advice));
        } catch (AdvisorException exception) {
            log.warn("AI job {} failed validation or provider request: {}", id, exception.getMessage());
            transactions.executeWithoutResult(status -> handleFailure(claim, exception.getMessage(), exception.isRetryable()));
        } catch (RuntimeException exception) {
            log.error("AI job {} processing failed", id, exception);
            transactions.executeWithoutResult(status -> handleFailure(claim, "Unexpected AI processing error", true));
        }
    }

    private Claim claim(String id) {
        RecommendationJob job = jobs.findForUpdate(id).orElseThrow();
        Instant now = Instant.now();
        boolean available = JobStatus.PENDING.name().equals(job.getStatus())
                || (JobStatus.RETRY_WAIT.name().equals(job.getStatus())
                && job.getNextAttemptAt() != null && !job.getNextAttemptAt().isAfter(now))
                || (JobStatus.PROCESSING.name().equals(job.getStatus())
                && job.getLeaseUntil() != null && !job.getLeaseUntil().isAfter(now));
        if (!available) return null;
        if (job.getAttempts() >= MAX_ATTEMPTS) {
            job.fail("Retryable: AI job exhausted its attempts after an expired lease.");
            guards.deleteAll(guards.findByJobId(id));
            return null;
        }
        String token = UUID.randomUUID().toString();
        job.claim(token, now.plus(Duration.ofSeconds(60)));
        return new Claim(job, token);
    }

    private void complete(Claim claim, AiCommerceAdvisor.Advice advice) {
        RecommendationJob job = jobs.findForUpdate(claim.job().getId()).orElseThrow();
        if (!owns(job, claim.token())) return;
        var active = guards.findByJobId(job.getId());
        if (active.isEmpty()) throw new IllegalStateException("AI job has no recommendation guards");
        Instant now = Instant.now();
        for (RecommendationGuard guard : active) {
            switch (guard.getSuggestionType()) {
                case "PRICING" -> pricing.save(new PricingSuggestion(job, advice.price(), advice.pricingReasoning(),
                        advice.pricingConfidence(), now));
                case "REORDER" -> reorder.save(new ReorderSuggestion(job, advice.quantity(), advice.reorderReasoning(),
                        advice.reorderConfidence(), now));
                default -> throw new IllegalStateException("Unsupported suggestion type");
            }
        }
        job.complete();
    }

    private void handleFailure(Claim claim, String error, boolean retryable) {
        RecommendationJob job = jobs.findForUpdate(claim.job().getId()).orElseThrow();
        if (!owns(job, claim.token())) return;
        String classifiedError = (retryable ? "Retryable: " : "Permanent: ") + error;
        if (!retryable || job.getAttempts() >= MAX_ATTEMPTS) {
            job.fail(classifiedError);
            guards.deleteAll(guards.findByJobId(job.getId()));
        } else {
            Duration delay = job.getAttempts() == 1 ? Duration.ofSeconds(5) : Duration.ofSeconds(30);
            job.retry(classifiedError, Instant.now().plus(delay));
        }
    }

    private boolean owns(RecommendationJob job, String token) {
        return JobStatus.PROCESSING.name().equals(job.getStatus()) && token.equals(job.getClaimToken())
                && job.getLeaseUntil() != null && job.getLeaseUntil().isAfter(Instant.now());
    }

    private record Claim(RecommendationJob job, String token) {}
}
