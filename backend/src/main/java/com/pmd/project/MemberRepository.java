package com.pmd.project;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads project membership (project_member). Requirement NFR-9: users only see projects they
 * own or are members of, so every filesystem request starts with {@link #findRole}.
 * Note: the create-project code must also insert the owner here with role = 'owner'.
 */
@Repository
public class MemberRepository {

    private final JdbcClient jdbc;

    public MemberRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The user's role in the project, or empty if they aren't a member. */
    public Optional<ProjectRole> findRole(int projectId, int userId) {
        return jdbc.sql("SELECT role FROM project_member WHERE project_id = :projectId AND user_id = :userId")
                .param("projectId", projectId)
                .param("userId", userId)
                .query(String.class)
                .optional()
                .map(ProjectRole::fromDb);
    }

    /** All projects the user belongs to: the top level of their in-app filesystem. */
    public List<ProjectMembership> findProjectsForUser(int userId) {
        return jdbc.sql("""
                SELECT p.id, p.name, p.description, pm.role
                FROM project_member pm
                JOIN project p ON p.id = pm.project_id
                WHERE pm.user_id = :userId
                ORDER BY p.name, p.id
                """)
                .param("userId", userId)
                .query((rs, row) -> new ProjectMembership(
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getString("description"),
                        ProjectRole.fromDb(rs.getString("role"))))
                .list();
    }

    public Optional<String> findProjectName(int projectId) {
        return jdbc.sql("SELECT name FROM project WHERE id = :projectId")
                .param("projectId", projectId)
                .query(String.class)
                .optional();
    }
}
