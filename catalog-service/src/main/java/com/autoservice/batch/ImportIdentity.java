package com.autoservice.batch;

import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobExecutionListener;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import java.util.List;

@Component
public class ImportIdentity implements JobExecutionListener {
    @Override
    public void beforeJob(JobExecution execution) {
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated("batch:serviceImport", null, List.of()));
        SecurityContextHolder.setContext(context);
    }
    @Override
    public void afterJob(JobExecution execution) { SecurityContextHolder.clearContext(); }
}
