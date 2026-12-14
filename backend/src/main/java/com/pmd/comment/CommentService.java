package com.pmd.comment;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.activity.ActivityLogger;
import com.pmd.comment.CommentViews.AddCommentRequest;
import com.pmd.comment.CommentViews.AddCommentResponse;
import com.pmd.comment.CommentViews.CommentThread;
import com.pmd.comment.CommentViews.CommentView;
import com.pmd.comment.CommentViews.DeleteCommentResponse;
import com.pmd.common.ApiException;
import com.pmd.files.AccessPolicy;
import com.pmd.project.ProjectRole;
import com.pmd.task.TaskInfo;
import com.pmd.task.TaskRepository;
import com.pmd.task.TaskRules;

/**
 * Comments on Review tasks (TC-10).
 *
 * <ul>
 * <li>Reading: any project member, viewers included, in any column, so the thread stays as history
 * after the task leaves Review.</li>
 * <li>Adding: owners and members, only while the task is in Review.</li>
 * <li>Deleting: the comment's author, or the project owner, in any column.</li>
 * </ul>
 * Non-members get 404 for everything, as for tasks.
 */
@Service
public class CommentService {

    public static final int MAX_LENGTH = 2000; // comment.body is VARCHAR(2000)

    private final CommentRepository comments;
    private final TaskRepository tasks;
    private final AccessPolicy access;
    private final ActivityLogger activity;

    public CommentService(CommentRepository comments, TaskRepository tasks, AccessPolicy access,
            ActivityLogger activity) {
        this.comments = comments;
        this.tasks = tasks;
        this.access = access;
        this.activity = activity;
    }

    public CommentThread list(int taskId, int userId) {
        TaskInfo task = requireTask(taskId);
        ProjectRole role = access.requireMember(task.projectId(), userId);
        List<CommentView> views = comments.findForTask(taskId).stream()
                .map((c) -> view(c, role, userId))
                .toList();
        return new CommentThread(role.canWrite() && TaskRules.REVIEW.equals(task.status()), views);
    }

    @Transactional
    public AddCommentResponse add(int taskId, int userId, AddCommentRequest request) {
        TaskInfo task = requireTask(taskId);
        ProjectRole role = access.requireWriter(task.projectId(), userId);
        if (!TaskRules.REVIEW.equals(task.status())) {
            throw ApiException.conflict("TASK_NOT_IN_REVIEW", "Comments can only be added while a task is in Review");
        }
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing the comment");
        }
        String body = body(request.body());

        int commentId = comments.insert(taskId, userId, body);
        activity.log(userId, task.projectId(), taskId, "comment_added");
        CommentRecord saved = comments.findById(commentId).orElseThrow();
        return new AddCommentResponse("Comment added", view(saved, role, userId), comments.countForTask(taskId));
    }

    @Transactional
    public DeleteCommentResponse delete(int commentId, int userId) {
        CommentRecord comment = comments.findById(commentId).orElseThrow(CommentService::notFound);
        TaskInfo task = requireTask(comment.taskId());
        ProjectRole role = access.requireMember(task.projectId(), userId);
        if (!canDelete(comment, role, userId)) {
            throw ApiException.forbidden("You can only delete your own comments");
        }
        comments.delete(commentId);
        activity.log(userId, task.projectId(), task.id(), "comment_deleted");
        return new DeleteCommentResponse("Comment deleted", task.id(), comments.countForTask(task.id()));
    }

    /** Trims the comment and checks its length. Line breaks inside it are kept. */
    static String body(String raw) {
        String body = raw == null ? "" : raw.replace("\r\n", "\n").strip();
        if (body.isEmpty()) {
            throw ApiException.badRequest("INVALID_COMMENT", "Write a comment first");
        }
        if (body.length() > MAX_LENGTH) {
            throw ApiException.badRequest("INVALID_COMMENT", "Comments can be at most " + MAX_LENGTH + " characters");
        }
        return body;
    }

    private static boolean canDelete(CommentRecord comment, ProjectRole role, int userId) {
        return role == ProjectRole.OWNER || (comment.userId() != null && comment.userId() == userId);
    }

    private static CommentView view(CommentRecord c, ProjectRole role, int userId) {
        return new CommentView(c.id(), c.body(), c.createdAt(), c.userId(), c.username(), c.name(),
                canDelete(c, role, userId));
    }

    private TaskInfo requireTask(int taskId) {
        return tasks.findById(taskId).orElseThrow(CommentService::notFound);
    }

    private static ApiException notFound() {
        return ApiException.notFound("Not found (or you aren't a member of this project)");
    }
}
