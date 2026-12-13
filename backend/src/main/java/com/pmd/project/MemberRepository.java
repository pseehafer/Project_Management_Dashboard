package com.pmd.project;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads project membership (project_member). Requirement NFR-9: users only see projects they
 * own or are members of, so every filesystem request starts with {@link #findRole}.
 * {@link ProjectService#create} inserts the owner here with role = 'owner', plus any collaborators.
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

    /** Adds the user to the project. Throws DuplicateKeyException if they're already a member. */
    public void insert(int projectId, int userId, ProjectRole role) {
        jdbc.sql("INSERT INTO project_member (project_id, user_id, role) VALUES (:projectId, :userId, :role)")
                .param("projectId", projectId)
                .param("userId", userId)
                .param("role", role.dbValue())
                .update();
    }

    public Optional<String> findProjectName(int projectId) {
        return jdbc.sql("SELECT name FROM project WHERE id = :projectId")
                .param("projectId", projectId)
                .query(String.class)
                .optional();
    }

    /** The project's whole team: the owner first, then everyone else by name. */
    public List<MemberRow> findTeam(int projectId) {
        return jdbc.sql("""
                SELECT pm.user_id, pm.role, pm.joined_at
                FROM project_member pm
                JOIN user u ON u.id = pm.user_id
                WHERE pm.project_id = :projectId
                ORDER BY CASE WHEN pm.role = 'owner' THEN 0 ELSE 1 END, u.name, u.id
                """)
                .param("projectId", projectId)
                .query((rs, row) -> new MemberRow(
                        rs.getInt("user_id"),
                        rs.getString("role"),
                        rs.getObject("joined_at", LocalDateTime.class)))
                .list();
    }

    /**
     * Locks the project's row until the transaction ends, so two adds to the same project run one
     * after the other and the second one counts the first one's new member.
     */
    public void lockProject(int projectId) {
        jdbc.sql("SELECT id FROM project WHERE id = :projectId FOR UPDATE")
                .param("projectId", projectId)
                .query(Integer.class)
                .optional();
    }

    /** Everyone in the project except the owner: what {@link ProjectRules#MAX_COLLABORATORS} limits. */
    public int countNonOwners(int projectId) {
        return jdbc.sql("SELECT COUNT(*) FROM project_member WHERE project_id = :projectId AND role <> 'owner'")
                .param("projectId", projectId)
                .query(Integer.class)
                .single();
    }

    public void updateRole(int projectId, int userId, ProjectRole role) {
        jdbc.sql("UPDATE project_member SET role = :role WHERE project_id = :projectId AND user_id = :userId")
                .param("role", role.dbValue())
                .param("projectId", projectId)
                .param("userId", userId)
                .update();
    }

    /** Takes the user out of the project; every endpoint checks membership, so their access ends here. */
    public void delete(int projectId, int userId) {
        jdbc.sql("DELETE FROM project_member WHERE project_id = :projectId AND user_id = :userId")
                .param("projectId", projectId)
                .param("userId", userId)
                .update();
    }

    /**
     * One row per (other person, project) for every project the user shares with someone, ordered
     * by the other person's name, then the project's name. The same idea as the view v_collaborator.
     *
     * @param otherUserId only rows about this person, or null for everyone
     */
    public List<SharedRow> findSharedRows(int userId, Integer otherUserId) {
        return jdbc.sql("""
                SELECT other.user_id AS other_user_id, p.id AS project_id, p.name AS project_name,
                       other.role AS their_role, me.role AS my_role
                FROM project_member me
                JOIN project_member other ON other.project_id = me.project_id AND other.user_id <> me.user_id
                JOIN project p ON p.id = me.project_id
                JOIN user u ON u.id = other.user_id
                WHERE me.user_id = :userId AND (:otherUserId IS NULL OR other.user_id = :otherUserId)
                ORDER BY u.name, u.id, p.name, p.id
                """)
                .param("userId", userId)
                .param("otherUserId", otherUserId)
                .query((rs, row) -> new SharedRow(
                        rs.getInt("other_user_id"),
                        rs.getInt("project_id"),
                        rs.getString("project_name"),
                        rs.getString("their_role"),
                        "owner".equals(rs.getString("my_role"))))
                .list();
    }

    /** One membership row; the person's name and picture come from the user table. */
    public record MemberRow(int userId, String role, LocalDateTime joinedAt) {
    }

    /** One project the user shares with another person: their role in it, and whether the user owns it. */
    public record SharedRow(int otherUserId, int projectId, String projectName, String theirRole, boolean youOwn) {
    }
}
