package com.pmd.project;

import java.time.LocalDateTime;
import java.util.List;

/** JSON request and response bodies for the Collaborators page. Never includes an email. */
public final class MemberViews {

    private MemberViews() {
    }

    /**
     * One person on a project's team.
     *
     * @param role their role: owner, member or viewer
     * @param you  true for the signed-in user's own row
     */
    public record MemberView(int userId, String name, String username, String avatarUrl, String role,
            LocalDateTime joinedAt, boolean you) {
    }

    /** @param role "editor" (default) or "viewer" */
    public record AddMemberRequest(Integer userId, String role) {
    }

    /** @param role "editor" or "viewer" */
    public record ChangeRoleRequest(String role) {
    }

    /** Reply to adding someone or changing their role: a message to show and their row. */
    public record MemberResponse(String message, MemberView member) {
    }

    public record MessageResponse(String message) {
    }

    /**
     * A project the signed-in user shares with someone.
     *
     * @param role   THEIR role in it: owner, member or viewer
     * @param youOwn true if the signed-in user owns it, so may change their role or remove them
     */
    public record SharedProject(int projectId, String projectName, String role, boolean youOwn) {
    }

    /** Someone who shares at least one project with the signed-in user. */
    public record CollaboratorView(int id, String name, String username, String avatarUrl,
            List<SharedProject> projects) {
    }

    /** What anyone signed in may see about a person: no email. */
    public record ProfileCard(int id, String name, String username, String bio, String company, String avatarUrl,
            List<SharedProject> sharedProjects) {
    }
}
