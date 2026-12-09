package com.pmd.comment;

import java.time.LocalDateTime;
import java.util.List;

/** JSON request and response bodies for comments on Review tasks. */
public final class CommentViews {

    private CommentViews() {
    }

    /** The comment box. */
    public record AddCommentRequest(String body) {
    }

    /**
     * One comment as the task dialog shows it.
     *
     * @param author    the author's username, or null if their account was deleted
     * @param canDelete whether the signed-in user may delete it (its author, or the project owner)
     */
    public record CommentView(int id, String body, LocalDateTime createdAt, Integer authorId, String author,
            String authorName, boolean canDelete) {
    }

    /**
     * A task's comments, oldest first.
     *
     * @param canComment whether the signed-in user may add one now: an owner or member, while the
     *                   task is in Review
     */
    public record CommentThread(boolean canComment, List<CommentView> comments) {
    }

    /** Reply to adding a comment: a message, the new comment, and the task's comment count. */
    public record AddCommentResponse(String message, CommentView comment, int commentCount) {
    }

    /** Reply to deleting a comment: a message and the task's comment count. */
    public record DeleteCommentResponse(String message, int taskId, int commentCount) {
    }
}
