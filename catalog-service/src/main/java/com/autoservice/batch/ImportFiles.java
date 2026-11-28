package com.autoservice.batch;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Locale;

@Component
public class ImportFiles {
    private final Path directory;
    public ImportFiles(ImportSettings settings) { directory = settings.directory().toAbsolutePath().normalize(); }
    public record Stored(Path path, String originalName, String sha256) { }

    public Stored store(MultipartFile file) throws IOException {
        String name = file.getOriginalFilename();
        if (name == null || name.isBlank() || name.length() > 180 || name.contains("..") || name.contains("/")
                || name.contains("\\") || name.contains(":") || name.chars().anyMatch(Character::isISOControl)
                || !name.toLowerCase(Locale.ROOT).endsWith(".csv") || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Некоректне ім’я або порожній CSV-файл");
        }
        Files.createDirectories(directory);
        Path target = Files.createTempFile(directory, "services-", ".csv");
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = new DigestInputStream(file.getInputStream(), digest)) {
                Files.copy(input, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            return new Stored(target, name, HexFormat.of().formatHex(digest.digest()));
        } catch (Exception error) {
            Files.deleteIfExists(target);
            if (error instanceof IOException io) throw io;
            throw new IllegalStateException(error);
        }
    }
}
