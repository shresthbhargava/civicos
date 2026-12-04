package com.civicos.platform.domain.report.evidence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Photos on the local disk, in a folder that is not served by the web server. A host with
 * temporary disks needs another {@link EvidenceStorage}.
 */
@Component
public class LocalEvidenceStorage implements EvidenceStorage {

    private static final Pattern KEY = Pattern.compile("[0-9a-f]{32}");

    private final Path folder;

    public LocalEvidenceStorage(@Value("${civicos.evidence.dir:data/evidence}") String folder) {
        this.folder = Path.of(folder);
    }

    @Override
    public String save(byte[] content) {
        String key = UUID.randomUUID().toString().replace("-", "");
        try {
            Files.createDirectories(folder);
            Files.write(folder.resolve(key), content);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not store a photo", e);
        }
        return key;
    }

    @Override
    public byte[] load(String key) {
        try {
            return Files.readAllBytes(path(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read a stored photo", e);
        }
    }

    @Override
    public void delete(String key) {
        try {
            Files.deleteIfExists(path(key));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete a stored photo", e);
        }
    }

    private Path path(String key) {
        if (key == null || !KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Not a storage key");
        }
        return folder.resolve(key);
    }
}
