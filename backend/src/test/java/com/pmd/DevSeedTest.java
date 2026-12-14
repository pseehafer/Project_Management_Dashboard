package com.pmd;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * The dev sample data (db/dev) normally only runs on MySQL. Load it into a separate H2
 * database here so a typo in it fails the build instead of someone's first `spring-boot:run`.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:devseed;MODE=MySQL;DATABASE_TO_LOWER=TRUE;CASE_INSENSITIVE_IDENTIFIERS=TRUE;IGNORECASE=TRUE;NON_KEYWORDS=USER,VALUE",
        "spring.flyway.locations=classpath:db/migration,classpath:db/dev" })
@ActiveProfiles("test")
class DevSeedTest {

    @Autowired
    JdbcClient jdbc;

    @Test
    void devSeedLoads() {
        assertThat(count("user")).isEqualTo(4);
        assertThat(count("project_member")).isEqualTo(5);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM folder WHERE parent_id IS NULL").query(Integer.class).single())
                .isEqualTo(2); // one root per project
        assertThat(jdbc.sql("SELECT assignee_id FROM task WHERE status = 'in_progress' ORDER BY position")
                .query(Integer.class).list()).containsExactly(2, 1);
    }

    /** The Peer Review demo: "Kanban mockups" waits in Review for bob, since kaden (its assignee) can't approve it. */
    @Test
    void kanbanMockupsIsInReviewAssignedToKaden() {
        assertThat(jdbc.sql("SELECT status, assignee_id FROM task WHERE name = 'Kanban mockups'")
                .query((rs, row) -> rs.getString("status") + " " + rs.getInt("assignee_id")).single())
                .isEqualTo("review 1");
        assertThat(jdbc.sql("SELECT role FROM project_member WHERE project_id = 1 AND user_id = 2")
                .query(String.class).single()).isEqualTo("member");
    }

    @Test
    void everySampleUserCanSignInWithPassword123() {
        BCryptPasswordEncoder bcrypt = new BCryptPasswordEncoder();
        assertThat(jdbc.sql("SELECT password_hash FROM user ORDER BY id").query(String.class).list())
                .hasSize(4)
                .allSatisfy(hash -> assertThat(bcrypt.matches("password123", hash)).isTrue());
    }

    @Test
    void newRowsDontCollideWithSeededIds() {
        jdbc.sql("INSERT INTO folder (project_id, parent_id, name) VALUES (1, 1, 'New folder')").update();
        assertThat(jdbc.sql("SELECT MAX(id) FROM folder").query(Integer.class).single()).isGreaterThan(5);
    }

    private int count(String table) {
        return jdbc.sql("SELECT COUNT(*) FROM " + table).query(Integer.class).single();
    }
}
