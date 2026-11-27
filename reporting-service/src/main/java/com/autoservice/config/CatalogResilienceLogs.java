package com.autoservice.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class CatalogResilienceLogs {
    private static final Logger log = LoggerFactory.getLogger(CatalogResilienceLogs.class);

    public CatalogResilienceLogs(RetryRegistry retries, CircuitBreakerRegistry breakers) {
        retries.retry("catalog").getEventPublisher().onRetry(event ->
                log.warn("Каталог: повторна спроба {}, причина: {}", event.getNumberOfRetryAttempts(),
                        event.getLastThrowable().getMessage()));
        breakers.circuitBreaker("catalog").getEventPublisher().onStateTransition(event ->
                log.info("Каталог: Circuit Breaker {}", event.getStateTransition()));
    }
}
