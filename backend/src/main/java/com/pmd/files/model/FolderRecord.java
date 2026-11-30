package com.pmd.files.model;

import java.time.LocalDateTime;

/** A row of the folder table. The project's root folder has {@code parentId == null}. */
public record FolderRecord(
        int id,
        int projectId,
        Integer parentId,
        String name,
        Integer createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public boolean isRoot() {
        return parentId == null;
    }
}
