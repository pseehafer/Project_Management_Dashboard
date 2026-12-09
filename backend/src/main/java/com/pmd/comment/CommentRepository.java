package com.pmd.comment;

import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

/** SQL for the comment table. */
@Repository
public class CommentRepository {

    /** A comment and its author. Add a WHERE clause. */
    private static final String SELECT = """
            SELECT c.id, c.task_id, c.body, c.created_at, c.user_id, u.username, u.name
            FROM comment c
            LEFT JOIN user u ON u.id = c.user_id
            """;

    private static final RowMapper<CommentRecord> MAPPER = (rs, row) -> new CommentRecord(
            rs.getInt("id"),
            rs.getInt("task_id"),
            rs.getString("body"),
            rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getObject("user_id", Integer.class),
            rs.getString("username"),
            rs.getString("name"));

    private final JdbcClient jdbc;

    public CommentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** The task's comments, oldest first. */
    public List<CommentRecord> findForTask(int taskId) {
        return jdbc.sql(SELECT + "WHERE c.task_id = :taskId ORDER BY c.created_at, c.id")
                .param("taskId", taskId)
                .query(MAPPER)
                .list();
    }

    public Optional<CommentRecord> findById(int commentId) {
        return jdbc.sql(SELECT + "WHERE c.id = :commentId")
                .param("commentId", commentId)
                .query(MAPPER)
                .optional();
    }

    /** @return the new comment's id */
    public int insert(int taskId, int userId, String body) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("INSERT INTO comment (task_id, user_id, body) VALUES (:taskId, :userId, :body)")
                .param("taskId", taskId)
                .param("userId", userId)
                .param("body", body)
                .update(key, "id");
        return key.getKey().intValue();
    }

    public void delete(int commentId) {
        jdbc.sql("DELETE FROM comment WHERE id = :commentId")
                .param("commentId", commentId)
                .update();
    }

    public int countForTask(int taskId) {
        return jdbc.sql("SELECT COUNT(*) FROM comment WHERE task_id = :taskId")
                .param("taskId", taskId)
                .query(Integer.class)
                .single();
    }
}
