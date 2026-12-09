package com.stockpulse.service;

import com.stockpulse.api.ApiException;
import com.stockpulse.ai.LlmProperties;
import com.stockpulse.domain.recommendation.PricingStrategyType;
import com.stockpulse.domain.recommendation.StrategySettings;
import com.stockpulse.repository.StrategySettingsRepository;
import java.time.Instant;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class StrategySettingsService {
    private final StrategySettingsRepository settings;
    private final LlmProperties llm;

    public StrategySettingsService(StrategySettingsRepository settings, LlmProperties llm) {
        this.settings = settings;
        this.llm = llm;
    }

    @Transactional(readOnly = true)
    public StrategySettings get() {
        return settings.findById(1).orElseThrow(() -> new IllegalStateException("Strategy settings are missing"));
    }

    @Transactional
    public StrategySettings update(PricingStrategyType strategy) {
        if (strategy == PricingStrategyType.AI && !llm.isConfigured()) {
            throw new ApiException(HttpStatus.CONFLICT, "AI strategy is not available until the advisor is configured");
        }
        StrategySettings setting = settings.findForUpdate()
                .orElseThrow(() -> new IllegalStateException("Strategy settings are missing"));
        if (setting.getPricingStrategy() != strategy) {
            setting.changeStrategy(strategy, Instant.now());
        }
        return setting;
    }
}
