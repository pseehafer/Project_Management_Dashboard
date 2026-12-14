package com.pmd.project;

import java.util.List;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.activity.ActivityLogger;
import com.pmd.common.ApiException;
import com.pmd.project.MemberRepository.MemberRow;
import com.pmd.project.MemberViews.AddMemberRequest;
import com.pmd.project.MemberViews.ChangeRoleRequest;
import com.pmd.project.MemberViews.MemberResponse;
import com.pmd.project.MemberViews.MemberView;
import com.pmd.project.MemberViews.MessageResponse;
import com.pmd.task.TaskService;
import com.pmd.user.AccountViews.ProfileView;
import com.pmd.user.UserRecord;
import com.pmd.user.UserRepository;

/**
 * The Collaborators page (TC-03, TC-09): a project's team, the owner adding, re-roling and removing
 * people, and members leaving. Any member may see the team; only the owner may change it. A non-member gets 404 and a member
 * without the right 403, checked before the request body so they learn nothing more.
 */
@Service
public class MemberService {

    private final MemberRepository members;
    private final UserRepository users;
    private final TaskService tasks;
    private final ActivityLogger activity;

    public MemberService(MemberRepository members, UserRepository users, TaskService tasks,
            ActivityLogger activity) {
        this.members = members;
        this.users = users;
        this.tasks = tasks;
        this.activity = activity;
    }

    @Transactional(readOnly = true)
    public List<MemberView> team(int projectId, int userId) {
        requireMember(projectId, userId);
        return members.findTeam(projectId).stream().map(row -> view(row, userId)).toList();
    }

    /**
     * Adds a person to the project as an editor (the default) or a viewer. There is no accept step.
     * Adds to one project run one at a time (lockProject), and READ_COMMITTED makes the count see
     * the add that finished just before, so the cap holds even for two adds at the same moment.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MemberResponse add(int projectId, int ownerId, AddMemberRequest request) {
        requireOwner(projectId, ownerId);
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing who to add");
        }
        UserRecord user = request.userId() == null ? null : users.findById(request.userId()).orElse(null);
        if (user == null) {
            throw ApiException.badRequest("COLLABORATOR_NOT_FOUND", "Collaborator not found");
        }
        if (user.id() == ownerId) {
            throw ApiException.badRequest("INVALID_COLLABORATOR",
                    "You're the owner already; you don't need to add yourself");
        }
        ProjectRole role = ProjectRules.collaboratorRole(request.role());
        String project = members.findProjectName(projectId).orElseThrow();
        members.lockProject(projectId);
        if (members.findRole(projectId, user.id()).isPresent()) {
            throw alreadyMember(user, project);
        }
        if (members.countNonOwners(projectId) >= ProjectRules.MAX_COLLABORATORS) {
            throw ApiException.badRequest("TOO_MANY_COLLABORATORS",
                    "A project can have at most " + ProjectRules.MAX_COLLABORATORS + " collaborators");
        }
        try {
            members.insert(projectId, user.id(), role);
        } catch (DuplicateKeyException race) {
            throw alreadyMember(user, project); // a double-click, or the owner in another tab
        }
        activity.log(ownerId, projectId, null, "member_added");
        return new MemberResponse(user.name() + " added to " + project + " as " + label(role),
                member(projectId, user.id(), ownerId));
    }

    /**
     * Makes a collaborator an editor or a viewer. Asking for the role they already have changes and
     * logs nothing. Becoming a viewer releases their tasks, because viewers can't be assignees.
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MemberResponse changeRole(int projectId, int ownerId, int userId, ChangeRoleRequest request) {
        requireOwner(projectId, ownerId);
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing the new role");
        }
        // Unlike adding, there is no default: a role change has to say which role.
        if (request.role() == null || request.role().isBlank()) {
            throw ApiException.badRequest("INVALID_ROLE", "Collaborators can be editors or viewers");
        }
        ProjectRole role = ProjectRules.collaboratorRole(request.role());
        ProjectRole current = requireTarget(projectId, userId);
        if (current == ProjectRole.OWNER) {
            throw ApiException.badRequest("CANNOT_CHANGE_OWNER", "The owner's role can't be changed");
        }
        String who = users.findById(userId).orElseThrow().name();
        String project = members.findProjectName(projectId).orElseThrow();
        if (role == current) {
            return new MemberResponse(who + " is already " + article(role) + " on " + project,
                    member(projectId, userId, ownerId));
        }
        members.updateRole(projectId, userId, role); // first: see releaseMember
        if (role == ProjectRole.VIEWER) {
            tasks.releaseMember(projectId, userId, ownerId);
        }
        activity.log(ownerId, projectId, null, "member_role_changed");
        return new MemberResponse(who + " is now " + article(role) + " on " + project,
                member(projectId, userId, ownerId));
    }

    /**
     * Removes someone from the project (the owner only), or leaves it (when {@code actorId} is
     * {@code userId}; anyone but the owner). Their tasks are released (spec §5.4).
     */
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public MessageResponse remove(int projectId, int actorId, int userId) {
        ProjectRole actorRole = requireMember(projectId, actorId);
        String project = members.findProjectName(projectId).orElseThrow();
        if (actorId == userId) {
            if (actorRole == ProjectRole.OWNER) {
                throw ApiException.conflict("OWNER_CANNOT_LEAVE", "Owners can't leave their own project");
            }
            members.delete(projectId, userId); // first: see releaseMember
            tasks.releaseMember(projectId, userId, actorId);
            activity.log(actorId, projectId, null, "member_left");
            return new MessageResponse("You left " + project);
        }
        requireOwner(projectId, actorId);
        requireTarget(projectId, userId);
        String who = users.findById(userId).orElseThrow().name();
        members.delete(projectId, userId); // first: see releaseMember
        tasks.releaseMember(projectId, userId, actorId);
        activity.log(actorId, projectId, null, "member_removed");
        return new MessageResponse(who + " removed from " + project);
    }

