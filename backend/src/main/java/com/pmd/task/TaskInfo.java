package com.pmd.task;

/**
 * The parts of a task the filesystem needs: which column it is in and who is working on it.
 *
 * @param status one of todo, in_progress, review, done
 */
public record TaskInfo(int id, int projectId, String name, String status, Integer assigneeId, String assigneeUsername) {

    /**
     * Proposal rule: while a task is In Progress, its files are read-only for everyone except
     * the person working on it.
     */
    public boolean isLockedFor(int userId) {
        return TaskRules.IN_PROGRESS.equals(status) && assigneeId != null && !isAssignedTo(userId);
    }

    public boolean isAssignedTo(int userId) {
        return assigneeId != null && assigneeId == userId;
    }
}
