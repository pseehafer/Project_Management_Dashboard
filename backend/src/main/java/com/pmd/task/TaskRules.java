package com.pmd.task;

import java.util.List;

import com.pmd.common.ApiException;

/**
 * Checks and cleans up what people type into the Add Task and Edit Task forms. Each method returns the
 * cleaned value or throws a 400 with a message the page can show as-is. Limits match the column
 * sizes in the {@code task} table.
 */
public final class TaskRules {

    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_DESCRIPTION_LENGTH = 1000;

    /** The board's columns, left to right, as stored in task.status. */
    public static final List<String> STATUSES = List.of("todo", "in_progress", "review", "done");

    private TaskRules() {
    }

    public static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            throw ApiException.badRequest("INVALID_TASK_NAME", "Give the task a name");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.badRequest("INVALID_TASK_NAME",
                    "Task names can be at most " + MAX_NAME_LENGTH + " characters");
        }
        return name;
    }

    /** @return the description, or null when it was left empty */
    public static String description(String raw) {
        String description = raw == null ? "" : raw.strip();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw ApiException.badRequest("INVALID_DESCRIPTION",
                    "Descriptions can be at most " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return description.isEmpty() ? null : description;
    }

    /** @return the status, if it is one of the board's columns */
    public static String status(String raw) {
        if (raw == null || !STATUSES.contains(raw)) {
            throw ApiException.badRequest("INVALID_STATUS", "Choose To Do, In Progress, Review or Done");
        }
        return raw;
    }

    /** @return where in the column the card goes: null means the bottom */
    public static int position(Integer raw) {
        if (raw == null) {
            return Integer.MAX_VALUE;
        }
        if (raw < 0) {
            throw ApiException.badRequest("INVALID_POSITION", "Position can't be negative");
        }
        return raw;
    }

    /** The column's title on the board, for messages. */
    public static String statusLabel(String status) {
        return switch (status) {
            case "todo" -> "To Do";
            case "in_progress" -> "In Progress";
            case "review" -> "Review";
            default -> "Done";
        };
    }
}
