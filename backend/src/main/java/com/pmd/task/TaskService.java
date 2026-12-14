package com.pmd.task;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.activity.ActivityLogger;
import com.pmd.common.ApiException;
import com.pmd.files.AccessPolicy;
import com.pmd.task.TaskViews.BoardResponse;
import com.pmd.task.TaskViews.CreateTaskRequest;
import com.pmd.task.TaskViews.MoveTaskRequest;
import com.pmd.task.TaskViews.TaskChangeResponse;
import com.pmd.task.TaskViews.UpdateTaskRequest;

/**
 * Changing tasks on the Kanban board (Req 2 and 3): creating (TC-04), editing, moving between and
 * within columns, and deleting. Owners and members may do all of it; a viewer gets 403 and a
 * non-member 404, checked before the request body so they learn nothing more. Cards only move the
 * way the Kanban workflow allows ({@link TaskRules#requireMove}), and a move to another column can
 * change who the task is assigned to ({@link TaskRules#assigneeAfterMove}, Req 11). Approving and
 * requesting changes are in {@link ReviewService}.
 */
@Service
public class TaskService {

    private final TaskRepository tasks;
    private final AccessPolicy access;
    private final ActivityLogger activity;

    public TaskService(TaskRepository tasks, AccessPolicy access, ActivityLogger activity) {
        this.tasks = tasks;
        this.access = access;
        this.activity = activity;
    }

    /** Adds a task to the bottom of the project's To Do column, unassigned. */
    @Transactional
    public TaskSummary create(int projectId, int userId, CreateTaskRequest request) {
        access.requireWriter(projectId, userId);
        if (request == null) {
            throw missingDetails();
        }
        String name = TaskRules.name(request.name());
        String description = TaskRules.description(request.description());

        int position = tasks.nextTodoPosition(projectId);
        int taskId = tasks.insert(projectId, name, description, position, userId);
        activity.log(userId, projectId, taskId, "task_created");
        return tasks.findSummary(taskId).orElseThrow();
    }

    /**
     * Saves the Edit dialog: name, description, assignee and column. A new column must be one the
     * card can be moved to ({@link TaskRules#requireMove}); the card goes to its bottom, and the
     * assignee can change ({@link TaskRules#assigneeAfterMove}). Logs task_edited if the name,
     * description or assignee changed, and task_moved if the column did; saving without changes
     * logs nothing.
     */
    @Transactional
    public TaskChangeResponse update(int taskId, int userId, UpdateTaskRequest request) {
        TaskInfo task = requireWritableTask(taskId, userId);
        if (request == null) {
            throw missingDetails();
        }
        String name = TaskRules.name(request.name());
        String description = TaskRules.description(request.description());
        String status = request.status() == null ? task.status() : TaskRules.status(request.status());
        TaskRules.requireMove(task.status(), status);
        Integer assigneeId = TaskRules.assigneeAfterMove(task.status(), status, request.assigneeId(), userId);
        requireAssignee(task, status, assigneeId, userId);

        TaskSummary before = tasks.findSummary(taskId).orElseThrow();
        boolean textChanged = !name.equals(before.name()) || !Objects.equals(description, before.description());
        boolean assigneeChanged = !Objects.equals(assigneeId, task.assigneeId());
        if (textChanged) {
            tasks.update(taskId, name, description);
        }
        if (assigneeChanged) {
            reassign(task, assigneeId);
        }
        if (textChanged || assigneeChanged) {
            activity.log(userId, task.projectId(), taskId, "task_edited");
        }
        if (!status.equals(task.status()) && place(task, status, Integer.MAX_VALUE)) {
            activity.log(userId, task.projectId(), taskId, "task_moved");
        }
        return changed("Task updated successfully", task);
    }

    /**
     * Drag and drop, or "Move to...": puts the card in a column at a position, if the card can be
     * moved there ({@link TaskRules#requireMove}).
     */
    @Transactional
    public TaskChangeResponse move(int taskId, int userId, MoveTaskRequest request) {
        TaskInfo task = requireWritableTask(taskId, userId);
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing where to move the task");
        }
        String status = TaskRules.status(request.status());
        int position = TaskRules.position(request.position());
        TaskRules.requireMove(task.status(), status);

