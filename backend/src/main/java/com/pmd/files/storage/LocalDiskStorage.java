package com.pmd.files.storage;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import com.pmd.files.FilesProperties;

/** Stores bytes on the server's disk as {@code <storage-root>/<projectId>/<uuid>}. The default. */
@Component
@ConditionalOnProperty(name = "app.files.storage-type", havingValue = "disk", matchIfMissing = true)
public class LocalDiskStorage implements FileStorage {

    /** Keys are UUIDs we generate; refusing anything else makes path tricks like "../" impossible. */
    private static final Pattern SAFE_KEY = Pattern.compile("[0-9a-fA-F-]{36}");

    private final Path root;

    public LocalDiskStorage(FilesProperties properties) {
        this.root = properties.storageRoot().toAbsolutePath().normalize();
    }

    @Override
    public void save(int projectId, String key, InputStream content) {
        Path target = pathFor(projectId, key);
        try {
            Files.createDirectories(target.getParent());
            Files.copy(content, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save file " + key, e);
        }
    }

    @Override
    public InputStream open(int projectId, String key) {
        try {
            return Files.newInputStream(pathFor(projectId, key));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read file " + key, e);
        }
    }

    @Override
    public void copy(int projectId, String sourceKey, String targetKey) {
        try {
            Path target = pathFor(projectId, targetKey);
            Files.createDirectories(target.getParent());
            Files.copy(pathFor(projectId, sourceKey), target);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not copy file " + sourceKey, e);
        }
    }

    @Override
    public void delete(int projectId, String key) {
        try {
            Files.deleteIfExists(pathFor(projectId, key));
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete file " + key, e);
        }
    }

    @Override
    public void deleteProject(int projectId) {
        Path dir = root.resolve(Integer.toString(projectId));
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            // Reverse order puts files before their folders, so each folder is empty when we delete it.
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(path);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not delete files of project " + projectId, e);
        }
    }

    @Override
    public boolean exists(int projectId, String key) {
        return Files.exists(pathFor(projectId, key));
    }

    private Path pathFor(int projectId, String key) {
        if (key == null || !SAFE_KEY.matcher(key).matches()) {
            throw new IllegalArgumentException("Invalid storage key");
        }
        return root.resolve(Integer.toString(projectId)).resolve(key);
    }
}
