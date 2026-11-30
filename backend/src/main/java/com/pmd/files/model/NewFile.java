package com.pmd.files.model;

/** Values for inserting a project_file row. */
public record NewFile(
        int projectId,
        int folderId,
        Integer taskId,
        String name,
        String storageKey,
        String mimeType,
        long sizeBytes,
        Integer copiedFromId,
        int uploadedBy) {
}
