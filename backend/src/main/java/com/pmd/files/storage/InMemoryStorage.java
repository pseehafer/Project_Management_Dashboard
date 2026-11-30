package com.pmd.files.storage;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Keeps bytes in memory, so everything is gone after a restart. Handy for demos and tests
 * ({@code app.files.storage-type=memory}), and a second example of the storage Strategy.
 */
@Component
@ConditionalOnProperty(name = "app.files.storage-type", havingValue = "memory")
public class InMemoryStorage implements FileStorage {

    private final Map<String, byte[]> files = new ConcurrentHashMap<>();

    @Override
    public void save(int projectId, String key, InputStream content) {
        try {
            files.put(mapKey(projectId, key), content.readAllBytes());
        } catch (IOException e) {
            throw new UncheckedIOException("Could not save file " + key, e);
        }
    }

    @Override
    public InputStream open(int projectId, String key) {
        byte[] bytes = files.get(mapKey(projectId, key));
        if (bytes == null) {
            throw new UncheckedIOException(new IOException("No stored file " + key));
        }
        return new ByteArrayInputStream(bytes);
    }

    @Override
    public void copy(int projectId, String sourceKey, String targetKey) {
        try (InputStream in = open(projectId, sourceKey)) {
            save(projectId, targetKey, in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    @Override
    public void delete(int projectId, String key) {
        files.remove(mapKey(projectId, key));
    }

    @Override
    public void deleteProject(int projectId) {
        files.keySet().removeIf(k -> k.startsWith(projectId + "/"));
    }

    @Override
    public boolean exists(int projectId, String key) {
        return files.containsKey(mapKey(projectId, key));
    }

    private static String mapKey(int projectId, String key) {
        return projectId + "/" + key;
    }
}
