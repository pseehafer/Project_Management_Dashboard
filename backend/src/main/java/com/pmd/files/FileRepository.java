package com.pmd.files;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.pmd.files.model.FileRecord;
import com.pmd.files.model.NewFile;
import com.pmd.task.TaskInfo;

/** SQL for the project_file table (Repository / DAO pattern). */
@Repository
public class FileRepository {

    /** Every read joins the uploader and the attached task, so lock checks need no extra query. */
    private static final String SELECT = """
            SELECT f.id, f.project_id, f.folder_id, f.name, f.storage_key, f.mime_type, f.size_bytes,
                   f.copied_from_id, f.uploaded_by, up.username AS uploaded_by_username,
                   f.created_at, f.updated_at,
                   t.id AS task_id, t.project_id AS task_project_id, t.name AS task_name,
                   t.status AS task_status, t.assignee_id AS task_assignee_id,
                   au.username AS task_assignee_username
            FROM project_file f
            LEFT JOIN user up ON up.id = f.uploaded_by
            LEFT JOIN task t ON t.id = f.task_id
            LEFT JOIN user au ON au.id = t.assignee_id
            """;

    /** Same order everywhere: by name ignoring case, with the id to break ties. */
    private static final String ORDER_BY_NAME = " ORDER BY LOWER(f.name), f.id";

    private final JdbcClient jdbc;

    public FileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<FileRecord> findById(int fileId) {
        return jdbc.sql(SELECT + " WHERE f.id = :id")
                .param("id", fileId)
                .query(FileRepository::map)
                .optional();
    }

    public List<FileRecord> findByFolder(int folderId) {
        return jdbc.sql(SELECT + " WHERE f.folder_id = :folderId" + ORDER_BY_NAME)
                .param("folderId", folderId)
                .query(FileRepository::map)
                .list();
    }

    public List<FileRecord> findByFolders(Collection<Integer> folderIds) {
        // "IN ()" is invalid SQL, so an empty list never reaches the database.
        if (folderIds.isEmpty()) {
            return List.of();
        }
        return jdbc.sql(SELECT + " WHERE f.folder_id IN (:folderIds)" + ORDER_BY_NAME)
                .param("folderIds", folderIds)
                .query(FileRepository::map)
                .list();
    }

    public List<FileRecord> findByProject(int projectId) {
        return jdbc.sql(SELECT + " WHERE f.project_id = :projectId" + ORDER_BY_NAME)
                .param("projectId", projectId)
                .query(FileRepository::map)
                .list();
    }

    public List<FileRecord> findByTask(int taskId) {
        return jdbc.sql(SELECT + " WHERE f.task_id = :taskId" + ORDER_BY_NAME)
                .param("taskId", taskId)
                .query(FileRepository::map)
                .list();
    }

    public List<String> namesInFolder(int folderId) {
        return jdbc.sql("SELECT name FROM project_file WHERE folder_id = :folderId")
                .param("folderId", folderId)
                .query(String.class)
                .list();
    }

    public int insert(NewFile file) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO project_file
                    (project_id, folder_id, task_id, name, storage_key, mime_type, size_bytes, copied_from_id, uploaded_by)
                VALUES
                    (:projectId, :folderId, :taskId, :name, :storageKey, :mimeType, :sizeBytes, :copiedFromId, :uploadedBy)
                """)
                .param("projectId", file.projectId())
                .param("folderId", file.folderId())
                .param("taskId", file.taskId())
                .param("name", file.name())
                .param("storageKey", file.storageKey())
                .param("mimeType", file.mimeType())
                .param("sizeBytes", file.sizeBytes())
                .param("copiedFromId", file.copiedFromId())
                .param("uploadedBy", file.uploadedBy())
                .update(key, "id");
        return key.getKey().intValue();
    }

    /** Rename and/or move. */
    public void update(int fileId, String name, int folderId) {
        jdbc.sql("UPDATE project_file SET name = :name, folder_id = :folderId, updated_at = CURRENT_TIMESTAMP WHERE id = :id")
                .param("name", name)
                .param("folderId", folderId)
                .param("id", fileId)
                .update();
    }

    /** Attach to a task, or detach with {@code taskId = null}. */
    public void setTask(int fileId, Integer taskId) {
        jdbc.sql("UPDATE project_file SET task_id = :taskId, updated_at = CURRENT_TIMESTAMP WHERE id = :id")
                .param("taskId", taskId)
                .param("id", fileId)
                .update();
    }

    public void delete(int fileId) {
        jdbc.sql("DELETE FROM project_file WHERE id = :id").param("id", fileId).update();
    }

    private static FileRecord map(ResultSet rs, int row) throws SQLException {
        // The task columns are all NULL when no task is attached (LEFT JOIN).
        Integer taskId = rs.getObject("task_id", Integer.class);
        TaskInfo task = null;
        if (taskId != null) {
            task = new TaskInfo(
                    taskId,
                    rs.getInt("task_project_id"),
                    rs.getString("task_name"),
                    rs.getString("task_status"),
                    rs.getObject("task_assignee_id", Integer.class),
                    rs.getString("task_assignee_username"));
        }
        return new FileRecord(
                rs.getInt("id"),
                rs.getInt("project_id"),
                rs.getInt("folder_id"),
                rs.getString("name"),
                rs.getString("storage_key"),
                rs.getString("mime_type"),
                rs.getLong("size_bytes"),
                rs.getObject("copied_from_id", Integer.class),
                rs.getObject("uploaded_by", Integer.class),
                rs.getString("uploaded_by_username"),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class),
                task);
    }
}