        moveCard(task, status, position, userId);
        return changed("Task moved to " + TaskRules.statusLabel(status), task);
    }

    /**
     * Puts the card in a column at a position, and gives the task to the mover or takes it back as
     * {@link TaskRules#assigneeAfterMove} says (Req 11). Logs task_moved if it moved, then
     * task_claimed or task_released if the assignee changed. The caller has checked the move is allowed.
     */
    void moveCard(TaskInfo task, String status, int position, int userId) {
        Integer assigneeId = TaskRules.assigneeAfterMove(task.status(), status, task.assigneeId(), userId);
        requireAssignee(task, status, assigneeId, userId);

        if (place(task, status, position)) {
            activity.log(userId, task.projectId(), task.id(), "task_moved");
        }
        if (!Objects.equals(assigneeId, task.assigneeId())) {
            reassign(task, assigneeId);
            activity.log(userId, task.projectId(), task.id(), assigneeId == null ? "task_released" : "task_claimed");
        }
    }

    /** Deletes the task. Its files stay in the project, no longer attached to a task. */
    @Transactional
    public BoardResponse delete(int taskId, int userId) {
        TaskInfo task = requireWritableTask(taskId, userId);
        tasks.delete(taskId);
        renumber(tasks.idsInColumn(task.projectId(), task.status()), task.status());
        activity.log(userId, task.projectId(), null, "task_deleted");
        return new BoardResponse("Task deleted", tasks.findByProject(task.projectId()));
    }

    /**
     * Called when someone stops being able to work on the project's tasks (removed, left, or made a
     * viewer). Their unfinished tasks go unassigned to the bottom of To Do, in board order, so an
     * In-Progress task no longer locks its files for everyone else. Their Done tasks stay in Done,
     * unassigned. The caller has already checked who may do this.
     *
     * <p>Call it after deleting their membership or making them a viewer, in a READ_COMMITTED
     * transaction. That change locks their membership row, and {@link #canBeAssigned} reads that row
     * with a lock: an assignment saved at the same moment either waits and is refused, or finished
     * first and is seen here and released.
     */
    @Transactional
    public void releaseMember(int projectId, int userId, int actorId) {
        for (int taskId : tasks.idsAssignedTo(projectId, userId)) {
            TaskInfo task = tasks.findById(taskId).orElseThrow();
            tasks.unassign(taskId);
            place(task, TaskRules.TODO, Integer.MAX_VALUE);
            if (!TaskRules.TODO.equals(task.status())) {
                activity.log(actorId, projectId, taskId, "task_moved");
            }
        }
        tasks.unassignDone(projectId, userId);
    }

    /**
     * Moves the card to {@code position} in the {@code status} column (clamped to the bottom) and
     * renumbers the columns it left and joined, so positions stay 0, 1, 2, ...
     *
     * @return false if the card was already there, in which case nothing is written
     */
    private boolean place(TaskInfo task, String status, int position) {
        List<Integer> column = new ArrayList<>(tasks.idsInColumn(task.projectId(), status));
        int from = column.indexOf(task.id()); // -1 when coming from another column
        column.remove(Integer.valueOf(task.id()));
        int to = Math.min(position, column.size());
        if (to == from) {
            return false;
        }
        column.add(to, task.id());
        renumber(column, status);

        if (!status.equals(task.status())) {
            List<Integer> left = new ArrayList<>(tasks.idsInColumn(task.projectId(), task.status()));
            left.remove(Integer.valueOf(task.id()));
            renumber(left, task.status());
        }
        return true;
    }

    private void renumber(List<Integer> column, String status) {
        for (int i = 0; i < column.size(); i++) {
            tasks.place(column.get(i), status, i);
        }
    }

    /**
     * Owners and members can be assigned. Reads with a lock, so an assignment can't slip past a
     * removal or a change to viewer that is happening at the same moment (see releaseMember).
     */
    private boolean canBeAssigned(int projectId, int userId) {
        return tasks.lockRole(projectId, userId).filter(role -> !role.equals("viewer")).isPresent();
    }

    /**
     * Checks the user may leave the task in {@code status}, assigned to {@code assigneeId}: 403 if it
     * takes someone else's work in progress and the user isn't the owner
     * ({@link TaskRules#takesSomeonesWork}), 409 if it breaks {@link TaskRules#requireReviewAssignee},
     * and 400 unless a new assignee can work on the project's tasks (keeping the current one is always fine).
     */
    private void requireAssignee(TaskInfo task, String status, Integer assigneeId, int userId) {
        if (TaskRules.takesSomeonesWork(task, status, assigneeId, userId) && !access.isOwner(task.projectId(), userId)) {
            throw ApiException.forbidden(task.assigneeUsername() + " is working on \"" + task.name()
                    + "\": only they or the project owner can move it out of In Progress or reassign it");
        }
        TaskRules.requireReviewAssignee(task.status(), status, task.assigneeId(), assigneeId);
        if (assigneeId != null && !assigneeId.equals(task.assigneeId()) && !canBeAssigned(task.projectId(), assigneeId)) {
            throw ApiException.badRequest("INVALID_ASSIGNEE",
                    "Only the project's owner and members can be assigned tasks");
        }
    }

    /**
     * Saves the new assignee, unless the assignee changed since the task was read, for example when
     * two people start the same card at once: then 409, and nothing of this request is kept.
     */
    private void reassign(TaskInfo task, Integer assigneeId) {
        if (!tasks.reassign(task.id(), task.assigneeId(), assigneeId)) {
            throw ApiException.conflict("TASK_CHANGED",
                    "Someone else changed this task at the same moment. Check the board and try again");
        }
    }

    /** The task, if the user may change it: 404 if it doesn't exist or they aren't a member, 403 for a viewer. */
    TaskInfo requireWritableTask(int taskId, int userId) {
        TaskInfo task = requireTask(taskId);
        access.requireWriter(task.projectId(), userId);
        return task;
    }

    /** The task, or 404. The caller still checks the user is a member, which answers 404 too. */
    TaskInfo requireTask(int taskId) {
        return tasks.findById(taskId)
                .orElseThrow(() -> ApiException.notFound("Not found (or you aren't a member of this project)"));
    }

    /** A reply with the task as it is now and the whole board. */
    TaskChangeResponse changed(String message, TaskInfo task) {
        return new TaskChangeResponse(message, tasks.findSummary(task.id()).orElseThrow(),
                tasks.findByProject(task.projectId()));
    }

    private static ApiException missingDetails() {
        return ApiException.badRequest("INVALID_REQUEST", "Missing task details");
    }
}
