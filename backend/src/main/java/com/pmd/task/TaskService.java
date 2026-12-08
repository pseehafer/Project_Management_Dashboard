package com.pmd.task;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.activity.ActivityLogger;
import com.pmd.common.ApiException;
import com.pmd.files.AccessPolicy;
import com.pmd.task.TaskViews.CreateTaskRequest;

/** Creating tasks on the Kanban board (Req 2, TC-04). */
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

    /**
     * Adds a task to the bottom of the project's To Do column, unassigned. Owners and members only:
     * a viewer gets 403 and a non-member 404, checked before the form so they learn nothing more.
     */
    @Transactional
    public TaskSummary create(int projectId, int userId, CreateTaskRequest request) {
        access.requireWriter(projectId, userId);
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing task details");
        }
        String name = TaskRules.name(request.name());
        String description = TaskRules.description(request.description());

        int position = tasks.nextTodoPosition(projectId);
        int taskId = tasks.insert(projectId, name, description, position, userId);
        activity.log(userId, projectId, taskId, "task_created");
        return tasks.findSummary(taskId).orElseThrow();
    }
}
