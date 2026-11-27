package com.autoservice.service;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class CatalogEventAudit {
    private static final Logger log = LoggerFactory.getLogger(CatalogEventAudit.class);
    private final JdbcTemplate jdbc;
    private final String instance;

    public CatalogEventAudit(JdbcTemplate jdbc, @Value("${maintenance.instance-id}") String instance) {
        this.jdbc = jdbc;
        this.instance = instance;
    }

    @Scheduled(cron = "${maintenance.cron}")
    @SchedulerLock(name = "catalog-event-audit", lockAtMostFor = "${maintenance.lock-at-most}",
            lockAtLeastFor = "${maintenance.lock-at-least}")
    public void record() {
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM catalog_event_journal", Integer.class);
        jdbc.update("INSERT INTO catalog_audit_runs (instance_id, event_count) VALUES (?, ?)", instance, count);
        log.info("Перевірка журналу: інстанс {}, подій {}", instance, count);
    }
}
