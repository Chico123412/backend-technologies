package com.autoservice;

import com.autoservice.entity.ServiceItem;
import com.autoservice.repository.ServiceRepository;
import com.autoservice.audit.EntityHistory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import java.math.BigDecimal;
import java.util.UUID;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@EnabledIfEnvironmentVariable(named = "RUN_POSTGRES_TESTS", matches = "true")
class PostgresAuditingIntegrationTest {
    @Autowired JdbcTemplate jdbc;
    @Autowired ServiceRepository repository;
    @Autowired EntityHistory history;
    @MockitoBean JwtDecoder decoder;
    @MockitoBean ClientRegistrationRepository clients;

    @Test
    void triggerRecordsDirectSqlCreateUpdateDeleteOutsideHibernate() {
        String code = "sql-" + UUID.randomUUID();
        Long id = jdbc.queryForObject("INSERT INTO service_items (code,name,price,duration_minutes) VALUES (?, 'SQL item', 10, 30) RETURNING id", Long.class, code);
        jdbc.update("UPDATE service_items SET price=20 WHERE id=?", id);
        jdbc.update("DELETE FROM service_items WHERE id=?", id);
        assertThat(jdbc.queryForList("SELECT operation FROM service_item_db_history WHERE service_id=? ORDER BY id", String.class, id))
                .containsExactly("INSERT", "UPDATE", "DELETE");
        assertThat(jdbc.queryForObject("SELECT (new_data->>'price')::numeric FROM service_item_db_history WHERE service_id=? AND operation='UPDATE'", BigDecimal.class, id))
                .isEqualByComparingTo("20");
        assertThat(jdbc.queryForObject("SELECT old_data->>'code' FROM service_item_db_history WHERE service_id=? AND operation='DELETE'", String.class, id)).isEqualTo(code);
        assertThat(jdbc.queryForObject("SELECT database_user FROM service_item_db_history WHERE service_id=? LIMIT 1", String.class, id))
                .isEqualTo(jdbc.queryForObject("SELECT CURRENT_USER", String.class));
        assertThat(history.read("services", id)).isEmpty();
    }

    @Test
    void jpaChangeHasBothEnversRevisionAndDatabaseHistory() {
        var item = new ServiceItem();
        item.setName("JPA item"); item.setPrice(new BigDecimal("15")); item.setDurationMinutes(30);
        item = repository.saveAndFlush(item);
        assertThat(history.read("services", item.getId())).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM service_item_db_history WHERE service_id=?", Integer.class, item.getId())).isEqualTo(1);
    }
}
