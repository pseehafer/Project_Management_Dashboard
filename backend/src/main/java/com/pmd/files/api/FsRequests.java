package com.pmd.files.api;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** JSON request bodies of the filesystem API. */
public final class FsRequests {

    private FsRequests() {
    }

    public record CreateFolderRequest(@NotNull Integer parentId, @NotBlank String name) {
    }

    /** Leave a field out (null) to keep it unchanged. */
    public record UpdateFolderRequest(String name, Integer parentId) {
    }

    /** Leave a field out (null) to keep it unchanged. */
    public record UpdateFileRequest(String name, Integer folderId) {
    }

    /**
     * "Make my copy".
     *
     * @param folderId where the copy goes (default: next to the original)
     * @param taskId   optionally attach the copy to a task (e.g. the one you just picked up)
     */
    public record CopyFileRequest(Integer folderId, Integer taskId) {
    }

    public record AttachRequest(@NotNull Integer taskId) {
    }
}
