package com.autoservice.report;

import com.autoservice.entity.ServiceItem;
import org.springframework.stereotype.Component;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

@Component
public class DocumentModels {
    private final ReportSettings settings;
    public DocumentModels(ReportSettings settings) { this.settings = settings; }
    public PrintDocument create(String title, String number, String customer, List<ServiceItem> items, boolean discountAllowed) {
        List<PrintDocument.Line> lines = new ArrayList<>();
        BigDecimal sum = BigDecimal.ZERO;
        for (var item : items) {
            sum = sum.add(item.getPrice());
            lines.add(new PrintDocument.Line(lines.size() + 1, item.getName(),
                    item.getDescription() == null ? "" : item.getDescription(), money(item.getPrice()), item.getDurationMinutes()));
        }
        BigDecimal discount = discountAllowed && items.size() >= 2
                ? sum.multiply(new BigDecimal("0.05")).setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
        String date = ZonedDateTime.now(ZoneId.of(settings.zone())).format(DateTimeFormatter.ofPattern("dd.MM.uuuu HH:mm"));
        return new PrintDocument(title, number, customer, date, settings.zone(), List.copyOf(lines),
                money(sum), money(discount), money(sum.subtract(discount)));
    }
    private String money(BigDecimal amount) { return amount.setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ','); }
}
