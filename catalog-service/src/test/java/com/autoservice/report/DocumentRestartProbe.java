package com.autoservice.report;

import com.autoservice.repository.ServiceRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import static org.mockito.Mockito.*;

public class DocumentRestartProbe {
    public static void main(String[] args) throws Exception {
        DocumentsTest.login("client");
        var renderer = mock(PdfReports.class);
        doThrow(new AssertionError("Збережений документ не повинен генеруватись заново")).when(renderer).render(any(PrintDocument.class));
        var repository = mock(ServiceRepository.class);
        var service = new DocumentService(repository, renderer, new DocumentModels(PdfReportsTest.settings()), PdfReportsTest.settings(),
                new JdbcTemplate(new DriverManagerDataSource(args[0], "sa", "")));
        byte[] expected = Files.readAllBytes(Path.of(args[2]));
        if (!Arrays.equals(expected, service.read(args[1]).bytes())) throw new AssertionError("Байти після перезапуску відрізняються");
        if (!Arrays.equals(expected, service.confirmation("key", List.of(1L)).bytes())) throw new AssertionError("Повтор змінив документ");
        verifyNoInteractions(renderer, repository);
    }
}
