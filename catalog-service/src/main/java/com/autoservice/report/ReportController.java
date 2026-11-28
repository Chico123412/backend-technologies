package com.autoservice.report;

import com.autoservice.annotation.ApiController;
import com.autoservice.repository.ServiceRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import java.nio.charset.StandardCharsets;
import java.util.List;

@ApiController("/api")
public class ReportController {
    private final DocumentService documents;
    private final ServiceRepository services;
    private final ReportSettings settings;
    public ReportController(DocumentService documents, ServiceRepository services, ReportSettings settings) {
        this.documents = documents; this.services = services; this.settings = settings;
    }
    public record Selection(@NotEmpty @Size(max = 10) List<@NotNull @Positive Long> serviceIds) { }
    @PostMapping("/reports/quote.pdf")
    public ResponseEntity<byte[]> quote(@Valid @RequestBody Selection request) {
        return pdf(documents.quote(request.serviceIds()), "quote.pdf");
    }
    @PostMapping("/documents")
    public ResponseEntity<byte[]> confirmation(@RequestHeader("Idempotency-Key") String key, @Valid @RequestBody Selection request) {
        var saved = documents.confirmation(key, request.serviceIds());
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header("X-Document-Id", saved.id())
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=confirmation-" + saved.id() + ".pdf")
                .cacheControl(CacheControl.noStore()).body(saved.bytes());
    }
    @GetMapping("/documents/{id}")
    public ResponseEntity<byte[]> read(@PathVariable String id) {
        var saved = documents.read(id); return pdf(saved.bytes(), "confirmation-" + saved.id() + ".pdf");
    }
    @GetMapping("/admin/reports/catalog.pdf")
    public ResponseEntity<byte[]> catalog() { return pdf(documents.catalog(), "catalog.pdf"); }
    private ResponseEntity<byte[]> pdf(byte[] bytes, String name) {
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString())
                .cacheControl(CacheControl.noStore()).body(bytes);
    }
    @GetMapping(value = "/admin/reports/catalog.csv", produces = "text/csv;charset=UTF-8")
    public ResponseEntity<StreamingResponseBody> csv() {
        StreamingResponseBody body = output -> {
            var writer = new java.io.OutputStreamWriter(output, StandardCharsets.UTF_8);
            writer.write("\uFEFFcode,name,description,price,durationMinutes\r\n");
            long last = 0;
            while (true) {
                var rows = services.findByIdGreaterThanOrderByIdAsc(last, org.springframework.data.domain.PageRequest.of(0, settings.csvPageSize()));
                if (rows.isEmpty()) break;
                for (var row : rows) {
                    writer.write(csvField(row.getCode()) + "," + csvField(row.getName()) + "," + csvField(row.getDescription())
                            + "," + row.getPrice().toPlainString() + "," + row.getDurationMinutes() + "\r\n");
                    last = row.getId();
                }
                writer.flush();
            }
            writer.flush();
        };
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=services.csv").body(body);
    }
    public static String csvField(String value) {
        if (value == null) value = "";
        if (!value.isEmpty() && "=+-@\t\r".indexOf(value.charAt(0)) >= 0) value = "'" + value;
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
