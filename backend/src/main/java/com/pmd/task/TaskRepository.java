package com.pmd.task;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Read-only access to tasks. Creating / claiming / moving tasks belongs to the task API
 * (partner's work); the filesystem only needs to read status and assignee.
 */
@Repository
public class TaskRepository {

    private final JdbcClient jdbc;

    public TaskRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<TaskInfo> findById(int taskId) {
        return jdbc.sql("""
                SELECT t.id, t.project_id, t.name, t.status, t.assignee_id, u.username AS assignee_username
                FROM task t
                LEFT JOIN user u ON u.id = t.assignee_id
                WHERE t.id = :taskId
                """)
                .param("taskId", taskId)
                .query((rs, row) -> new TaskInfo(
                        rs.getInt("id"),
                        rs.getInt("project_id"),
                        rs.getString("name"),
                        rs.getString("status"),
                        rs.getObject("assignee_id", Integer.class),
                        rs.getString("assignee_username")))
                .optional();
    }

    /** Every card on the board, column by column (To Do, In Progress, Review, Done), then by position. */
    public List<TaskSummary> findByProject(int projectId) {
        return jdbc.sql("""
                SELECT t.id, t.name, t.description, t.status, t.position, t.assignee_id,
                       u.username AS assignee_username,
                       (SELECT COUNT(*) FROM project_file f WHERE f.task_id = t.id) AS file_count
                FROM task t
                LEFT JOIN user u ON u.id = t.assignee_id
                WHERE t.project_id = :projectId
                ORDER BY CASE t.status
                           WHEN 'todo' THEN 0 WHEN 'in_progress' THEN 1 WHEN 'review' THEN 2 ELSE 3
                         END,
                         t.position, t.id
                """)
                .param("projectId", projectId)
                .query((rs, row) -> new TaskSummary(
                        rs.getInt("id"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("status"),
                        rs.getInt("position"),
                        rs.getObject("assignee_id", Integer.class),
                        rs.getString("assignee_username"),
                        rs.getInt("file_count")))
                .list();
    }
}
