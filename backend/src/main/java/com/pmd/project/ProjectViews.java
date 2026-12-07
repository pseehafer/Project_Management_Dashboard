package com.pmd.project;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/** JSON request and response bodies for the Projects page. */
public final class ProjectViews {

    private ProjectViews() {
    }

    /**
     * The Create Project form (TC-02). Only name is required.
     *
     * @param visibility    "private" (default) or "public"
     * @param dueDate       yyyy-mm-dd, or empty for none
     * @param collaborators people to add straight away (TC-03)
     */
    public record CreateProjectRequest(String name, String description, String visibility, String dueDate,
            List<CollaboratorRequest> collaborators) {
    }

    /** @param role "editor" (default) or "viewer" */
    public record CollaboratorRequest(Integer userId, String role) {
    }

    /**
     * One row of the Projects page.
     *
     * @param role         the signed-in user's role: owner, member or viewer
     * @param rootFolderId the project's top folder in Files, or null if nobody has opened it yet
     */
    public record ProjectView(int id, String name, String description, String visibility, LocalDate dueDate,
            LocalDateTime createdAt, String role, String ownerUsername, int memberCount, Integer rootFolderId) {
    }

    /** Reply to creating a project: a message to show (TC-02) and the new project. */
    public record CreateProjectResponse(String message, ProjectView project) {
    }
}
