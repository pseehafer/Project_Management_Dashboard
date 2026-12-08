package com.pmd.task;

/** JSON request and response bodies for creating a task. */
public final class TaskViews {

    private TaskViews() {
    }

    /** The Add Task form (TC-04). Only name is required. */
    public record CreateTaskRequest(String name, String description) {
    }

    /** Reply to creating a task: a message to show (TC-04) and the new card. */
    public record CreateTaskResponse(String message, TaskSummary task) {
    }
}
