package com.pmd.task;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.activity.ActivityLogger;
import com.pmd.common.ApiException;
import com.pmd.files.AccessPolicy;
import com.pmd.task.TaskRules.Via;
import com.pmd.task.TaskViews.RequestChangesRequest;
import com.pmd.task.TaskViews.ReviewThread;
import com.pmd.task.TaskViews.TaskChangeResponse;

/**
 * Peer Review (Req 13): a task in Review moves to Done only when an owner or member other than its
 * assignee approves it, or goes back to To Do, unassigned, when they request changes with a note.
 * Each decision is kept in task_review, so the task's dialog shows its review history. Viewers get
 * 403 and non-members 404, as for every other task change.
 */
@Service
public class ReviewService {

    static final String OWN_TASK = "Someone else on the project has to review this task: it's assigned to you";

    private final TaskService taskService;
    private final TaskRepository tasks;
    private final TaskReviewRepository reviews;
    private final AccessPolicy access;
    private final ActivityLogger activity;

    public ReviewService(TaskService taskService, TaskRepository tasks, TaskReviewRepository reviews,
            AccessPolicy access, ActivityLogger activity) {
        this.taskService = taskService;
        this.tasks = tasks;
        this.reviews = reviews;
        this.access = access;
        this.activity = activity;
    }

    /** The task's review history, and whether the user may decide on it now. Any member may read it. */
    @Transactional(readOnly = true)
    public ReviewThread list(int taskId, int userId) {
        TaskInfo task = taskService.requireTask(taskId);
        boolean writer = access.isWriter(task.projectId(), userId);
        boolean own = reviewsOwnWork(task, userId);
        boolean canReview = writer && TaskRules.awaitsReview(task.status()) && !own;
        return new ReviewThread(canReview, writer && own ? OWN_TASK : null, reviews.findForTask(taskId));
    }

    /** Approve: the task moves to the bottom of Done and keeps its assignee. */
    @Transactional
    public TaskChangeResponse approve(int taskId, int userId) {
        TaskInfo task = requireReviewer(taskId, userId);
        decide(task, userId, Via.APPROVE, null, "task_approved");
        return taskService.changed("Task approved and moved to Done", task);
    }

    /** Request changes: the note is kept, and the task goes to the bottom of To Do, unassigned. */
    @Transactional
    public TaskChangeResponse requestChanges(int taskId, int userId, RequestChangesRequest request) {
        TaskInfo task = requireReviewer(taskId, userId);
        TaskRules.afterDecision(task.status(), Via.REQUEST_CHANGES); // 409 before complaining about the note
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing the note");
        }
        decide(task, userId, Via.REQUEST_CHANGES, TaskRules.reviewNote(request.note()), "task_rejected");
        return taskService.changed("Changes requested: task moved back to To Do", task);
    }

    /** Records the decision and moves the task where it sends it (409 if the task isn't in Review). */
    private void decide(TaskInfo task, int userId, Via decision, String note, String action) {
        String status = TaskRules.afterDecision(task.status(), decision);
        reviews.insert(task.id(), userId, decision, note);
        activity.log(userId, task.projectId(), task.id(), action);
        taskService.moveCard(task, status, Integer.MAX_VALUE, userId);
    }

    /**
     * The task, if the user may change it (404, 403) and isn't the one working on it (403). Locks it
     * first, so two reviewers deciding at the same moment can't both act on a task in Review.
     */
    private TaskInfo requireReviewer(int taskId, int userId) {
        tasks.lock(taskId);
        TaskInfo task = taskService.requireWritableTask(taskId, userId);
        if (reviewsOwnWork(task, userId)) {
            throw ApiException.forbidden(OWN_TASK);
        }
        return task;
    }

    /** Peer Review: the person a task in Review is assigned to can't review it. */
    private static boolean reviewsOwnWork(TaskInfo task, int userId) {
        return TaskRules.awaitsReview(task.status()) && task.isAssignedTo(userId);
    }
}
