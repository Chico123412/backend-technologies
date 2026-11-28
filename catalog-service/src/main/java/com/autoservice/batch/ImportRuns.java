package com.autoservice.batch;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
public class ImportRuns {
    private final JdbcTemplate jdbc;
    public ImportRuns(JdbcTemplate jdbc) { this.jdbc = jdbc; }
    public boolean exists(String checksum) {
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM BATCH_JOB_EXECUTION_PARAMS p
                JOIN BATCH_JOB_EXECUTION e ON e.JOB_EXECUTION_ID=p.JOB_EXECUTION_ID
                JOIN BATCH_JOB_INSTANCE i ON i.JOB_INSTANCE_ID=e.JOB_INSTANCE_ID
                WHERE i.JOB_NAME='serviceImport' AND p.PARAMETER_NAME='sha256' AND p.PARAMETER_VALUE=?
                """, Integer.class, checksum);
        return count != null && count > 0;
    }
}
