package com.autoservice;

import org.h2.tools.Server;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import static org.assertj.core.api.Assertions.assertThat;

class TwoInstancesTest {
    @Test
    @Timeout(100)
    void twoApplicationProcessesShareOneDatabaseLockAndSurvivorContinues() throws Exception {
        Server database = Server.createTcpServer("-tcpPort", "0", "-ifNotExists").start();
        String url = "jdbc:h2:tcp://localhost:" + database.getPort()
                + "/mem:two_nodes;MODE=PostgreSQL;DB_CLOSE_DELAY=-1";
        JdbcTemplate jdbc = new JdbcTemplate(new DriverManagerDataSource(url, "sa", ""));
        Process first = null;
        Process second = null;
        try {
            int portA = freePort();
            int portB = freePort();
            first = start("node-a", portA, url);
            ready(first, portA, "node-a");
            waitFor(() -> jdbc.queryForObject("SELECT COUNT(*) FROM catalog_audit_runs WHERE instance_id='node-a'", Integer.class) > 0);
            second = start("node-b", portB, url);
            ready(second, portB, "node-b");
            int initial = jdbc.queryForObject("SELECT COUNT(*) FROM catalog_audit_runs", Integer.class);
            waitFor(() -> jdbc.queryForObject("SELECT COUNT(*) FROM catalog_audit_runs", Integer.class) >= initial + 3);
            List<java.sql.Timestamp> times = jdbc.query("SELECT executed_at FROM catalog_audit_runs ORDER BY executed_at",
                    (row, number) -> row.getTimestamp(1));
            for (int i = 1; i < times.size(); i++) {
                assertThat(times.get(i).getTime() - times.get(i - 1).getTime()).isGreaterThanOrEqualTo(1400);
            }
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shedlock WHERE name='catalog-event-audit'", Integer.class)).isEqualTo(1);
            first.destroy();
            assertThat(first.waitFor(10, TimeUnit.SECONDS)).isTrue();
            int before = jdbc.queryForObject("SELECT COUNT(*) FROM catalog_audit_runs WHERE instance_id='node-b'", Integer.class);
            waitFor(() -> jdbc.queryForObject("SELECT COUNT(*) FROM catalog_audit_runs WHERE instance_id='node-b'", Integer.class) > before);
            assertThat(second.isAlive()).isTrue();
        } finally {
            if (first != null) first.destroyForcibly().waitFor();
            if (second != null) second.destroyForcibly().waitFor();
            database.stop();
        }
    }

    private Process start(String instance, int port, String url) throws Exception {
        Path log = Path.of("target", "shedlock-" + instance + ".log");
        List<String> args = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx192m", "-cp",
                System.getProperty("java.class.path"), ReportingApplication.class.getName(),
                "--server.port=" + port, "--spring.datasource.url=" + url,
                "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.datasource.username=sa",
                "--spring.datasource.password=", "--spring.quartz.auto-startup=false",
                "--spring.quartz.properties.org.quartz.jobStore.driverDelegateClass=org.quartz.impl.jdbcjobstore.StdJDBCDelegate",
                "--spring.rabbitmq.listener.simple.auto-startup=false", "--maintenance.cron=*/2 * * * * *",
                "--maintenance.lock-at-least=PT1.5S", "--maintenance.lock-at-most=PT10S",
                "--maintenance.instance-id=" + instance));
        return new ProcessBuilder(args).redirectErrorStream(true).redirectOutput(log.toFile()).start();
    }

    private void ready(Process process, int port, String instance) throws Exception {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofMillis(200)).build();
        long limit = System.nanoTime() + Duration.ofSeconds(35).toNanos();
        while (System.nanoTime() < limit && process.isAlive()) {
            try {
                var response = client.send(HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/status"))
                        .timeout(Duration.ofMillis(500)).build(), HttpResponse.BodyHandlers.discarding());
                if (response.statusCode() == 200) return;
            } catch (java.io.IOException ignored) { }
            Thread.sleep(100);
        }
        throw new AssertionError("Інстанс не запустився: " + instance + "\n"
                + Files.readString(Path.of("target", "shedlock-" + instance + ".log")));
    }

    private void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        long limit = System.nanoTime() + Duration.ofSeconds(12).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < limit) Thread.sleep(50);
        assertThat(condition.getAsBoolean()).isTrue();
    }

    private int freePort() throws Exception {
        try (ServerSocket socket = new ServerSocket(0)) { return socket.getLocalPort(); }
    }
}
