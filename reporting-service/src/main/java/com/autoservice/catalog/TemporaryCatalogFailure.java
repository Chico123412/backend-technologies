package com.autoservice.catalog;

import java.util.function.Predicate;

public class TemporaryCatalogFailure implements Predicate<Throwable> {
    @Override
    public boolean test(Throwable error) {
        return error instanceof CatalogUnavailable unavailable && unavailable.isTemporary();
    }
}
