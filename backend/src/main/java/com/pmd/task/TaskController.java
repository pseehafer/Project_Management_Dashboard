package com.pmd.task;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.files.AccessPolicy;
import com.pmd.task.TaskViews.CreateTaskRequest;
import com.pmd.task.TaskViews.CreateTaskResponse;

/** The Kanban board's tasks: listing the cards (with file counts and locks) and creating one (TC-04). */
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
}
