package com.autoservice.batch;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.nio.file.Path;

@ConfigurationProperties("catalog.import")
public record ImportSettings(Path directory, int chunkSize, int skipLimit, int queueCapacity) {
    public ImportSettings {
        if (directory == null || chunkSize < 1 || skipLimit < 0 || queueCapacity < 0)
            throw new IllegalArgumentException("Некоректні налаштування імпорту");
    }
}
