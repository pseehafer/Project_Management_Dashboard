package com.pmd.project;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.Locale;

import com.pmd.common.ApiException;

/**
 * Checks and cleans up what people type into the Create Project form (TC-02). Each method returns
 * the cleaned value or throws a 400 with a message the page can show as-is. Limits match the
 * column sizes in the {@code project} table.
 */
public final class ProjectRules {

    public static final int MAX_NAME_LENGTH = 50;
    public static final int MAX_DESCRIPTION_LENGTH = 500;
    public static final int MAX_COLLABORATORS = 50;

    private ProjectRules() {
    }

    public static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            throw ApiException.badRequest("INVALID_PROJECT_NAME", "Give the project a name");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.badRequest("INVALID_PROJECT_NAME",
                    "Project names can be at most " + MAX_NAME_LENGTH + " characters");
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

    /** @return "private" (the default when left out) or "public" */
    public static String visibility(String raw) {
        String visibility = raw == null || raw.isBlank() ? "private" : raw.strip().toLowerCase(Locale.ROOT);
        if (!visibility.equals("private") && !visibility.equals("public")) {
            throw ApiException.badRequest("INVALID_VISIBILITY", "Visibility must be private or public");
        }
        return visibility;
    }

    /** @param raw a date as yyyy-mm-dd (what an {@code <input type="date">} sends), or empty for none */
    public static LocalDate dueDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException e) {
            throw ApiException.badRequest("INVALID_DUE_DATE", "Enter the due date as a valid date");
        }
    }

    /**
     * A collaborator's access, as the form names it: "editor" (can change things, stored as
     * member) or "viewer" (read-only). The default is editor. Nobody can be made owner here.
     */
    public static ProjectRole collaboratorRole(String raw) {
        String role = raw == null || raw.isBlank() ? "editor" : raw.strip().toLowerCase(Locale.ROOT);
        return switch (role) {
            case "editor", "member" -> ProjectRole.MEMBER;
            case "viewer" -> ProjectRole.VIEWER;
            default -> throw ApiException.badRequest("INVALID_ROLE", "Collaborators can be editors or viewers");
        };
    }
}
