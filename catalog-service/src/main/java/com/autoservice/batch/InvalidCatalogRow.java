package com.autoservice.batch;

public class InvalidCatalogRow extends RuntimeException {
    private final int line;
    public InvalidCatalogRow(int line, String reason) { super(reason); this.line = line; }
    public int getLine() { return line; }
}
