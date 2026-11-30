package com.pmd.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.pmd.files.model.FolderRecord;

class FolderIndexTest {

    //  1 (root)
    //  |-- 2 apps
    //  |   `-- 3 Backend
    //  |       `-- 5 tests
    //  `-- 4 Zebra
    static final FolderIndex INDEX = new FolderIndex(List.of(
            folder(1, null, "Proj"),
            folder(4, 1, "Zebra"),
            folder(2, 1, "apps"),
            folder(3, 2, "Backend"),
            folder(5, 3, "tests")));

    static FolderRecord folder(int id, Integer parentId, String name) {
        return new FolderRecord(id, 7, parentId, name, null, LocalDateTime.now(), LocalDateTime.now());
    }

    @Test
    void rootAndLookup() {
        assertThat(INDEX.root().id()).isEqualTo(1);
        assertThat(INDEX.get(3).name()).isEqualTo("Backend");
        assertThat(INDEX.get(99)).isNull();
    }

    @Test
    void childrenAreSortedByNameIgnoringCase() {
        assertThat(INDEX.children(1)).extracting(FolderRecord::name).containsExactly("apps", "Zebra");
        assertThat(INDEX.children(5)).isEmpty();
    }

    @Test
    void pathsStartWithTheProjectName() {
        assertThat(INDEX.path(1, "Capstone")).isEqualTo("/Capstone");
        assertThat(INDEX.path(5, "Capstone")).isEqualTo("/Capstone/apps/Backend/tests");
    }

    @Test
    void ancestorsGoFromRootToTheFolder() {
        assertThat(INDEX.ancestorsOf(5)).extracting(FolderRecord::id).containsExactly(1, 2, 3, 5);
    }

    @Test
    void depthAndHeight() {
        assertThat(INDEX.depth(1)).isZero();
        assertThat(INDEX.depth(5)).isEqualTo(3);
        assertThat(INDEX.height(1)).isEqualTo(3);
        assertThat(INDEX.height(2)).isEqualTo(2);
        assertThat(INDEX.height(4)).isZero();
    }

    @Test
    void subtree() {
        assertThat(INDEX.subtreeIds(2)).containsExactlyInAnyOrder(2, 3, 5);
        assertThat(INDEX.isInSubtree(5, 2)).isTrue();
        assertThat(INDEX.isInSubtree(2, 2)).isTrue();
        assertThat(INDEX.isInSubtree(4, 2)).isFalse();
        assertThat(INDEX.isInSubtree(2, 5)).isFalse();
    }

    @Test
    void aProjectMustHaveARoot() {
        assertThatThrownBy(() -> new FolderIndex(List.of(folder(2, 1, "orphan"))))
                .isInstanceOf(IllegalStateException.class);
    }
}
