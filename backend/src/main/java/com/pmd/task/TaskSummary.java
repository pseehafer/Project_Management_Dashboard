package com.pmd.task;

import java.util.List;

/**
 * One Kanban card, as returned by GET /api/projects/{projectId}/tasks.
 *
 * @param reviewCount how many reviewer decisions it has had (task_review rows)
 * @param moves       the columns its card can be moved to, left to right ({@link TaskRules#movesFrom})
 */
public record TaskSummary(
        int id,
        String name,
        String description,
        String status,
        int position,
        Integer assigneeId,
        String assignee,
        int fileCount,
        int commentCount,
        int reviewCount,
        List<String> moves) {
}
