package com.pmd.task;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.files.AccessPolicy;
import com.pmd.task.TaskViews.Assignee;
import com.pmd.task.TaskViews.BoardResponse;
import com.pmd.task.TaskViews.CreateTaskRequest;
import com.pmd.task.TaskViews.CreateTaskResponse;
import com.pmd.task.TaskViews.MoveTaskRequest;
import com.pmd.task.TaskViews.TaskChangeResponse;
import com.pmd.task.TaskViews.UpdateTaskRequest;

/**
 * The Kanban board's tasks: listing the cards (with file counts and locks), creating one (TC-04),
 * editing, moving and deleting them, and who they can be assigned to.
 */
@RestController
@RequestMapping("/api")
public class TaskController {

    private final TaskRepository tasks;
    private final TaskService taskService;
    private final AccessPolicy access;
    private final CurrentUserProvider currentUser;

    public TaskController(TaskRepository tasks, TaskService taskService, AccessPolicy access,
            CurrentUserProvider currentUser) {
        this.tasks = tasks;
        this.taskService = taskService;
        this.access = access;
        this.currentUser = currentUser;
    }

    @GetMapping("/projects/{projectId}/tasks")
    public List<TaskSummary> list(@PathVariable int projectId) {
        access.requireMember(projectId, currentUser.currentUserId());
        return tasks.findByProject(projectId);
    }

    @PostMapping("/projects/{projectId}/tasks")
    @ResponseStatus(HttpStatus.CREATED)
    public CreateTaskResponse create(@PathVariable int projectId,
            @RequestBody(required = false) CreateTaskRequest request) {
        TaskSummary task = taskService.create(projectId, currentUser.currentUserId(), request);
        return new CreateTaskResponse("Task created successfully", task);
    }

    /** The Edit dialog's assignee list: the project's owners and members. */
    @GetMapping("/projects/{projectId}/assignees")
    public List<Assignee> assignees(@PathVariable int projectId) {
        access.requireMember(projectId, currentUser.currentUserId());
        return tasks.findAssignees(projectId);
    }

    @PutMapping("/tasks/{taskId}")
    public TaskChangeResponse update(@PathVariable int taskId,
            @RequestBody(required = false) UpdateTaskRequest request) {
        return taskService.update(taskId, currentUser.currentUserId(), request);
    }

    @PostMapping("/tasks/{taskId}/move")
    public TaskChangeResponse move(@PathVariable int taskId,
            @RequestBody(required = false) MoveTaskRequest request) {
        return taskService.move(taskId, currentUser.currentUserId(), request);
    }

    @DeleteMapping("/tasks/{taskId}")
    public BoardResponse delete(@PathVariable int taskId) {
        return taskService.delete(taskId, currentUser.currentUserId());
    }
}
