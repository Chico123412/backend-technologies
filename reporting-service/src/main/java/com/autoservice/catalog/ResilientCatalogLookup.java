package com.autoservice.catalog;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import java.math.BigDecimal;

public class ResilientCatalogLookup implements PriceLookup, DurationLookup, ServiceDetailsLookup {
    private final CatalogLookupAdapter client;

    public ResilientCatalogLookup(CatalogLookupAdapter client) { this.client = client; }

    @Override
    @Retry(name = "catalog")
    @CircuitBreaker(name = "catalog", fallbackMethod = "priceRejected")
    public BigDecimal price(long id) { return client.price(id); }

    @Override
    @Retry(name = "catalog")
    @CircuitBreaker(name = "catalog", fallbackMethod = "durationRejected")
    public int durationMinutes(long id) { return client.durationMinutes(id); }

    @Override
    @Retry(name = "catalog")
    @CircuitBreaker(name = "catalog", fallbackMethod = "detailsRejected")
    public ServiceCard details(long id) { return client.details(id); }

    private BigDecimal priceRejected(long id, CallNotPermittedException error) {
        throw new CatalogCircuitOpen(error);
    }
    private int durationRejected(long id, CallNotPermittedException error) {
        throw new CatalogCircuitOpen(error);
    }
    private ServiceCard detailsRejected(long id, CallNotPermittedException error) {
        throw new CatalogCircuitOpen(error);
    }
}
