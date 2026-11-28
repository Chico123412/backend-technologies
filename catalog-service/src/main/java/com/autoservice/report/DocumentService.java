package com.autoservice.report;

import com.autoservice.entity.ServiceItem;
import com.autoservice.repository.ServiceRepository;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.UUID;

@Service
public class DocumentService {
    private final ServiceRepository services;
    private final PdfReports renderer;
    private final DocumentModels models;
    private final ReportSettings settings;
    private final JdbcTemplate jdbc;
    public DocumentService(ServiceRepository services, PdfReports renderer, DocumentModels models, ReportSettings settings, JdbcTemplate jdbc) {
        this.services = services; this.renderer = renderer; this.models = models; this.settings = settings; this.jdbc = jdbc;
    }
    private List<ServiceItem> selected(List<Long> ids) {
        return ids.stream().map(id -> services.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Послугу не знайдено"))).toList();
    }
    @Transactional(readOnly = true)
    public byte[] quote(List<Long> ids) {
        return renderer.render(models.create("Розрахунок вартості послуг", "Попередній", owner(), selected(ids), true));
    }
    @Transactional(readOnly = true)
    @org.springframework.security.access.prepost.PreAuthorize("hasRole('ADMIN')")
    public byte[] catalog() {
        var rows = services.findAll(PageRequest.of(0, settings.maxRows() + 1, Sort.by("id"))).getContent();
        if (rows.size() > settings.maxRows()) throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                "PDF-каталог перевищує ліміт " + settings.maxRows() + " записів; доступний CSV-експорт");
        return renderer.render(models.create("Каталог послуг", "Каталог", "Адміністратор", rows, false));
    }
    public record Saved(String id, byte[] bytes) { }
    @Transactional
    public Saved confirmation(String key, List<Long> ids) {
        if (key == null || key.isBlank() || key.length() > 200)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Потрібний Idempotency-Key до 200 символів");
        String owner = owner();
        String id = UUID.randomUUID().toString();
        String request = ids.toString();
        jdbc.update("INSERT INTO saved_documents(id, owner_id, request_key, request_data) VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING",
                id, owner, key, request);
        return jdbc.queryForObject("SELECT id, request_data, pdf FROM saved_documents WHERE owner_id=? AND request_key=? FOR UPDATE", (row, n) -> {
            if (!row.getString("request_data").equals(request))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Ключ уже використано для іншого набору послуг");
            byte[] bytes = row.getBytes("pdf");
            String number = row.getString("id");
            if (bytes == null) {
                bytes = renderer.render(models.create("Підтвердження вибраних послуг", number, owner, selected(ids), true));
                jdbc.update("UPDATE saved_documents SET pdf=? WHERE id=?", bytes, number);
            }
            return new Saved(number, bytes);
        }, owner, key);
    }
    @Transactional(readOnly = true)
    public Saved read(String id) {
        String current = owner();
        var rows = jdbc.query("SELECT owner_id, pdf FROM saved_documents WHERE id=?", (row, n) -> {
            boolean admin = SecurityContextHolder.getContext().getAuthentication().getAuthorities().stream()
                    .anyMatch(authority -> authority.getAuthority().equals("ROLE_ADMIN"));
            if (!row.getString("owner_id").equals(current) && !admin) throw new AccessDeniedException("Документ іншого користувача");
            return new Saved(id, row.getBytes("pdf"));
        }, id);
        if (rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Документ не знайдено");
        return rows.get(0);
    }
    private String owner() {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth == null || !auth.isAuthenticated() || auth instanceof org.springframework.security.authentication.AnonymousAuthenticationToken)
            throw new AccessDeniedException("Потрібна автентифікація");
        return auth.getName();
    }
}
