package com.stockpulse.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

@Configuration
public class SecurityConfig {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService users(PasswordEncoder encoder,
            @Value("${stockpulse.auth.viewer-password:}") String viewer,
            @Value("${stockpulse.auth.merchandiser-password:}") String merchandiser,
            @Value("${stockpulse.auth.admin-password:}") String admin) {
        if (!validPassword(viewer) || !validPassword(merchandiser) || !validPassword(admin)
                || viewer.equals(merchandiser) || viewer.equals(admin) || merchandiser.equals(admin)) {
            throw new IllegalStateException("Configure distinct local account passwords of 12 or more characters and at most 72 UTF-8 bytes");
        }

        return new InMemoryUserDetailsManager(
                User.withUsername("viewer").password(encoder.encode(viewer)).roles("VIEWER").build(),
                User.withUsername("merchandiser").password(encoder.encode(merchandiser)).roles("MERCHANDISER").build(),
                User.withUsername("admin").password(encoder.encode(admin)).roles("ADMIN").build());
    }

    private boolean validPassword(String value) {
        return value != null && !value.isBlank() && value.length() >= 12
                && value.getBytes(StandardCharsets.UTF_8).length <= 72;
    }

    @Bean
    SecurityFilterChain security(HttpSecurity http, ObjectMapper mapper) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                .requestMatchers(HttpMethod.GET, "/actuator/health", "/api/auth/csrf").permitAll()
                .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                .requestMatchers(HttpMethod.POST, "/api/auth/logout").authenticated()
                .requestMatchers(HttpMethod.PUT, "/api/settings/strategy").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/products/*/orders", "/api/products/*/recommendations",
                        "/api/pricing-suggestions/*/*", "/api/reorder-suggestions/*/*")
                    .hasAnyRole("MERCHANDISER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/products", "/api/products/*",
                        "/api/recommendations", "/api/recommendation-jobs", "/api/recommendation-jobs/*",
                        "/api/settings/strategy").hasAnyRole("VIEWER", "MERCHANDISER", "ADMIN")
                .anyRequest().denyAll())
            .formLogin(form -> form.loginProcessingUrl("/api/auth/login")
                .successHandler((request, response, auth) -> write(response, mapper, 200, "Signed in"))
                .failureHandler((request, response, exception) -> write(response, mapper, 401, "Invalid username or password")))
            .logout(logout -> logout.logoutUrl("/api/auth/logout")
                .logoutSuccessHandler((request, response, auth) -> write(response, mapper, 200, "Signed out")))
            .exceptionHandling(errors -> errors
                .authenticationEntryPoint((request, response, exception) -> write(response, mapper, 401, "Authentication required"))
                .accessDeniedHandler((request, response, exception) -> write(response, mapper, 403, "Access denied or CSRF token invalid")));
        return http.build();
    }

    private static void write(HttpServletResponse response, ObjectMapper mapper, int status, String detail)
            throws IOException {
        response.setStatus(status);
        response.setContentType(status >= 400 ? MediaType.APPLICATION_PROBLEM_JSON_VALUE : MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(response.getOutputStream(), Map.of("status", status, "detail", detail));
    }
}
