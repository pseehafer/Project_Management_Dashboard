package com.pmd.files;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import com.pmd.files.model.FolderRecord;

/** SQL for the folder table (Repository / DAO pattern). */
@Repository
public class FolderRepository {

    private static final String COLUMNS = "id, project_id, parent_id, name, created_by, created_at, updated_at";

    private final JdbcClient jdbc;

    public FolderRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public Optional<FolderRecord> findById(int folderId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM folder WHERE id = :id")
                .param("id", folderId)
                .query(FolderRepository::map)
                .optional();
    }

    public Optional<FolderRecord> findRoot(int projectId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM folder WHERE project_id = :projectId AND parent_id IS NULL")
                .param("projectId", projectId)
                .query(FolderRepository::map)
                .optional();
    }

    public List<FolderRecord> findByProject(int projectId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM folder WHERE project_id = :projectId")
                .param("projectId", projectId)
                .query(FolderRepository::map)
                .list();
    }

    public List<FolderRecord> findChildren(int parentId) {
        return jdbc.sql("SELECT " + COLUMNS + " FROM folder WHERE parent_id = :parentId")
                .param("parentId", parentId)
                .query(FolderRepository::map)
                .list();
    }

    public List<String> childNames(int parentId) {
        return jdbc.sql("SELECT name FROM folder WHERE parent_id = :parentId")
                .param("parentId", parentId)
                .query(String.class)
                .list();
    }

    /**
     * Every project has exactly one root folder. New projects get theirs when they're created
     * (ProjectService); older ones get it the first time anyone opens the project's files.
     */
    public FolderRecord findOrCreateRoot(int projectId, String projectName) {
        return findRoot(projectId).orElseGet(() -> {
            try {
                insertRoot(projectId, projectName);
            } catch (DuplicateKeyException alreadyCreated) {
                // Another request created it a moment ago (uq_folder_one_root); use theirs.
            }
            return findRoot(projectId).orElseThrow();
        });
    }

    /** Throws DuplicateKeyException if the project already has a root (uq_folder_one_root). */
    public int insertRoot(int projectId, String name) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO folder (project_id, parent_id, root_project_id, name)
                VALUES (:projectId, NULL, :projectId, :name)
                """)
                .param("projectId", projectId)
                .param("name", name)
                .update(key, "id");
        return key.getKey().intValue();
    }

    public int insert(int projectId, int parentId, String name, int createdBy) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.sql("""
                INSERT INTO folder (project_id, parent_id, name, created_by)
                VALUES (:projectId, :parentId, :name, :createdBy)
                """)
                .param("projectId", projectId)
                .param("parentId", parentId)
                .param("name", name)
                .param("createdBy", createdBy)
                .update(key, "id");
        return key.getKey().intValue();
    }

    /** Rename and/or move. */
    public void update(int folderId, String name, int parentId) {
        jdbc.sql("UPDATE folder SET name = :name, parent_id = :parentId, updated_at = CURRENT_TIMESTAMP WHERE id = :id")
                .param("name", name)
                .param("parentId", parentId)
                .param("id", folderId)
                .update();
    }

    /** Deletes the folder; ON DELETE CASCADE removes its subfolders and their file rows. */
    public void delete(int folderId) {
        jdbc.sql("DELETE FROM folder WHERE id = :id").param("id", folderId).update();
    }

    private static FolderRecord map(ResultSet rs, int row) throws SQLException {
        return new FolderRecord(
                rs.getInt("id"),
                rs.getInt("project_id"),
                rs.getObject("parent_id", Integer.class),
                rs.getString("name"),
                rs.getObject("created_by", Integer.class),
                rs.getObject("created_at", LocalDateTime.class),
                rs.getObject("updated_at", LocalDateTime.class));
    }
}