    /** The target's role, or 404 MEMBER_NOT_FOUND if they aren't in the project (maybe they just left). */
    private ProjectRole requireTarget(int projectId, int userId) {
        return members.findRole(projectId, userId).orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND,
                "MEMBER_NOT_FOUND", "That person isn't in this project"));
    }

    /** The user's role: 404 if they aren't a member, so a stranger can't tell whether the project exists. */
    private ProjectRole requireMember(int projectId, int userId) {
        return members.findRole(projectId, userId)
                .orElseThrow(() -> ApiException.notFound("Not found (or you aren't a member of this project)"));
    }

    /** 404 for a non-member, 403 for a member who isn't the owner. */
    private ProjectRole requireOwner(int projectId, int userId) {
        ProjectRole role = requireMember(projectId, userId);
        if (role != ProjectRole.OWNER) {
            throw ApiException.forbidden("Only the project's owner can manage collaborators");
        }
        return role;
    }

    private MemberView member(int projectId, int userId, int viewerId) {
        return members.findTeam(projectId).stream()
                .filter(row -> row.userId() == userId)
                .map(row -> view(row, viewerId))
                .findFirst().orElseThrow();
    }

    private MemberView view(MemberRow row, int viewerId) {
        UserRecord user = users.findById(row.userId()).orElseThrow();
        return new MemberView(user.id(), user.name(), user.username(), ProfileView.of(user).avatarUrl(), row.role(),
                row.joinedAt(), user.id() == viewerId);
    }

    /** The role as the page names it: Owner, Editor or Viewer. */
    static String label(ProjectRole role) {
        return switch (role) {
            case OWNER -> "Owner";
            case MEMBER -> "Editor";
            case VIEWER -> "Viewer";
        };
    }

    /** "an Editor" or "a Viewer". */
    private static String article(ProjectRole role) {
        return (role == ProjectRole.MEMBER ? "an " : "a ") + label(role);
    }

    private static ApiException alreadyMember(UserRecord user, String project) {
        return ApiException.conflict("ALREADY_MEMBER", user.name() + " is already in " + project);
    }
}
