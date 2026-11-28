package com.autoservice.report;

import org.springframework.boot.context.properties.ConfigurationProperties;
import java.time.ZoneId;

@ConfigurationProperties("catalog.reports")
public record ReportSettings(int maxRows, int csvPageSize, String zone, String font, String boldFont) {
    public ReportSettings {
        if (maxRows < 1 || csvPageSize < 1) throw new IllegalArgumentException("Некоректний ліміт звіту");
        ZoneId.of(zone);
    }
}
