package com.autoservice.catalog;

public class CatalogCircuitOpen extends RuntimeException {
    public CatalogCircuitOpen(Throwable cause) {
        super("Виклики каталогу тимчасово призупинено після повторних збоїв", cause);
    }
}
