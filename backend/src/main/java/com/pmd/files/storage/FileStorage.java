package com.pmd.files.storage;

import java.io.InputStream;

/**
 * Where file contents (bytes) are kept: Strategy pattern. The rest of the code only talks to
 * this interface, so storage can change (disk, memory, cloud) without touching the service.
 * Pick one with {@code app.files.storage-type}.
 *
 * <p>Files are addressed by project id + a random UUID key; user-typed names never reach here.
 * I/O problems are thrown as {@link java.io.UncheckedIOException}.
 */
public interface FileStorage {

    void save(int projectId, String key, InputStream content);

    /** Caller must close the stream. */
    InputStream open(int projectId, String key);

    void copy(int projectId, String sourceKey, String targetKey);

    /** No error if it's already gone. */
    void delete(int projectId, String key);

    /** Removes every stored file of a project. */
    void deleteProject(int projectId);

    boolean exists(int projectId, String key);
}
