package com.autoservice.audit;

import com.autoservice.entity.*;
import jakarta.persistence.EntityManager;
import org.hibernate.envers.AuditReaderFactory;
import org.hibernate.envers.query.AuditEntity;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
public class EntityHistory {
    private final EntityManager entityManager;
    public EntityHistory(EntityManager entityManager) { this.entityManager = entityManager; }
    public record Version(int revision, Instant time, String author, String operation, Map<String, Object> data) { }

    @Transactional(readOnly = true)
    public List<Version> read(String type, long id) {
        Class<?> entity = switch (type) {
            case "services" -> ServiceItem.class;
            case "workshops" -> Workshop.class;
            case "mechanics" -> Mechanic.class;
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Невідомий тип сутності");
        };
        List<?> rows = AuditReaderFactory.get(entityManager).createQuery()
                .forRevisionsOfEntity(entity, false, true).add(AuditEntity.id().eq(id))
                .addOrder(AuditEntity.revisionNumber().asc()).getResultList();
        return rows.stream().map(value -> {
            Object[] row = (Object[]) value;
            var revision = (AuditRevision) row[1];
            Map<String, Object> data = new LinkedHashMap<>();
            if (row[0] instanceof ServiceItem item) {
                data.put("id", item.getId()); data.put("code", item.getCode()); data.put("name", item.getName());
                data.put("description", item.getDescription()); data.put("price", item.getPrice());
                data.put("durationMinutes", item.getDurationMinutes());
            } else if (row[0] instanceof Workshop item) {
                data.put("id", item.getId()); data.put("name", item.getName()); data.put("address", item.getAddress());
            } else if (row[0] instanceof Mechanic item) {
                data.put("id", item.getId()); data.put("name", item.getName()); data.put("specialty", item.getSpecialty());
            }
            return new Version(revision.getId(), Instant.ofEpochMilli(revision.getTimestamp()),
                    revision.getChangedBy(), row[2].toString(), data);
        }).toList();
    }
}
