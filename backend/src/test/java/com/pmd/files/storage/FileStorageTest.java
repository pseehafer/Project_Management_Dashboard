package com.pmd.files.storage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.pmd.files.FilesProperties;

/** Both storage strategies must behave the same way. */
class FileStorageTest {

    @TempDir
    Path tempDir;

    @Test
    void localDiskStorage() throws IOException {
        exercise(new LocalDiskStorage(new FilesProperties(tempDir, 10, Set.of("txt"))));
    }

    @Test
    void inMemoryStorage() throws IOException {
        exercise(new InMemoryStorage());
    }

    @Test
    void diskStorageRefusesKeysThatCouldEscapeItsFolder() {
        LocalDiskStorage disk = new LocalDiskStorage(new FilesProperties(tempDir, 10, Set.of("txt")));
        assertThatThrownBy(() -> disk.open(1, "../../etc/passwd")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> disk.save(1, null, InputStream.nullInputStream()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void openingAMissingFileFails() {
        LocalDiskStorage disk = new LocalDiskStorage(new FilesProperties(tempDir, 10, Set.of("txt")));
        String missing = UUID.randomUUID().toString();
        assertThatThrownBy(() -> disk.open(1, missing)).isInstanceOf(UncheckedIOException.class);
        assertThatThrownBy(() -> new InMemoryStorage().open(1, missing)).isInstanceOf(UncheckedIOException.class);
    }

    private static void exercise(FileStorage storage) throws IOException {
        String a = UUID.randomUUID().toString();
        String b = UUID.randomUUID().toString();
        String other = UUID.randomUUID().toString();

        storage.save(1, a, stream("hello"));
        storage.save(2, other, stream("other project"));
        assertThat(storage.exists(1, a)).isTrue();
        assertThat(read(storage, 1, a)).isEqualTo("hello");

        storage.copy(1, a, b);
        assertThat(read(storage, 1, b)).isEqualTo("hello");

        storage.delete(1, a);
        assertThat(storage.exists(1, a)).isFalse();
        storage.delete(1, a); // deleting twice is fine
        assertThat(storage.exists(1, b)).isTrue();

        storage.deleteProject(1);
        assertThat(storage.exists(1, b)).isFalse();
        assertThat(storage.exists(2, other)).isTrue(); // other projects untouched
        storage.deleteProject(99); // unknown project is fine
    }

    private static InputStream stream(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    private static String read(FileStorage storage, int projectId, String key) throws IOException {
        try (InputStream in = storage.open(projectId, key)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
