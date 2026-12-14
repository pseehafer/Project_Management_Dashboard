package com.pmd.project;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.project.MemberViews.AddMemberRequest;
import com.pmd.project.MemberViews.ChangeRoleRequest;
import com.pmd.project.MemberViews.MemberResponse;
import com.pmd.project.MemberViews.MemberView;
import com.pmd.project.MemberViews.MessageResponse;

/** A project's team on the Collaborators page (TC-03, TC-09). */
@RestController
@RequestMapping("/api/projects/{projectId}/members")
public class MemberController {

    private final MemberService members;
    private final CurrentUserProvider currentUser;

    public MemberController(MemberService members, CurrentUserProvider currentUser) {
        this.members = members;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<MemberView> team(@PathVariable int projectId) {
        return members.team(projectId, currentUser.currentUserId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public MemberResponse add(@PathVariable int projectId,
            @RequestBody(required = false) AddMemberRequest request) {
        return members.add(projectId, currentUser.currentUserId(), request);
    }

    @PatchMapping("/{userId}")
    public MemberResponse changeRole(@PathVariable int projectId, @PathVariable int userId,
            @RequestBody(required = false) ChangeRoleRequest request) {
        return members.changeRole(projectId, currentUser.currentUserId(), userId, request);
    }

    /** Removes someone, or leaves the project when it's your own id. */
    @DeleteMapping("/{userId}")
    public MessageResponse remove(@PathVariable int projectId, @PathVariable int userId) {
        return members.remove(projectId, currentUser.currentUserId(), userId);
    }
}
