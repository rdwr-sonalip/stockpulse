package com.stockpulse;

import static org.assertj.core.api.Assertions.assertThat;

import com.stockpulse.config.RecommendationPolicyProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.ConfigurationPropertiesAutoConfiguration;
import org.springframework.boot.autoconfigure.validation.ValidationAutoConfiguration;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class RecommendationPolicyBindingTests {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(ConfigurationPropertiesAutoConfiguration.class,
                    ValidationAutoConfiguration.class))
            .withUserConfiguration(PolicyConfiguration.class);

    @Test
    void bindsOverridesAndRejectsInconsistentConfiguration() {
        context.withPropertyValues("stockpulse.recommendation.coverage-hours=12",
                        "stockpulse.recommendation.max-reorder-quantity=500")
                .run(result -> {
                    assertThat(result).hasNotFailed();
                    var policy = result.getBean(RecommendationPolicyProperties.class);
                    assertThat(policy.getCoverageHours()).isEqualTo(12);
                    assertThat(policy.getMaxReorderQuantity()).isEqualTo(500);
                });
        context.withPropertyValues("stockpulse.recommendation.max-price-change=0.05")
                .run(result -> assertThat(result).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RecommendationPolicyProperties.class)
    static class PolicyConfiguration {}
}
