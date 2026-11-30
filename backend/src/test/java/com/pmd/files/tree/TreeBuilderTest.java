package com.pmd.files.tree;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.pmd.files.FolderIndex;
import com.pmd.files.model.FileRecord;
import com.pmd.files.model.FolderRecord;

/** The Composite tree: sizes and counts roll up, and walk() gives every node its path. */
class TreeBuilderTest {

    static final LocalDateTime NOW = LocalDateTime.now();

    //  1 root: readme.md (10)
    //  `-- 2 Docs: a.txt (3)
    //      `-- 3 Specs: b.txt (5)
    static final FolderIndex INDEX = new FolderIndex(List.of(
            new FolderRecord(1, 7, null, "root", null, NOW, NOW),
            new FolderRecord(2, 7, 1, "Docs", null, NOW, NOW),
            new FolderRecord(3, 7, 2, "Specs", null, NOW, NOW)));

    static final List<FileRecord> FILES = List.of(
            file(10, 1, "readme.md", 10),
            file(11, 2, "a.txt", 3),
            file(12, 3, "b.txt", 5));

    static FileRecord file(int id, int folderId, String name, long size) {
        return new FileRecord(id, 7, folderId, name, "key-" + id, "text/plain", size, null, 1, "alice", NOW, NOW, null);
    }

    @Test
    void totalsRollUpThroughFolders() {
        FolderNode root = TreeBuilder.build(INDEX, 1, "Capstone", FILES);

        assertThat(root.name()).isEqualTo("Capstone");
        assertThat(root.fileCount()).isEqualTo(3);
        assertThat(root.totalSize()).isEqualTo(18);

        FolderNode docs = root.folders().get(0);
        assertThat(docs.name()).isEqualTo("Docs");
        assertThat(docs.fileCount()).isEqualTo(2);
        assertThat(docs.totalSize()).isEqualTo(8);
        assertThat(root.children()).hasSize(2); // Docs + readme.md
    }

    @Test
    void walkVisitsEveryNodeWithItsPath() {
        List<String> visited = new ArrayList<>();
        TreeBuilder.build(INDEX, 1, "Capstone", FILES).walk("", new FsVisitor() {
            @Override
            public void folder(String path, FolderNode folder) {
                visited.add(path);
            }

            @Override
            public void file(String path, FileNode file) {
                visited.add(path + " (" + file.totalSize() + ")");
            }
        });

        assertThat(visited).containsExactly(
                "Capstone/",
                "Capstone/Docs/",
                "Capstone/Docs/Specs/",
                "Capstone/Docs/Specs/b.txt (5)",
                "Capstone/Docs/a.txt (3)",
                "Capstone/readme.md (10)");
    }

    @Test
    void subtreeIgnoresFilesOutsideIt() {
        FolderNode docs = TreeBuilder.build(INDEX, 2, "Docs", FILES);
        assertThat(docs.fileCount()).isEqualTo(2);
        assertThat(docs.id()).isEqualTo(2);
    }
}
