package com.pmd.comment;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.comment.CommentViews.AddCommentRequest;
import com.pmd.comment.CommentViews.AddCommentResponse;
import com.pmd.comment.CommentViews.CommentThread;
import com.pmd.comment.CommentViews.DeleteCommentResponse;

/** Comments on Review tasks, shown in the Kanban board's task dialog (TC-10). */
@RestController
@RequestMapping("/api")
public class CommentController {

    private final CommentService commentService;
    private final CurrentUserProvider currentUser;

    public CommentController(CommentService commentService, CurrentUserProvider currentUser) {
        this.commentService = commentService;
        this.currentUser = currentUser;
    }

    @GetMapping("/tasks/{taskId}/comments")
    public CommentThread list(@PathVariable int taskId) {
        return commentService.list(taskId, currentUser.currentUserId());
    }

    @PostMapping("/tasks/{taskId}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public AddCommentResponse add(@PathVariable int taskId, @RequestBody(required = false) AddCommentRequest request) {
        return commentService.add(taskId, currentUser.currentUserId(), request);
    }

    @DeleteMapping("/comments/{commentId}")
    public DeleteCommentResponse delete(@PathVariable int commentId) {
        return commentService.delete(commentId, currentUser.currentUserId());
    }
}
