package com.autoservice.report;

import com.autoservice.repository.ServiceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.data.domain.PageImpl;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.transaction.interceptor.MatchAlwaysTransactionAttributeSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class DocumentsTest {
    @TempDir Path directory;
    ServiceRepository repository;
    PdfReports renderer;
    DocumentService documents;
    JdbcTemplate jdbc;
    String url;
    static void login(String name) {
        SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(name, null,
                List.of(new SimpleGrantedAuthority(name.equals("admin") ? "ROLE_ADMIN" : "ROLE_USER"))));
    }
    @BeforeEach void setup() {
        url = "jdbc:h2:file:" + directory.resolve("documents") + ";MODE=PostgreSQL";
        var source = new DriverManagerDataSource(url, "sa", ""); jdbc = new JdbcTemplate(source);
        jdbc.execute("CREATE TABLE saved_documents(id VARCHAR(36) PRIMARY KEY, owner_id VARCHAR(255), request_key VARCHAR(200), request_data TEXT, pdf BYTEA, UNIQUE(owner_id,request_key))");
        repository = mock(ServiceRepository.class); renderer = spy(new PdfReports(PdfReportsTest.settings()));
        when(repository.findById(1L)).thenReturn(Optional.of(PdfReportsTest.item("Заміна масла")));
        var target = new DocumentService(repository, renderer, new DocumentModels(PdfReportsTest.settings()), PdfReportsTest.settings(), jdbc);
        var proxy = new ProxyFactory(target);
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(source), new MatchAlwaysTransactionAttributeSource()));
        documents = (DocumentService) proxy.getProxy(); login("client");
    }
    @AfterEach void clear() { SecurityContextHolder.clearContext(); }
    @Test void savesOnceAndNewJavaProcessReturnsSameDocumentWithoutRenderer() throws Exception {
        var first = documents.confirmation("key", List.of(1L));
        assertThat(documents.confirmation("key", List.of(1L)).bytes()).isEqualTo(first.bytes());
        verify(renderer).render(any(PrintDocument.class));
        assertThat(documents.read(first.id()).bytes()).isEqualTo(first.bytes());
        Path expected = directory.resolve("expected.pdf"); Files.write(expected, first.bytes());
        var process = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-cp",
                System.getProperty("java.class.path"), DocumentRestartProbe.class.getName(), url, first.id(), expected.toString())
                .redirectErrorStream(true).redirectOutput(directory.resolve("restart.log").toFile()).start();
        assertThat(process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
        assertThat(process.exitValue()).withFailMessage(Files.readString(directory.resolve("restart.log"))).isZero();
    }
    @Test void ownerAndAdminMayReadButOtherUserCannot() {
        var saved = documents.confirmation("key", List.of(1L));
        login("other"); assertThatThrownBy(() -> documents.read(saved.id())).isInstanceOf(AccessDeniedException.class);
        var second = documents.confirmation("key", List.of(1L)); assertThat(second.id()).isNotEqualTo(saved.id());
        login("admin"); assertThat(documents.read(saved.id()).bytes()).isEqualTo(saved.bytes());
        assertThatThrownBy(() -> documents.read("missing")).isInstanceOf(ResponseStatusException.class);
    }
    @Test void invalidKeysChangedRequestMissingServiceAndFailedRendererDoNotSaveHalfDocument() {
        assertThatThrownBy(() -> documents.confirmation(" ", List.of(1L))).isInstanceOf(ResponseStatusException.class);
        documents.confirmation("key", List.of(1L));
        assertThatThrownBy(() -> documents.confirmation("key", List.of(2L))).isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> documents.quote(List.of(99L))).isInstanceOf(ResponseStatusException.class);
        doThrow(new ReportFailure(new IllegalStateException("broken"))).when(renderer).render(any(PrintDocument.class));
        assertThatThrownBy(() -> documents.confirmation("broken", List.of(1L))).isInstanceOf(ReportFailure.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM saved_documents WHERE request_key='broken'", Integer.class)).isZero();
        SecurityContextHolder.clearContext();
        assertThatThrownBy(() -> documents.quote(List.of(1L))).isInstanceOf(AccessDeniedException.class);
    }
    @Test void catalogLimitIsCheckedBeforeRenderingAndCsvEscapesFormulaAndQuotes() {
        when(repository.findAll(any(org.springframework.data.domain.Pageable.class))).thenReturn(new PageImpl<>(java.util.Collections.nCopies(501, PdfReportsTest.item("Огляд"))));
        assertThatThrownBy(() -> documents.catalog()).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(renderer);
        when(repository.findAll(any(org.springframework.data.domain.Pageable.class))).thenReturn(new PageImpl<>(List.of(PdfReportsTest.item("Огляд"))));
        assertThat(documents.catalog()).startsWith("%PDF".getBytes());
        assertThat(ReportController.csvField("=SUM(A1)")).isEqualTo("\"'=SUM(A1)\"");
        assertThat(ReportController.csvField("a\"b")).isEqualTo("\"a\"\"b\"");
        assertThat(ReportController.csvField(null)).isEqualTo("\"\"");
    }
}
