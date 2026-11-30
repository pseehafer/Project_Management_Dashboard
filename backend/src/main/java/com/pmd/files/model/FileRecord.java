package com.pmd.files.model;

import java.time.LocalDateTime;

import com.pmd.task.TaskInfo;

/**
 * A row of the project_file table, joined with the uploader's username and the attached task.
 *
 * @param storageKey random UUID: the file's name on disk (never shown to users)
 * @param task       the attached Kanban task, or {@code null}
 */
public record FileRecord(
        int id,
        int projectId,
        int folderId,
        String name,
        String storageKey,
        String mimeType,
        long sizeBytes,
        Integer copiedFromId,
        Integer uploadedBy,
        String uploadedByUsername,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        TaskInfo task) {

    /** True when the attached task is In Progress for someone other than {@code userId}. */
    public boolean isLockedFor(int userId) {
        return task != null && task.isLockedFor(userId);
    }
}
