package com.pmd;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/** Flyway runs V1 (base schema) and V2 (filesystem) on start-up; check the result. */
@SpringBootTest
@ActiveProfiles("test")
class MigrationTest {

    @Autowired
    JdbcClient jdbc;

    @Test
    void filesystemTablesReplaceTaskFile() {
        List<String> tables = jdbc.sql("""
                SELECT LOWER(table_name) FROM information_schema.tables
                WHERE LOWER(table_schema) = 'public'
                """).query(String.class).list();

        assertThat(tables).contains("folder", "project_file", "project", "task", "project_member")
                .doesNotContain("task_file");
    }

    @Test
    void projectFolderColumnIsGone() {
        List<String> columns = jdbc.sql("""
                SELECT LOWER(column_name) FROM information_schema.columns
                WHERE LOWER(table_name) = 'project'
                """).query(String.class).list();

        assertThat(columns).contains("id", "name", "owner_id").doesNotContain("folder");
    }
}
