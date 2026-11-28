package com.autoservice.report;

import com.autoservice.entity.ServiceItem;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import static org.assertj.core.api.Assertions.*;

class PdfReportsTest {
    static ReportSettings settings() { return new ReportSettings(500, 2, "Europe/Kyiv", "/reports/fonts/DejaVuSans.ttf", "/reports/fonts/DejaVuSans-Bold.ttf"); }
    static ServiceItem item(String name) {
        var item = new ServiceItem(); item.setId(1L); item.setName(name); item.setDescription("Огляд & перевірка <деталей>");
        item.setPrice(new BigDecimal("100.50")); item.setDurationMinutes(30); return item;
    }
    @Test
    void ukrainianPdfEmbedsFontsEscapesMarkupAndUsesJavaTotals() throws Exception {
        var renderer = new PdfReports(settings()); renderer.checkFonts();
        var model = new DocumentModels(settings()).create("Рахунок", "123", "Клієнт", List.of(item("Заміна масла"), item("<script> & колеса")), true);
        assertThat(model.subtotal()).isEqualTo("201,00"); assertThat(model.discount()).isEqualTo("10,05"); assertThat(model.total()).isEqualTo("190,95");
        assertThat(model.zone()).isEqualTo("Europe/Kyiv");
        try (var pdf = Loader.loadPDF(renderer.render(model))) {
            String text = new PDFTextStripper().getText(pdf);
            assertThat(text).contains("Заміна масла", "Клієнт", "190,95", "<script> & колеса", "Огляд & перевірка <деталей>");
            var resources = pdf.getPage(0).getResources();
            for (var font : resources.getFontNames()) assertThat(resources.getFont(font).isEmbedded()).isTrue();
        }
    }
    @Test
    void tableHeaderAndPageNumbersAppearOnEveryPage() throws Exception {
        var items = new ArrayList<ServiceItem>();
        for (int i = 0; i < 120; i++) items.add(item("Послуга " + i));
        byte[] bytes = new PdfReports(settings()).render(new DocumentModels(settings()).create("Каталог", "1", "Адміністратор", items, false));
        try (var pdf = Loader.loadPDF(bytes)) {
            assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
            var text = new PDFTextStripper();
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                text.setStartPage(page); text.setEndPage(page);
                assertThat(text.getText(pdf)).contains("Ціна, грн", "Сторінка " + page + " з " + pdf.getNumberOfPages());
            }
        }
    }
    @Test
    void missingFontsAndBrokenTemplatesFailInsteadOfProducingDocument() {
        var bad = new ReportSettings(10, 2, "Europe/Kyiv", "/missing.ttf", "/missing.ttf");
        assertThatThrownBy(() -> new PdfReports(bad).checkFonts()).isInstanceOf(IllegalStateException.class);
        var renderer = new PdfReports(settings());
        var model = new DocumentModels(settings()).create("Рахунок", "1", "Клієнт", List.of(item("Огляд")), true);
        assertThatThrownBy(() -> renderer.render("broken.ftlh", model)).isInstanceOf(ReportFailure.class);
        assertThatThrownBy(() -> renderer.render("malformed.ftlh", model)).isInstanceOf(ReportFailure.class);
        assertThatThrownBy(() -> new ReportSettings(0, 0, "invalid", "x", "y")).isInstanceOf(IllegalArgumentException.class);
    }
}
