package com.autoservice.config;

import com.autoservice.batch.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.item.ExecutionContext;
import java.nio.file.Path;
import java.nio.file.Files;
import static org.assertj.core.api.Assertions.*;

class CatalogImportConfigTest {
    @TempDir Path directory;
    CatalogImportConfig config = new CatalogImportConfig();
    @Test
    void readerHandlesQuotedCsvAndPreservesPhysicalLineNumbers() throws Exception {
        Path file = directory.resolve("services.csv");
        Files.writeString(file, "code,name,description,price,durationMinutes\noil,Олива,\"Заміна, перевірка\",100,30\n");
        var reader = config.catalogReader(file.toString());
        try {
            reader.open(new ExecutionContext());
            var row = reader.read();
            assertThat(row.line()).isEqualTo(2);
            assertThat(row.description()).isEqualTo("Заміна, перевірка");
            assertThat(reader.read()).isNull();
        } finally { reader.close(); }
    }
    @Test
    void wrongHeaderFailsInsteadOfImportingWrongColumns() throws Exception {
        Path file = directory.resolve("bad.csv");
        Files.writeString(file, "wrong,header\nvalue\n");
        var reader = config.catalogReader(file.toString());
        try { assertThatThrownBy(() -> reader.open(new ExecutionContext())).hasStackTraceContaining("Некоректний заголовок"); }
        finally { reader.close(); }
    }
    @Test
    void importWorkerHasBoundedQueueAndIdentityIsCleared() {
        var executor = config.importExecutor(new ImportSettings(directory, 2, 2, 3));
        executor.initialize();
        try {
            assertThat(executor.getThreadPoolExecutor().getQueue().remainingCapacity()).isEqualTo(3);
            var identity = new ImportIdentity();
            identity.beforeJob(null);
            assertThat(com.autoservice.audit.CurrentAuditor.name()).isEqualTo("batch:serviceImport");
            identity.afterJob(null);
            assertThat(com.autoservice.audit.CurrentAuditor.name()).isEqualTo("system");
        } finally { executor.shutdown(); org.springframework.security.core.context.SecurityContextHolder.clearContext(); }
    }
}
