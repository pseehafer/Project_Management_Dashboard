package com.pmd.activity;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

/**
 * Writes to activity_log, which feeds the Profile page's "Productive Activity" box.
 * Filesystem actions: folder_created, folder_renamed, folder_moved, folder_deleted,
 * file_uploaded, file_renamed, file_moved, file_deleted, file_copied, file_attached, file_detached.
 * Kanban actions: task_created, task_edited, task_moved, task_claimed, task_released, task_approved,
 * task_rejected (changes requested), task_deleted, comment_added, comment_deleted.
 */
@Component
public class ActivityLogger {

    private final JdbcClient jdbc;

    public ActivityLogger(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void log(int userId, int projectId, Integer taskId, String action) {
        jdbc.sql("""
                INSERT INTO activity_log (user_id, project_id, task_id, action)
                VALUES (:userId, :projectId, :taskId, :action)
                """)
                .param("userId", userId)
                .param("projectId", projectId)
                .param("taskId", taskId)
                .param("action", action)
                .update();
    }
}
