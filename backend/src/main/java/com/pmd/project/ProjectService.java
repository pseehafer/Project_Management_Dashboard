package com.pmd.project;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.activity.ActivityLogger;
import com.pmd.common.ApiException;
import com.pmd.files.FolderRepository;
import com.pmd.project.ProjectViews.CollaboratorRequest;
import com.pmd.project.ProjectViews.CreateProjectRequest;
import com.pmd.project.ProjectViews.ProjectView;
import com.pmd.user.UserRepository;

/** The Projects page: listing the user's projects and creating new ones (TC-02, TC-03). */
@Service
public class ProjectService {

    private final ProjectRepository projects;
    private final MemberRepository members;
    private final FolderRepository folders;
    private final UserRepository users;
    private final ActivityLogger activity;

    public ProjectService(ProjectRepository projects, MemberRepository members, FolderRepository folders,
            UserRepository users, ActivityLogger activity) {
        this.projects = projects;
        this.members = members;
        this.folders = folders;
        this.users = users;
        this.activity = activity;
    }

    @Transactional(readOnly = true)
    public List<ProjectView> listMine(int userId) {
        return projects.findForUser(userId);
    }

    /**
     * Creates the project with the user as owner, adds the collaborators, and makes the project's
     * root folder so Files works straight away. Everything is checked before anything is saved,
     * and it all happens in one transaction: a failure leaves no half-made project behind.
     */
    @Transactional
    public ProjectView create(int ownerId, CreateProjectRequest request) {
        if (request == null) {
            throw ApiException.badRequest("INVALID_REQUEST", "Missing project details");
        }
        String name = ProjectRules.name(request.name());
        String description = ProjectRules.description(request.description());
        String visibility = ProjectRules.visibility(request.visibility());
        LocalDate dueDate = ProjectRules.dueDate(request.dueDate());
        Map<Integer, ProjectRole> collaborators = collaborators(ownerId, request.collaborators());

        if (projects.nameTakenByOwner(ownerId, name)) {
            throw nameTaken(name);
        }
        int projectId;
        try {
            projectId = projects.insert(ownerId, name, description, visibility, dueDate);
        } catch (DuplicateKeyException race) {
            throw nameTaken(name); // the same owner created a project with this name a moment ago
        }
        members.insert(projectId, ownerId, ProjectRole.OWNER);
        folders.insertRoot(projectId, name);
        activity.log(ownerId, projectId, null, "project_created");

        collaborators.forEach((userId, role) -> {
            members.insert(projectId, userId, role);
            activity.log(ownerId, projectId, null, "member_added");
        });
        return projects.findForUser(projectId, ownerId).orElseThrow();
    }

    /**
     * Checks the collaborator list: every entry names an existing user other than the owner, with
     * a valid role. If someone is listed twice, the last entry wins.
     *
     * @return user id to role, in the order given
     */
    private Map<Integer, ProjectRole> collaborators(int ownerId, List<CollaboratorRequest> requested) {
        Map<Integer, ProjectRole> result = new LinkedHashMap<>();
        if (requested == null) {
            return result;
        }
        for (CollaboratorRequest collaborator : requested) {
            if (collaborator == null || collaborator.userId() == null) {
                throw ApiException.badRequest("COLLABORATOR_NOT_FOUND", "Collaborator not found");
            }
            int userId = collaborator.userId();
            if (userId == ownerId) {
                throw ApiException.badRequest("INVALID_COLLABORATOR",
                        "You're the owner already; you don't need to add yourself");
            }
            ProjectRole role = ProjectRules.collaboratorRole(collaborator.role());
            result.put(userId, role);
        }
        if (result.size() > ProjectRules.MAX_COLLABORATORS) {
            throw ApiException.badRequest("TOO_MANY_COLLABORATORS",
                    "A new project can have at most " + ProjectRules.MAX_COLLABORATORS + " collaborators");
        }
        for (int userId : result.keySet()) {
            if (users.findById(userId).isEmpty()) {
                throw ApiException.badRequest("COLLABORATOR_NOT_FOUND", "Collaborator not found");
            }
        }
        return result;
    }

    private static ApiException nameTaken(String name) {
        return ApiException.conflict("PROJECT_NAME_TAKEN", "You already have a project named \"" + name + "\"");
    }
}
