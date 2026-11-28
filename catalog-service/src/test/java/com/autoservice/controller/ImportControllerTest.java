package com.autoservice.controller;

import com.autoservice.batch.ImportFiles;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.*;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobInstanceAlreadyCompleteException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Files;
import java.nio.file.Path;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class ImportControllerTest {
    @TempDir Path directory;
    ImportFiles files = mock(ImportFiles.class);
    JobLauncher launcher = mock(JobLauncher.class);
    Job job = mock(Job.class);
    JobExplorer explorer = mock(JobExplorer.class);
    com.autoservice.batch.ImportRuns runs = mock(com.autoservice.batch.ImportRuns.class);
    ImportController controller = new ImportController(files, launcher, job, explorer, runs);
    MockMultipartFile upload = new MockMultipartFile("file", "services.csv", "text/csv", "CSV".getBytes());

    @Test
    void returns202AndIdentifiesByContentWhileRerunAddsNewIdentity() throws Exception {
        Path path = Files.createFile(directory.resolve("stored.csv"));
        when(files.store(upload)).thenReturn(new ImportFiles.Stored(path, "services.csv", "hash"));
        when(launcher.run(eq(job), any())).thenAnswer(call -> {
            var params = call.getArgument(1, JobParameters.class);
            assertThat(params.getParameters().get("sha256").isIdentifying()).isTrue();
            assertThat(params.getParameters().get("file").isIdentifying()).isFalse();
            assertThat(params.getString("requestedBy")).isEqualTo("system");
            return new JobExecution(new JobInstance(1L, "serviceImport"), 7L, params);
        });
        assertThat(controller.start(upload, false).getStatusCode().value()).isEqualTo(202);
        assertThat(controller.start(upload, true).getBody()).containsEntry("executionId", 7L);
        var capture = org.mockito.ArgumentCaptor.forClass(JobParameters.class);
        verify(launcher, times(2)).run(eq(job), capture.capture());
        assertThat(capture.getAllValues().get(0).getParameters()).doesNotContainKey("rerun");
        assertThat(capture.getAllValues().get(1).getString("rerun")).isNotBlank();
    }

    @Test
    void duplicateAndUnexpectedFailureCleanUpUnusedUpload() throws Exception {
        for (boolean duplicate : new boolean[]{true, false}) {
            Path path = Files.createTempFile(directory, "upload-", ".csv");
            when(files.store(upload)).thenReturn(new ImportFiles.Stored(path, "services.csv", "hash"));
            if (duplicate) doThrow(new JobInstanceAlreadyCompleteException("done")).when(launcher).run(eq(job), any());
            else doThrow(new IllegalStateException("failure")).when(launcher).run(eq(job), any());
            if (duplicate) assertThatThrownBy(() -> controller.start(upload, false)).isInstanceOf(ResponseStatusException.class)
                    .satisfies(error -> assertThat(((ResponseStatusException) error).getStatusCode().value()).isEqualTo(409));
            else assertThatThrownBy(() -> controller.start(upload, false)).isInstanceOf(IllegalStateException.class);
            assertThat(path).doesNotExist();
        }
    }

    @Test
    void statusSumsAllStepCountersAndMissingExecutionIs404() {
        var execution = new JobExecution(new JobInstance(1L, "serviceImport"), 7L, new JobParameters());
        var first = execution.createStepExecution("one");
        first.setReadCount(5); first.setWriteCount(3); first.setFilterCount(1); first.setReadSkipCount(1);
        var second = execution.createStepExecution("two");
        second.setReadCount(2); second.setWriteCount(1); second.setProcessSkipCount(1);
        execution.setStatus(BatchStatus.COMPLETED);
        when(explorer.getJobExecution(7L)).thenReturn(execution);
        var result = controller.status(7);
        assertThat(result.status()).isEqualTo("COMPLETED");
        assertThat(result.read()).isEqualTo(7); assertThat(result.write()).isEqualTo(4);
        assertThat(result.filter()).isEqualTo(1); assertThat(result.skip()).isEqualTo(2);
        assertThatThrownBy(() -> controller.status(999)).isInstanceOf(ResponseStatusException.class);
    }
}
