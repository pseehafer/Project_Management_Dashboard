package com.pmd.task;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.task.TaskViews.RequestChangesRequest;
import com.pmd.task.TaskViews.ReviewThread;
import com.pmd.task.TaskViews.TaskChangeResponse;

/** Approving a task in Review or sending it back, from the Kanban board's task dialog (Req 13). */
@RestController
@RequestMapping("/api")
public class ReviewController {

    private final ReviewService reviewService;
    private final CurrentUserProvider currentUser;

    public ReviewController(ReviewService reviewService, CurrentUserProvider currentUser) {
        this.reviewService = reviewService;
        this.currentUser = currentUser;
    }

    @GetMapping("/tasks/{taskId}/reviews")
    public ReviewThread list(@PathVariable int taskId) {
        return reviewService.list(taskId, currentUser.currentUserId());
    }

    @PostMapping("/tasks/{taskId}/approve")
    public TaskChangeResponse approve(@PathVariable int taskId) {
        return reviewService.approve(taskId, currentUser.currentUserId());
    }

    @PostMapping("/tasks/{taskId}/request-changes")
    public TaskChangeResponse requestChanges(@PathVariable int taskId,
            @RequestBody(required = false) RequestChangesRequest request) {
        return reviewService.requestChanges(taskId, currentUser.currentUserId(), request);
    }
}
