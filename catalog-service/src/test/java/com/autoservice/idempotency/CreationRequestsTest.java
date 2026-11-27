package com.autoservice.idempotency;

import com.autoservice.dto.ServiceResponse;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.interceptor.MatchAlwaysTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.http.ResponseEntity;
import java.math.BigDecimal;
import java.net.URI;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.assertj.core.api.Assertions.*;

class CreationRequestsTest {
    JdbcTemplate jdbc;
    CreationRequests requests;
    AtomicInteger created;

    @BeforeEach
    void setup() {
        var ds = new JdbcDataSource();
        ds.setURL("jdbc:h2:mem:" + java.util.UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        jdbc = new JdbcTemplate(ds);
        jdbc.execute("CREATE TABLE creation_requests (user_id VARCHAR(255), request_key VARCHAR(200), response_body TEXT, PRIMARY KEY(user_id, request_key))");
        jdbc.execute("CREATE TABLE items (id INT PRIMARY KEY)");
        var proxy = new ProxyFactory(new CreationRequests(jdbc, new ObjectMapper()));
        proxy.addAdvice(new TransactionInterceptor(new DataSourceTransactionManager(ds), new MatchAlwaysTransactionAttributeSource()));
        requests = (CreationRequests) proxy.getProxy();
        created = new AtomicInteger();
    }

    ResponseEntity<ServiceResponse> create() {
        int id = created.incrementAndGet();
        jdbc.update("INSERT INTO items VALUES (?)", id);
        return ResponseEntity.created(URI.create("/api/services/" + id))
                .body(new ServiceResponse((long) id, "Огляд", "", new BigDecimal("100.00"), 30));
    }

    @Test
    void concurrentRequestsWithSameKeyCreateOneItem() throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            var start = new CountDownLatch(1);
            Callable<ResponseEntity<ServiceResponse>> task = () -> { start.await(); return requests.create("user", "key", this::create); };
            var a = executor.submit(task);
            var b = executor.submit(task);
            start.countDown();
            assertThat(a.get(5, TimeUnit.SECONDS)).isEqualTo(b.get(5, TimeUnit.SECONDS));
            assertThat(created).hasValue(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM items", Integer.class)).isEqualTo(1);
        } finally { executor.shutdownNow(); }
    }

    @Test
    void failedCreationRollsBackKeyAndObjectThenCanBeRetried() {
        assertThatThrownBy(() -> requests.create("user", "key", () -> {
            create(); throw new IllegalStateException("temporary failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM items", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM creation_requests", Integer.class)).isZero();
        assertThat(requests.create("user", "key", this::create).getStatusCode().value()).isEqualTo(201);
    }

    @Test
    void serverErrorResponseIsNotStoredAndTransactionIsRolledBack() {
        assertThat(requests.create("user", "key", () -> {
            create(); return ResponseEntity.internalServerError().build();
        }).getStatusCode().value()).isEqualTo(500);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM items", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM creation_requests", Integer.class)).isZero();
        assertThat(requests.create("user", "key", this::create).getStatusCode().value()).isEqualTo(201);
    }
}
