package com.autoservice.batch;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.SkipListener;
import org.springframework.batch.item.file.FlatFileParseException;
import org.springframework.stereotype.Component;

@Component
public class ImportSkipLog implements SkipListener<CatalogRow, ImportItem> {
    private static final Logger log = LoggerFactory.getLogger(ImportSkipLog.class);
    @Override
    public void onSkipInRead(Throwable error) {
        if (error instanceof FlatFileParseException parse)
            log.warn("CSV: пропущено рядок {}: {}", parse.getLineNumber(), parse.getCause().getMessage());
        else log.warn("CSV: помилка читання: {}", error.getMessage());
    }
    @Override
    public void onSkipInProcess(CatalogRow row, Throwable error) {
        log.warn("CSV: пропущено рядок {}: {}", row.line(), error.getMessage());
    }
    @Override
    public void onSkipInWrite(ImportItem row, Throwable error) {
        log.warn("CSV: пропущено рядок {}: {}", row.line(), error.getMessage());
    }
}
