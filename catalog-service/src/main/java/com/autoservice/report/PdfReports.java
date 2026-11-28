package com.autoservice.report;

import com.openhtmltopdf.pdfboxout.PdfRendererBuilder;
import freemarker.template.Configuration;
import freemarker.template.TemplateExceptionHandler;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Component;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.StringWriter;
import java.util.Map;

@Component
@EnableConfigurationProperties(ReportSettings.class)
public class PdfReports {
    private final ReportSettings settings;
    private final Configuration templates;
    public PdfReports(ReportSettings settings) {
        this.settings = settings;
        templates = new Configuration(Configuration.VERSION_2_3_35);
        templates.setClassForTemplateLoading(PdfReports.class, "/reports");
        templates.setDefaultEncoding("UTF-8");
        templates.setTemplateExceptionHandler(TemplateExceptionHandler.RETHROW_HANDLER);
        templates.setLogTemplateExceptions(false);
        templates.setWrapUncheckedExceptions(true);
        templates.setFallbackOnNullLoopVariable(false);
    }
    @PostConstruct
    public void checkFonts() {
        for (String path : new String[]{settings.font(), settings.boldFont()}) {
            try (InputStream input = open(path)) {
                if (input.read() < 0) throw new IllegalStateException("Порожній шрифт: " + path);
            } catch (Exception error) { throw new IllegalStateException("Відсутній або недоступний шрифт: " + path, error); }
        }
    }
    private InputStream open(String path) {
        InputStream input = PdfReports.class.getResourceAsStream(path);
        if (input == null) throw new IllegalStateException("Шрифт не знайдено: " + path);
        return input;
    }
    public byte[] render(PrintDocument document) { return render("document.ftlh", document); }
    public byte[] render(String template, PrintDocument document) {
        try (var output = new ByteArrayOutputStream()) {
            var html = new StringWriter();
            templates.getTemplate(template).process(Map.of("doc", document), html);
            var builder = new PdfRendererBuilder();
            builder.useFastMode();
            builder.useFont(() -> open(settings.font()), "DejaVu Sans", 400,
                    com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle.NORMAL, true);
            builder.useFont(() -> open(settings.boldFont()), "DejaVu Sans", 700,
                    com.openhtmltopdf.outputdevice.helper.BaseRendererBuilder.FontStyle.NORMAL, true);
            builder.useExternalResourceAccessControl((uri, type) -> false,
                    com.openhtmltopdf.outputdevice.helper.ExternalResourceControlPriority.RUN_BEFORE_RESOLVING_URI);
            builder.withHtmlContent(html.toString(), null);
            builder.toStream(output); builder.run();
            return output.toByteArray();
        } catch (Exception error) { throw new ReportFailure(error); }
    }
}
