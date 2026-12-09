package com.pmd.task;

/** One Kanban card, as returned by GET /api/projects/{projectId}/tasks. */
public record TaskSummary(
        int id,
        String name,
        String description,
        String status,
        int position,
        Integer assigneeId,
        String assignee,
        int fileCount,
        int commentCount) {
}
