package com.pmd.task;

import java.util.List;

/** JSON request and response bodies for the Kanban board's tasks. */
public final class TaskViews {

    private TaskViews() {
    }

    /** The Add Task form (TC-04). Only name is required. */
    public record CreateTaskRequest(String name, String description) {
    }

    /** Reply to creating a task: a message to show (TC-04) and the new card. */
    public record CreateTaskResponse(String message, TaskSummary task) {
    }

    /**
     * The Edit Task dialog, which sends every field. A null assigneeId means nobody is assigned.
     * A null status keeps the task in its column; a new status puts it at the bottom of that column.
     */
    public record UpdateTaskRequest(String name, String description, String status, Integer assigneeId) {
    }

    /**
     * Dragging a card, or "Move to...". position is where the card ends up in the column, counted
     * from 0 among the other cards there; null or past the end means the bottom.
     */
    public record MoveTaskRequest(String status, Integer position) {
    }

    /** Reply to editing or moving a task: a message, the changed card, and the whole board in order. */
    public record TaskChangeResponse(String message, TaskSummary task, List<TaskSummary> board) {
    }

    /** Reply to deleting a task: a message and the board without it. */
    public record BoardResponse(String message, List<TaskSummary> board) {
    }

    /** Someone a task can be assigned to: a project owner or member (viewers can't work on tasks). */
    public record Assignee(int id, String username, String name) {
    }
}
