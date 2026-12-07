package com.pmd.project;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.pmd.project.ProjectViews.ProjectView;

/** SQL for the project table (Repository / DAO pattern). Membership rows are in {@link MemberRepository}. */
@Repository
public class ProjectRepository {

    /** A project as one member sees it. Filter on pm.user_id. */
    private static final String SELECT_FOR_MEMBER = """
            SELECT p.id, p.name, p.description, p.visibility, p.due_date, p.created_at, pm.role,
                   o.username AS owner_username,
                   (SELECT COUNT(*) FROM project_member m WHERE m.project_id = p.id) AS member_count,
                   f.id AS root_folder_id
            FROM project_member pm
            JOIN project p ON p.id = pm.project_id
            JOIN user o ON o.id = p.owner_id
            LEFT JOIN folder f ON f.root_project_id = p.id
            WHERE pm.user_id = :userId
            """;

    private static final RowMapper<ProjectView> MAPPER = (rs, row) -> new ProjectView(
            rs.getInt("id"),
            rs.getString("name"),
            rs.getString("description"),
            rs.getString("visibility"),
            rs.getObject("due_date", LocalDate.class),
            rs.getObject("created_at", LocalDateTime.class),
            rs.getString("role"),
            rs.getString("owner_username"),
            rs.getInt("member_count"),
            rs.getObject("root_folder_id", Integer.class));

    private final JdbcClient jdbc;

    public ProjectRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** @return the new project's id. Throws DuplicateKeyException if the owner already uses the name. */
    public int insert(int ownerId, String name, String description, String visibility, LocalDate dueDate) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO project (name, description, visibility, owner_id, due_date)
                VALUES (:name, :description, :visibility, :ownerId, :dueDate)
                """)
                .param("name", name)
                .param("description", description)
                .param("visibility", visibility)
                .param("ownerId", ownerId)
                .param("dueDate", dueDate)
                .update(key, "id");
        return key.getKey().intValue();
    }

    /** Project names are unique per owner (uq_project_owner_name), ignoring case like MySQL does. */
    public boolean nameTakenByOwner(int ownerId, String name) {
        return jdbc.sql("SELECT COUNT(*) FROM project WHERE owner_id = :ownerId AND LOWER(name) = LOWER(:name)")
                .param("ownerId", ownerId)
                .param("name", name)
                .query(Integer.class)
                .single() > 0;
    }

    /** Every project the user belongs to, newest first. */
    public List<ProjectView> findForUser(int userId) {
        return jdbc.sql(SELECT_FOR_MEMBER + "ORDER BY p.created_at DESC, p.id DESC")
                .param("userId", userId)
                .query(MAPPER)
                .list();
    }

    /** One project as the user sees it, or empty if they aren't a member. */
    public Optional<ProjectView> findForUser(int projectId, int userId) {
        return jdbc.sql(SELECT_FOR_MEMBER + "AND p.id = :projectId")
                .param("userId", userId)
                .param("projectId", projectId)
                .query(MAPPER)
                .optional();
    }
}
