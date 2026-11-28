package com.autoservice.batch;

import com.autoservice.dto.ServiceRequest;
import com.autoservice.entity.ServiceItem;
import com.autoservice.repository.ServiceRepository;
import jakarta.validation.Validator;
import org.springframework.batch.item.ItemProcessor;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.stream.Collectors;

public class CatalogRowProcessor implements ItemProcessor<CatalogRow, ImportItem> {
    private final ServiceRepository repository;
    private final Validator validator;
    private final String source;

    public CatalogRowProcessor(ServiceRepository repository, Validator validator, String source) {
        this.repository = repository;
        this.validator = validator;
        this.source = source;
    }

    @Override
    public ImportItem process(CatalogRow row) {
        if (!row.code().matches("[A-Za-z0-9_-]{1,64}")) throw new InvalidCatalogRow(row.line(), "Некоректний код послуги");
        BigDecimal price;
        int duration;
        try { price = new BigDecimal(row.price()); duration = Integer.parseInt(row.duration()); }
        catch (NumberFormatException error) { throw new InvalidCatalogRow(row.line(), "Ціна або тривалість не є числом"); }
        var request = new ServiceRequest(row.name(), row.description(), price, duration);
        var errors = validator.validate(request);
        if (!errors.isEmpty()) throw new InvalidCatalogRow(row.line(), errors.stream()
                .map(error -> error.getPropertyPath() + ": " + error.getMessage()).sorted().collect(Collectors.joining("; ")));
        ServiceItem item = repository.findByCode(row.code()).orElse(null);
        if (item != null && Objects.equals(item.getName(), row.name())
                && Objects.equals(item.getDescription(), row.description())
                && item.getPrice().compareTo(price) == 0 && item.getDurationMinutes() == duration) return null;
        if (item == null) item = new ServiceItem();
        item.setCode(row.code()); item.setName(row.name()); item.setDescription(row.description());
        item.setPrice(price); item.setDurationMinutes(duration); item.setImportSource(source);
        return new ImportItem(row.line(), item);
    }
}
