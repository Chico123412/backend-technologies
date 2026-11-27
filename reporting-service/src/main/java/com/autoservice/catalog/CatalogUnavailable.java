package com.autoservice.catalog;

public class CatalogUnavailable extends RuntimeException {
    private final boolean temporary;
    public CatalogUnavailable(Throwable cause) { this(cause, false); }
    public CatalogUnavailable(Throwable cause, boolean temporary) {
        super("Каталог тимчасово недоступний", cause);
        this.temporary = temporary;
    }
    public boolean isTemporary() { return temporary; }
}
