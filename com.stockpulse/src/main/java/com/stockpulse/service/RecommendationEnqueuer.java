package com.stockpulse.service;

import com.stockpulse.api.ApiException;
import com.stockpulse.domain.product.Product;
import com.stockpulse.domain.recommendation.RecommendationGuard;
import com.stockpulse.domain.recommendation.RecommendationJob;
import com.stockpulse.domain.recommendation.TriggerReason;
import com.stockpulse.repository.RecommendationGuardRepository;
import com.stockpulse.repository.RecommendationJobRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class RecommendationEnqueuer {
    private static final List<String> TYPES = List.of("PRICING", "REORDER");
    private final RecommendationJobRepository jobs;
    private final RecommendationGuardRepository guards;
    private final StrategySettingsService strategySettings;
    private final SignalDetector detector;

    public RecommendationEnqueuer(RecommendationJobRepository jobs, RecommendationGuardRepository guards,
                                  StrategySettingsService strategySettings, SignalDetector detector) {
        this.jobs = jobs;
        this.guards = guards;
        this.strategySettings = strategySettings;
        this.detector = detector;
    }

    // Both entry points require the caller's transaction and product row lock.
    @Transactional(propagation = Propagation.MANDATORY)
    public void enqueueAutomatic(Product product, String orderId, SignalDetector.Result signal, Instant now) {
        if (signal.reasons().isEmpty()) return;
        List<String> available = new ArrayList<>();
        for (String type : TYPES) {
            if (!guards.existsById(new RecommendationGuard.Key(product.getId(), type))) available.add(type);
        }
        if (!available.isEmpty()) {
            create(product, orderId, "AUTO", reasons(signal), signal, now, available);
        }
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public RecommendationJob enqueueManual(Product product, Instant now) {
        List<String> active = new ArrayList<>();
        for (String type : TYPES) {
            guards.findById(new RecommendationGuard.Key(product.getId(), type))
                    .ifPresent(guard -> active.add(type + ": " + guard.getJobId()));
        }
        if (!active.isEmpty()) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Active recommendation work exists for " + String.join(", ", active));
        }
        SignalDetector.Result signal = detector.detect(product, now);
        String signalReasons = reasons(signal);
        String triggerReasons = signalReasons.isEmpty() ? TriggerReason.MANUAL.name()
                : signalReasons + "," + TriggerReason.MANUAL.name();
        return create(product, null, "MANUAL", triggerReasons, signal, now, TYPES);
    }

    private RecommendationJob create(Product product, String orderId, String source, String reasons,
                                     SignalDetector.Result signal, Instant now, List<String> types) {
        RecommendationJob job = jobs.saveAndFlush(new RecommendationJob(product, orderId, source, reasons,
                signal.recentVelocity(), signal.baselineVelocity(), strategySettings.get().getPricingStrategy(), now));
        for (String type : types) {
            guards.save(new RecommendationGuard(product.getId(), type, job.getId()));
        }
        return job;
    }

    private String reasons(SignalDetector.Result signal) {
        return signal.reasons().stream().sorted().map(Enum::name).collect(Collectors.joining(","));
    }
}
