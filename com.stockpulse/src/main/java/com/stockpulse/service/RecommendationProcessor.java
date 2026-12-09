package com.stockpulse.service;

import com.stockpulse.domain.recommendation.JobStatus;
import com.stockpulse.domain.recommendation.PricingSuggestion;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.ReorderSuggestion;
import com.stockpulse.repository.PricingSuggestionRepository;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import com.stockpulse.repository.ReorderSuggestionRepository;
import com.stockpulse.strategy.PricingStrategy;
import com.stockpulse.strategy.ReorderStrategy;
import java.time.Instant;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class RecommendationProcessor {
    private final RecommendationJobRepository jobs;
    private final RecommendationGuardRepository guards;
    private final PricingSuggestionRepository pricing;
    private final ReorderSuggestionRepository reorder;
    private final PricingStrategy pricingStrategy;
    private final ReorderStrategy reorderStrategy;
    private final AiJobProcessor aiProcessor;
    private final TransactionTemplate ruleTransactions;

    public RecommendationProcessor(RecommendationJobRepository jobs, RecommendationGuardRepository guards,
                                   PricingSuggestionRepository pricing, ReorderSuggestionRepository reorder,
                                   PricingStrategy pricingStrategy, ReorderStrategy reorderStrategy,
                                   AiJobProcessor aiProcessor, PlatformTransactionManager manager) {
        this.jobs = jobs;
        this.guards = guards;
        this.pricing = pricing;
        this.reorder = reorder;
        this.pricingStrategy = pricingStrategy;
        this.reorderStrategy = reorderStrategy;
        this.aiProcessor = aiProcessor;
        this.ruleTransactions = new TransactionTemplate(manager);
    }

    public void process(String jobId) {
        RecommendationJob current = jobs.findById(jobId).orElseThrow();
        if ("AI".equals(current.getStrategy())) {
            aiProcessor.process(jobId);
        } else {
            processRuleBased(jobId);
        }
    }

    private void processRuleBased(String jobId) {
        ruleTransactions.executeWithoutResult(status -> runRuleBased(jobId));
    }

    private void runRuleBased(String jobId) {
        RecommendationJob job = jobs.findForUpdate(jobId).orElseThrow();
        if (!JobStatus.PENDING.name().equals(job.getStatus())) return;
        if (!"RULE_BASED".equals(job.getStrategy())) {
            throw new IllegalStateException("Unsupported strategy: " + job.getStrategy());
        }
        List<RecommendationGuard> active = guards.findByJobId(jobId);
        if (active.isEmpty()) throw new IllegalStateException("Pending job has no recommendation guards");
        Instant now = Instant.now();
        for (RecommendationGuard guard : active) {
            switch (guard.getSuggestionType()) {
                case "PRICING" -> {
                    PricingStrategy.Result result = pricingStrategy.recommend(job);
                    pricing.save(new PricingSuggestion(job, result.price(), result.reasoning(), now));
                }
                case "REORDER" -> {
                    ReorderStrategy.Result result = reorderStrategy.recommend(job);
                    reorder.save(new ReorderSuggestion(job, result.quantity(), result.reasoning(), now));
                }
                default -> throw new IllegalStateException("Unsupported suggestion type");
            }
        }
        job.complete();
    }

    @Transactional
    public void fail(String jobId) {
        RecommendationJob job = jobs.findForUpdate(jobId).orElseThrow();
        if (JobStatus.PENDING.name().equals(job.getStatus()) && !"AI".equals(job.getStrategy())) {
            job.fail("Rule-based recommendation processing failed; see server logs.");
            guards.deleteAll(guards.findByJobId(jobId));
        }
    }
}
