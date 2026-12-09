package com.pmd.comment;

import java.time.LocalDateTime;

/**
 * One row of the comment table, with its author's names.
 *
 * @param userId the author, or null if their account was deleted
 */
public record CommentRecord(int id, int taskId, String body, LocalDateTime createdAt, Integer userId,
        String username, String name) {
}
