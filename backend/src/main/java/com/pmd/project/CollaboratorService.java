package com.pmd.project;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.common.ApiException;
import com.pmd.project.MemberRepository.SharedRow;
import com.pmd.project.MemberViews.CollaboratorView;
import com.pmd.project.MemberViews.ProfileCard;
import com.pmd.project.MemberViews.SharedProject;
import com.pmd.user.AccountViews.ProfileView;
import com.pmd.user.UserRecord;
import com.pmd.user.UserRepository;

/**
 * The Collaborators page's "People you work with" list and profile cards (spec G4). It lives in
 * project, not user, because user may not depend on project (ArchitectureTest). Never shows emails.
 */
@Service
public class CollaboratorService {

    private final MemberRepository members;
    private final UserRepository users;

    public CollaboratorService(MemberRepository members, UserRepository users) {
        this.members = members;
        this.users = users;
    }

    /** Everyone who shares at least one project with the user, by name, each with those projects. */
    @Transactional(readOnly = true)
    public List<CollaboratorView> collaborators(int userId) {
        Map<Integer, List<SharedProject>> byPerson = new LinkedHashMap<>();
        for (SharedRow row : members.findSharedRows(userId, null)) {
            byPerson.computeIfAbsent(row.otherUserId(), id -> new ArrayList<>()).add(shared(row));
        }
        List<CollaboratorView> result = new ArrayList<>();
        byPerson.forEach((id, projects) -> {
            UserRecord user = users.findById(id).orElseThrow();
            result.add(new CollaboratorView(user.id(), user.name(), user.username(),
                    ProfileView.of(user).avatarUrl(), projects));
        });
        return result;
    }

    /** Any signed-in user may see anyone's card; the shared projects are the viewer's own business. */
    @Transactional(readOnly = true)
    public ProfileCard card(int viewerId, int userId) {
        UserRecord user = users.findById(userId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User not found"));
        List<SharedProject> shared = members.findSharedRows(viewerId, userId).stream()
                .map(CollaboratorService::shared)
                .toList();
        return new ProfileCard(user.id(), user.name(), user.username(), user.bio(), user.company(),
                ProfileView.of(user).avatarUrl(), shared);
    }

    private static SharedProject shared(SharedRow row) {
        return new SharedProject(row.projectId(), row.projectName(), row.theirRole(), row.youOwn());
    }
}
