package com.autoservice.controller;

import com.autoservice.annotation.ApiController;
import com.autoservice.audit.CurrentAuditor;
import com.autoservice.batch.ImportFiles;
import org.springframework.batch.core.*;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.batch.core.repository.JobRestartException;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Map;
import java.util.UUID;

@ApiController("/api/admin/imports")
public class ImportController {
    private final ImportFiles files;
    private final JobLauncher launcher;
    private final Job job;
    private final JobExplorer explorer;
    private final com.autoservice.batch.ImportRuns runs;
    public ImportController(ImportFiles files, @Qualifier("importJobLauncher") JobLauncher launcher,
            Job catalogImportJob, JobExplorer explorer, com.autoservice.batch.ImportRuns runs) {
        this.files = files; this.launcher = launcher; this.job = catalogImportJob; this.explorer = explorer; this.runs = runs;
    }

    @PostMapping(consumes = "multipart/form-data")
    public ResponseEntity<Map<String, Long>> start(@RequestParam("file") MultipartFile file,
            @RequestParam(defaultValue = "false") boolean rerun) throws IOException, JobParametersInvalidException {
        var stored = files.store(file);
        var parameters = new JobParametersBuilder().addString("sha256", stored.sha256())
                .addString("file", stored.path().toString(), false)
                .addString("originalFile", stored.originalName(), false)
                .addString("requestedBy", CurrentAuditor.name(), false);
        if (rerun) parameters.addString("rerun", UUID.randomUUID().toString());
        try {
            if (!rerun && runs.exists(stored.sha256()))
                throw new ResponseStatusException(HttpStatus.CONFLICT, "Цей файл уже імпортувався; rerun=true дозволяє повтор");
            var execution = launcher.run(job, parameters.toJobParameters());
            return ResponseEntity.accepted().body(Map.of("executionId", execution.getId()));
        } catch (JobExecutionAlreadyRunningException | JobInstanceAlreadyCompleteException | JobRestartException error) {
            Files.deleteIfExists(stored.path());
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Цей файл уже імпортувався; rerun=true дозволяє повтор", error);
        } catch (RuntimeException | JobParametersInvalidException error) {
            Files.deleteIfExists(stored.path());
            throw error;
        }
    }

    public record ImportStatus(long executionId, String status, String exitCode, long read, long write, long filter, long skip) { }

    @GetMapping("/{id}")
    public ImportStatus status(@PathVariable long id) {
        var execution = explorer.getJobExecution(id);
        if (execution == null || !execution.getJobInstance().getJobName().equals("serviceImport"))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Імпорт не знайдено");
        long read = 0, write = 0, filter = 0, skip = 0;
        for (var step : execution.getStepExecutions()) {
            read += step.getReadCount(); write += step.getWriteCount(); filter += step.getFilterCount(); skip += step.getSkipCount();
        }
        return new ImportStatus(id, execution.getStatus().name(), execution.getExitStatus().getExitCode(), read, write, filter, skip);
    }
}
