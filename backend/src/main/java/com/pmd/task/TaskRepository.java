package com.pmd.task;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.pmd.task.TaskViews.Assignee;

/** SQL for the task table: reading cards for the board and the filesystem, and changing tasks. */
@Repository
public class TaskRepository {

    /** One Kanban card. Add a WHERE clause. */
    private static final String SELECT_SUMMARY = """
            SELECT t.id, t.name, t.description, t.status, t.position, t.assignee_id,
                   u.username AS assignee_username,
                   (SELECT COUNT(*) FROM project_file f WHERE f.task_id = t.id) AS file_count,
                   (SELECT COUNT(*) FROM comment c WHERE c.task_id = t.id) AS comment_count,
                   (SELECT COUNT(*) FROM task_review r WHERE r.task_id = t.id) AS review_count
            FROM task t
            LEFT JOIN user u ON u.id = t.assignee_id
            """;

    private static final RowMapper<TaskSummary> SUMMARY_MAPPER = (rs, row) -> new TaskSummary(
            rs.getInt("id"),
            rs.getString("name"),
            rs.getString("description"),
            rs.getString("status"),
            rs.getInt("position"),
            rs.getObject("assignee_id", Integer.class),
            rs.getString("assignee_username"),
            rs.getInt("file_count"),
            rs.getInt("comment_count"),
            rs.getInt("review_count"),
            TaskRules.movesFrom(rs.getString("status")));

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

    /**
     * Locks the task's row until the transaction ends, so decisions on one task run one after the
     * other. Call it before reading the task. Does nothing if the task doesn't exist.
     */
    public void lock(int taskId) {
        jdbc.sql("SELECT id FROM task WHERE id = :taskId FOR UPDATE")
                .param("taskId", taskId)
                .query(Integer.class)
                .optional();
    }

    /** Every card on the board, column by column (To Do, In Progress, Review, Done), then by position. */
    public List<TaskSummary> findByProject(int projectId) {
        return jdbc.sql(SELECT_SUMMARY + """
                WHERE t.project_id = :projectId
                ORDER BY CASE t.status
                           WHEN 'todo' THEN 0 WHEN 'in_progress' THEN 1 WHEN 'review' THEN 2 ELSE 3
                         END,
                         t.position, t.id
                """)
                .param("projectId", projectId)
                .query(SUMMARY_MAPPER)
                .list();
    }

    /** One card, as {@link #findByProject} shows it. */
    public Optional<TaskSummary> findSummary(int taskId) {
        return jdbc.sql(SELECT_SUMMARY + "WHERE t.id = :taskId")
                .param("taskId", taskId)
                .query(SUMMARY_MAPPER)
                .optional();
    }

    /** Where a new To Do card goes: after the last one, or 0 if the column is empty. */
    public int nextTodoPosition(int projectId) {
        return jdbc.sql("""
                SELECT COALESCE(MAX(position) + 1, 0) FROM task
                WHERE project_id = :projectId AND status = 'todo'
                """)
                .param("projectId", projectId)
                .query(Integer.class)
                .single();
    }

    /** Adds an unassigned To Do task. @return the new task's id */
    public int insert(int projectId, String name, String description, int position, int createdBy) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO task (project_id, name, description, status, position, assignee_id, created_by)
                VALUES (:projectId, :name, :description, 'todo', :position, NULL, :createdBy)
                """)
                .param("projectId", projectId)
                .param("name", name)
                .param("description", description)
                .param("position", position)
                .param("createdBy", createdBy)
                .update(key, "id");
        return key.getKey().intValue();
    }

    /** The ids of the cards in one column, top to bottom. */
    public List<Integer> idsInColumn(int projectId, String status) {
        return jdbc.sql("""
                SELECT id FROM task
                WHERE project_id = :projectId AND status = :status
                ORDER BY position, id
                """)
                .param("projectId", projectId)
                .param("status", status)
                .query(Integer.class)
                .list();
    }

    /** Puts the task in a column at a position. */
    public void place(int taskId, String status, int position) {
        jdbc.sql("UPDATE task SET status = :status, position = :position WHERE id = :taskId")
                .param("status", status)
                .param("position", position)
                .param("taskId", taskId)
                .update();
    }

    public void update(int taskId, String name, String description) {
        jdbc.sql("UPDATE task SET name = :name, description = :description WHERE id = :taskId")
                .param("name", name)
                .param("description", description)
                .param("taskId", taskId)
                .update();
    }

    /**
     * Deletes the task. The database detaches its files (they stay in the project), deletes its
     * comments, reviews and dependencies, and keeps its activity log entries without the task.
     */
    public void delete(int taskId) {
        jdbc.sql("DELETE FROM task WHERE id = :taskId")
                .param("taskId", taskId)
                .update();
    }

    /** The person's tasks in the project that aren't Done, column by column, then top to bottom. */
    public List<Integer> idsAssignedTo(int projectId, int userId) {
        return jdbc.sql("""
                SELECT id FROM task
                WHERE project_id = :projectId AND assignee_id = :userId AND status <> 'done'
                ORDER BY CASE status WHEN 'todo' THEN 0 WHEN 'in_progress' THEN 1 ELSE 2 END, position, id
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .query(Integer.class)
                .list();
    }

    public void unassign(int taskId) {
        jdbc.sql("UPDATE task SET assignee_id = NULL WHERE id = :taskId")
                .param("taskId", taskId)
                .update();
    }

    /**
     * Gives the task to {@code to} (null for nobody) if it is still assigned to {@code from}. The
     * check and the change are one statement, so two people claiming a task at once can't both win.
     *
     * @return false if the assignee was no longer {@code from}, in which case nothing changed
     */
    public boolean reassign(int taskId, Integer from, Integer to) {
        return jdbc.sql("""
                UPDATE task SET assignee_id = :to
                WHERE id = :taskId AND COALESCE(assignee_id, 0) = :from
                """)
                .param("to", to)
                .param("taskId", taskId)
                .param("from", from == null ? 0 : from) // user ids start at 1, so 0 stands for nobody
                .update() == 1;
    }

    /** Unassigns the person's Done tasks in the project; they stay where they are. */
    public void unassignDone(int projectId, int userId) {
        jdbc.sql("""
                UPDATE task SET assignee_id = NULL
                WHERE project_id = :projectId AND assignee_id = :userId AND status = 'done'
                """)
                .param("projectId", projectId)
                .param("userId", userId)
                .update();
    }

    /**
     * The user's role in the project, locking their membership row until the transaction ends. A
     * removal or role change that is under way finishes first, so the answer is never stale.
     */
    public Optional<String> lockRole(int projectId, int userId) {
        return jdbc.sql("SELECT role FROM project_member WHERE project_id = :projectId AND user_id = :userId FOR UPDATE")
                .param("projectId", projectId)
                .param("userId", userId)
                .query(String.class)
                .optional();
    }

    /** The project's owners and members, by username: who a task can be assigned to. */
    public List<Assignee> findAssignees(int projectId) {
        return jdbc.sql("""
                SELECT u.id, u.username, u.name
                FROM project_member pm
                JOIN user u ON u.id = pm.user_id
                WHERE pm.project_id = :projectId AND pm.role IN ('owner', 'member')
                ORDER BY u.username, u.id
                """)
                .param("projectId", projectId)
                .query((rs, row) -> new Assignee(rs.getInt("id"), rs.getString("username"), rs.getString("name")))
                .list();
    }
}
