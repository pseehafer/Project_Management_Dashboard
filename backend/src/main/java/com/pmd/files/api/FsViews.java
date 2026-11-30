package com.pmd.files.api;

import java.time.LocalDateTime;
import java.util.List;

/** JSON response shapes of the filesystem API. */
public final class FsViews {

    private FsViews() {
    }

    /** A top-level folder of the user's filesystem: one per project they belong to. */
    public record ProjectRootView(int projectId, String name, String description, String role, int rootFolderId) {
    }

    /** One step of the breadcrumb (Capstone / Docs / Specs). */
    public record Crumb(int id, String name) {
    }

    public record FolderItem(int id, Integer parentId, String name, LocalDateTime createdAt, LocalDateTime updatedAt) {
    }

    /** The Kanban task a file is attached to. */
    public record TaskRef(int id, String name, String status, String assignee) {
    }

    /**
     * @param folderPath where the file lives, e.g. /Capstone/Docs
     * @param locked     true when the attached task is In Progress for someone else
     * @param lockedBy   that someone's username
     * @param canEdit    false for viewers and locked files: the UI greys out edit actions
     */
    public record FileView(
            int id,
            int projectId,
            int folderId,
            String name,
            String folderPath,
            long sizeBytes,
            String mimeType,
            String uploadedBy,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            Integer copiedFromId,
            TaskRef task,
            boolean locked,
            String lockedBy,
            boolean canEdit) {
    }

    /** Everything the file browser needs to show one folder. */
    public record FolderView(
            int id,
            int projectId,
            String projectName,
            Integer parentId,
            String name,
            String path,
            List<Crumb> breadcrumb,
            String role,
            boolean canWrite,
            List<FolderItem> folders,
            List<FileView> files) {
    }

    /** Folders-only tree with totals (sidebar and "Move to..." picker). */
    public record TreeNodeView(int id, String name, int fileCount, long totalSize, List<TreeNodeView> folders) {
    }

    /** @param messages one "File Uploaded to /Capstone/Docs/report.pdf" per file (TC-07) */
    public record UploadResult(List<FileView> files, List<String> messages) {
    }
}
