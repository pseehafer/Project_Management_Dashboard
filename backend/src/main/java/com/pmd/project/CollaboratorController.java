package com.pmd.project;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.project.MemberViews.CollaboratorView;
import com.pmd.project.MemberViews.ProfileCard;

/** The Collaborators page: people you work with, and anyone's profile card. */
@RestController
@RequestMapping("/api/collaborators")
public class CollaboratorController {

    private final CollaboratorService collaborators;
    private final CurrentUserProvider currentUser;

    public CollaboratorController(CollaboratorService collaborators, CurrentUserProvider currentUser) {
        this.collaborators = collaborators;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<CollaboratorView> mine() {
        return collaborators.collaborators(currentUser.currentUserId());
    }

    @GetMapping("/{userId}")
    public ProfileCard card(@PathVariable int userId) {
        return collaborators.card(currentUser.currentUserId(), userId);
    }
}
