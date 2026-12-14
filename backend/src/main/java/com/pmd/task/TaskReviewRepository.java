package com.pmd.task;

import java.util.List;
import java.util.Locale;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import com.pmd.task.TaskRules.Via;
import com.pmd.task.TaskViews.ReviewView;

/** SQL for the task_review table: one row per reviewer decision on a task in Review. */
@Repository
public class TaskReviewRepository {

    private final JdbcClient jdbc;

    public TaskReviewRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The task's decisions and who made them, oldest first. */
    public List<ReviewView> findForTask(int taskId) {
        return jdbc.sql("""
                SELECT r.decision, r.notes, r.created_at, u.username, u.name
                FROM task_review r
                LEFT JOIN user u ON u.id = r.reviewer_id
                WHERE r.task_id = :taskId
                ORDER BY r.created_at, r.id
                """)
                .param("taskId", taskId)
                .query((rs, row) -> new ReviewView(
                        rs.getString("decision"),
                        rs.getString("notes"),
                        rs.getTimestamp("created_at").toLocalDateTime(),
                        rs.getString("username"),
                        rs.getString("name")))
                .list();
    }

    /**
     * @param decision APPROVE or REQUEST_CHANGES, stored as approve / request_changes
     * @param note     what needs to change, or null for an approval
     */
    public void insert(int taskId, int reviewerId, Via decision, String note) {
        jdbc.sql("""
                INSERT INTO task_review (task_id, reviewer_id, decision, notes)
                VALUES (:taskId, :reviewerId, :decision, :note)
                """)
                .param("taskId", taskId)
                .param("reviewerId", reviewerId)
                .param("decision", decision.name().toLowerCase(Locale.ROOT))
                .param("note", note)
                .update();
    }
}
