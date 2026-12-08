package com.pmd.task;

import com.pmd.common.ApiException;

/**
 * Checks and cleans up what people type into the Add Task form (TC-04). Each method returns the
 * cleaned value or throws a 400 with a message the page can show as-is. Limits match the column
 * sizes in the {@code task} table.
 */
public final class TaskRules {

    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_DESCRIPTION_LENGTH = 1000;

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
}
