package com.pmd.files;

import org.springframework.stereotype.Component;

import com.pmd.common.ApiException;
import com.pmd.files.model.FileRecord;
import com.pmd.project.MemberRepository;
import com.pmd.project.ProjectRole;
import com.pmd.task.TaskInfo;

/**
 * Every "may this user do that?" decision for the filesystem lives here.
 *
 * <ul>
 * <li>Not a project member: 404 (we don't reveal that the project exists).</li>
 * <li>Viewer: may browse and download; any change gives 403.</li>
 * <li>Member / owner: may change things, except files attached to a task that someone else has
 * In Progress. Those are read-only (423) for everyone but the assignee, as in the proposal.
 * Download and copy stay allowed.</li>
 * </ul>
 */
@Component
public class AccessPolicy {

    /** What kind of operation is being attempted. */
    public enum Action {
        /** Browse, download, export, copy *from*. */
        VIEW,
        /** Create something new: folder, upload, copy *into*. */
        CREATE,
        /** Change an existing file: rename, move, delete, attach / detach. */
        MODIFY
    }

    private final MemberRepository members;

    public AccessPolicy(MemberRepository members) {
        this.members = members;
    }

    /** @return the user's role; throws 404 if they aren't a member. */
    public ProjectRole requireMember(int projectId, int userId) {
        return check(roleOf(projectId, userId), Action.VIEW, null, userId);
    }

    /** Whether the user can change things in the project (an owner or member); throws 404 if they aren't a member. */
    public boolean isWriter(int projectId, int userId) {
        return requireMember(projectId, userId).canWrite();
    }

    public boolean isOwner(int projectId, int userId) {
        return roleOf(projectId, userId) == ProjectRole.OWNER;
    }

    /** @return the user's role; throws 404 / 403 unless they can write in the project. */
    public ProjectRole requireWriter(int projectId, int userId) {
        return check(roleOf(projectId, userId), Action.CREATE, null, userId);
    }

    /** Throws 404 / 403 / 423 unless the user may rename, move, delete, attach or detach this file. */
    public ProjectRole requireCanModify(FileRecord file, int userId) {
        return check(roleOf(file.projectId(), userId), Action.MODIFY, file.task(), userId);
    }

    /** Attaching files to (or detaching them from) a task changes that task, so the lock applies too. */
    public void requireTaskUnlocked(TaskInfo task, int userId) {
        if (task.isLockedFor(userId)) {
            throw lockedError(task);
        }
    }

    /**
     * The rule table itself. Pure function (no database), so it can be unit tested for every
     * role x action x lock combination.
     *
     * @param role         the user's role, or {@code null} if not a member
     * @param attachedTask the task the file is attached to, or {@code null}
     */
    public static ProjectRole check(ProjectRole role, Action action, TaskInfo attachedTask, int userId) {
        if (role == null) {
            throw ApiException.notFound("Not found (or you aren't a member of this project)");
        }
        if (action == Action.VIEW) {
            return role;
        }
        if (!role.canWrite()) {
            throw ApiException.forbidden("You have read-only (viewer) access to this project");
        }
        if (action == Action.MODIFY && attachedTask != null && attachedTask.isLockedFor(userId)) {
            throw lockedError(attachedTask);
        }
        return role;
    }

    /** For the UI: should edit buttons be enabled for this file? */
    public static boolean canEdit(ProjectRole role, FileRecord file, int userId) {
        return role.canWrite() && !file.isLockedFor(userId);
    }

    public static ApiException lockedError(TaskInfo task) {
        return ApiException.locked("Read-only: " + task.assigneeUsername() + " is working on \"" + task.name() + "\"");
    }

    private ProjectRole roleOf(int projectId, int userId) {
        return members.findRole(projectId, userId).orElse(null);
    }
}
