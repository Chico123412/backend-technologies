package com.autoservice.catalog;

import com.autoservice.ReportingApplication;
import com.autoservice.controller.CatalogLookupErrors;
import com.autoservice.controller.ServicePlanningController;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import io.github.resilience4j.retry.RetryRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(classes = ReportingApplication.class, properties = {
        "resilience4j.retry.instances.catalog.wait-duration=1ms",
        "resilience4j.circuitbreaker.instances.catalog.minimum-number-of-calls=6",
        "resilience4j.circuitbreaker.instances.catalog.sliding-window-size=6",
        "resilience4j.circuitbreaker.instances.catalog.wait-duration-in-open-state=30ms"})
@ActiveProfiles("test")
class CatalogResilienceTest {
    @MockitoBean CatalogLookupAdapter client;
    @Autowired PriceLookup prices;
    @Autowired DurationLookup durations;
    @Autowired ServiceDetailsLookup details;
    @Autowired CircuitBreakerRegistry breakers;
    @Autowired RetryRegistry retries;
    private final ServiceCard card = new ServiceCard(1L, "Огляд", "Огляд авто", new BigDecimal("250.00"), 30);

    @BeforeEach
    void resetCircuit() { breakers.circuitBreaker("catalog").reset(); }

    @Test
    void retriesTemporaryFailuresForAllThreePorts() {
        when(client.price(1)).thenThrow(temporary()).thenReturn(card.price());
        when(client.durationMinutes(1)).thenThrow(temporary()).thenReturn(30);
        when(client.details(1)).thenThrow(temporary()).thenReturn(card);
        assertThat(prices.price(1)).isEqualByComparingTo("250");
        assertThat(durations.durationMinutes(1)).isEqualTo(30);
        assertThat(details.details(1)).isEqualTo(card);
        verify(client, times(2)).price(1);
        verify(client, times(2)).durationMinutes(1);
        verify(client, times(2)).details(1);
    }

    @Test
    void retriesAreBoundedAndEmitOneEventForEachRepeat() {
        AtomicInteger events = new AtomicInteger();
        retries.retry("catalog").getEventPublisher().onRetry(event -> events.incrementAndGet());
        when(client.price(1)).thenThrow(temporary());
        assertThatThrownBy(() -> prices.price(1)).isInstanceOf(CatalogUnavailable.class);
        verify(client, times(3)).price(1);
        assertThat(events).hasValue(2);
    }

    @Test
    void permanentFailureIsNotRetried() {
        when(client.price(1)).thenThrow(new CatalogUnavailable(new IllegalStateException()));
        assertThatThrownBy(() -> prices.price(1)).isInstanceOf(CatalogUnavailable.class);
        verify(client).price(1);
    }

    @Test
    void notFoundIsNeitherRetriedNorRecordedAsFailure() {
        when(client.price(404)).thenThrow(new CatalogItemNotFound(404));
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> prices.price(404)).isInstanceOf(CatalogItemNotFound.class);
        }
        verify(client, times(10)).price(404);
        assertThat(breakers.circuitBreaker("catalog").getMetrics().getNumberOfFailedCalls()).isZero();
        assertThat(breakers.circuitBreaker("catalog").getState().name()).isEqualTo("CLOSED");
    }

    @Test
    void openCircuitRejectsAllPortsWithOwn503AndRecoversThroughProbes() throws Exception {
        var breaker = breakers.circuitBreaker("catalog");
        var transitions = new java.util.ArrayList<String>();
        breaker.getEventPublisher().onStateTransition(e -> transitions.add(e.getStateTransition().name()));
        when(client.price(1)).thenThrow(temporary());
        for (int i = 0; i < 2; i++) assertThatThrownBy(() -> prices.price(1)).isInstanceOf(CatalogUnavailable.class);
        assertThat(breaker.getState().name()).isEqualTo("OPEN");
        clearInvocations(client);
        var mvc = MockMvcBuilders.standaloneSetup(new ServicePlanningController(prices, durations, details))
                .setControllerAdvice(new CatalogLookupErrors()).build();
        // Keep it open during the three HTTP checks; recovery is tested after an explicit transition.
        breaker.transitionToForcedOpenState();
        for (String path : new String[]{"/api/estimates/1", "/api/planning/1", "/api/cards/1"}) {
            mvc.perform(get(path)).andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("призупинено")));
        }
        verifyNoInteractions(client);
        breaker.transitionToClosedState();
        breaker.transitionToOpenState();
        doReturn(card.price()).when(client).price(1);
        when(client.durationMinutes(1)).thenReturn(30);
        long until = System.nanoTime() + Duration.ofSeconds(2).toNanos();
        while (breaker.getState().name().equals("OPEN") && System.nanoTime() < until) {
            try { prices.price(1); } catch (CatalogCircuitOpen ignored) { Thread.sleep(5); }
        }
        assertThat(breaker.getState().name()).isEqualTo("HALF_OPEN");
        assertThat(durations.durationMinutes(1)).isEqualTo(30);
        assertThat(breaker.getState().name()).isEqualTo("CLOSED");
        assertThat(transitions.toString()).contains("CLOSED_TO_OPEN", "OPEN_TO_HALF_OPEN", "HALF_OPEN_TO_CLOSED");
    }

    private CatalogUnavailable temporary() { return new CatalogUnavailable(new java.io.IOException("offline"), true); }
}
