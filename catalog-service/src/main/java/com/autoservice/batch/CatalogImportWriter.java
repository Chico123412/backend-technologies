package com.autoservice.batch;

import com.autoservice.mapper.ServiceMapper;
import com.autoservice.messaging.CatalogEventOutbox;
import com.autoservice.repository.ServiceRepository;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.stereotype.Component;

@Component
public class CatalogImportWriter implements ItemWriter<ImportItem> {
    private final ServiceRepository repository;
    private final ServiceMapper mapper;
    private final CatalogEventOutbox outbox;

    public CatalogImportWriter(ServiceRepository repository, ServiceMapper mapper, CatalogEventOutbox outbox) {
        this.repository = repository; this.mapper = mapper; this.outbox = outbox;
    }
    @Override
    public void write(Chunk<? extends ImportItem> chunk) {
        for (var row : chunk) {
            var item = row.entity();
            // A code can occur more than once inside one chunk; it must still identify one entity.
            if (item.getId() == null) repository.findByCode(item.getCode()).ifPresent(old -> item.setId(old.getId()));
            String action = item.getId() == null ? "CREATED" : "UPDATED";
            var saved = repository.saveAndFlush(item);
            outbox.record(action, mapper.toResponse(saved));
        }
    }
}
