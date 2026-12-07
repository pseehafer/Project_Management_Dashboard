package com.pmd.project;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.project.ProjectViews.CreateProjectRequest;
import com.pmd.project.ProjectViews.CreateProjectResponse;
import com.pmd.project.ProjectViews.ProjectView;

/** The Projects page: the signed-in user's projects, and creating a new one (TC-02, TC-03). */
@RestController
@RequestMapping("/api/projects")
public class ProjectController {

    private final ProjectService projects;
    private final CurrentUserProvider currentUser;

    public ProjectController(ProjectService projects, CurrentUserProvider currentUser) {
        this.projects = projects;
        this.currentUser = currentUser;
    }

    @GetMapping
    public List<ProjectView> myProjects() {
        return projects.listMine(currentUser.currentUserId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public CreateProjectResponse create(@RequestBody(required = false) CreateProjectRequest request) {
        ProjectView project = projects.create(currentUser.currentUserId(), request);
        return new CreateProjectResponse("Project created successfully", project);
    }
}
