package com.pmd.task;

import java.time.LocalDateTime;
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
     * The Edit Task dialog, which sends every field. A null assigneeId means nobody is assigned,
     * except that a task moving to In Progress then goes to whoever saved it, and one moving to
     * To Do is always unassigned (Req 11). A null status keeps the task in its column; a new status
     * puts it at the bottom of that column.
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

    /** The task dialog's Request changes form. */
    public record RequestChangesRequest(String note) {
    }

    /**
     * One reviewer decision, as the task dialog's review history shows it.
     *
     * @param decision approve or request_changes
     * @param note     what needs to change, or null for an approval
     * @param reviewer the reviewer's username, or null if their account was deleted
     */
    public record ReviewView(String decision, String note, LocalDateTime createdAt, String reviewer,
            String reviewerName) {
    }

    /**
     * A task's reviewer decisions, oldest first.
     *
     * @param canReview  whether the signed-in user may approve it or request changes now (Peer Review)
     * @param reviewNote why an owner or member can't, for the task's assignee while it is in Review; else null
     */
    public record ReviewThread(boolean canReview, String reviewNote, List<ReviewView> reviews) {
    }
}
