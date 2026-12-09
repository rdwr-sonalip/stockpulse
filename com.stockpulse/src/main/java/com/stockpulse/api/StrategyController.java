package com.stockpulse.api;

import com.stockpulse.api.dto.StrategyRequest;
import com.stockpulse.domain.recommendation.PricingStrategyType;
import com.stockpulse.domain.recommendation.StrategySettings;
import com.stockpulse.service.StrategySettingsService;
import jakarta.validation.Valid;
import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/settings/strategy")
public class StrategyController {
    private final StrategySettingsService settings;

    public StrategyController(StrategySettingsService settings) {
        this.settings = settings;
    }

    @GetMapping
    public StrategyResponse get() {
        return StrategyResponse.from(settings.get());
    }

    @PutMapping
    public StrategyResponse update(@Valid @RequestBody StrategyRequest request) {
        return StrategyResponse.from(settings.update(request.pricingStrategy()));
    }

    public record StrategyResponse(PricingStrategyType pricingStrategy, Instant updatedAt, long version) {
        static StrategyResponse from(StrategySettings settings) {
            return new StrategyResponse(settings.getPricingStrategy(), settings.getUpdatedAt(), settings.getVersion());
        }
    }
}
