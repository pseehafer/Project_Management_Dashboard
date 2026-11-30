package com.pmd.task;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.files.AccessPolicy;

/** Read-only task list so the Kanban board can show real cards (with file counts and locks). */
@RestController
@RequestMapping("/api")
public class TaskController {

    private final TaskRepository tasks;
    private final AccessPolicy access;
    private final CurrentUserProvider currentUser;

    public TaskController(TaskRepository tasks, AccessPolicy access, CurrentUserProvider currentUser) {
        this.tasks = tasks;
        this.access = access;
        this.currentUser = currentUser;
    }

    @GetMapping("/projects/{projectId}/tasks")
    public List<TaskSummary> list(@PathVariable int projectId) {
        access.requireMember(projectId, currentUser.currentUserId());
        return tasks.findByProject(projectId);
    }
}
