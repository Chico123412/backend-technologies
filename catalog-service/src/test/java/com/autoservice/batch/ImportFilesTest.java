package com.autoservice.batch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.nio.file.Path;
import java.nio.file.Files;
import static org.assertj.core.api.Assertions.*;

class ImportFilesTest {
    @TempDir Path directory;
    ImportFiles files() { return new ImportFiles(new ImportSettings(directory, 10, 2, 4)); }
    @ParameterizedTest
    @ValueSource(strings = {"../outside.csv", "..\\outside.csv", "/tmp/outside.csv", "C:\\outside.csv", "file.txt", "bad\u0000.csv"})
    void rejectsUnsafeOriginalNames(String name) {
        assertThatThrownBy(() -> files().store(new MockMultipartFile("file", name, "text/csv", new byte[]{1})))
                .isInstanceOf(ResponseStatusException.class);
    }
    @Test
    void storesOnlyInsideDirectoryAndHashesContentIndependentlyOfName() throws Exception {
        var first = files().store(new MockMultipartFile("file", "one.csv", "text/csv", "content".getBytes()));
        var second = files().store(new MockMultipartFile("file", "two.csv", "text/csv", "content".getBytes()));
        assertThat(first.sha256()).isEqualTo(second.sha256());
        assertThat(first.path().getParent()).isEqualTo(directory);
        assertThat(first.path()).isNotEqualTo(second.path());
        assertThat(Files.readString(first.path())).isEqualTo("content");
    }
    @Test void rejectsEmptyFileAndInvalidSettings() {
        assertThatThrownBy(() -> files().store(new MockMultipartFile("file", "empty.csv", "text/csv", new byte[0])))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> new ImportSettings(directory, 0, -1, 4)).isInstanceOf(IllegalArgumentException.class);
    }
}
