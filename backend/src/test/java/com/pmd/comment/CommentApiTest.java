package com.pmd.comment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.pmd.auth.SessionCurrentUserProvider;

/**
 * Comments on Review tasks (TC-10): owners and members add them while the task is in Review, every
 * member can read them, and the author or the project owner can delete them.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class CommentApiTest {

    static final int KADEN = 1; // owner of Alpha
    static final int BOB = 2; // member of Alpha
    static final int CARA = 3; // viewer of Alpha
    static final int DAVE = 4; // in no project

    static final int WRITE_REPORT = 11; // Alpha, todo
    static final int MOCKUPS = 13; // Alpha, review
    static final int BETA_TASK = 20; // Beta, todo

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    // ---------------------------------------------------------------- adding

    @Test
    void memberCommentsOnAReviewTask() throws Exception {
        String body = add(BOB, MOCKUPS, """
                {"body":"  Looks good\\r\\nShip it  "}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Comment added"))
                .andExpect(jsonPath("$.comment.id").isNumber())
                .andExpect(jsonPath("$.comment.body").value("Looks good\nShip it"))
                .andExpect(jsonPath("$.comment.createdAt").isString())
                .andExpect(jsonPath("$.comment.authorId").value(BOB))
                .andExpect(jsonPath("$.comment.author").value("bob"))
                .andExpect(jsonPath("$.comment.authorName").value("Bob Member"))
                .andExpect(jsonPath("$.comment.canDelete").value(true))
                .andExpect(jsonPath("$.commentCount").value(1))
                .andReturn().getResponse().getContentAsString();
        int commentId = JsonPath.read(body, "$.comment.id");

        Map<String, Object> row = jdbc.sql("SELECT task_id, user_id, body FROM comment WHERE id = :id")
                .param("id", commentId).query().singleRow();
        assertThat(row.get("task_id")).isEqualTo(MOCKUPS);
        assertThat(row.get("user_id")).isEqualTo(BOB);
        assertThat(row.get("body")).isEqualTo("Looks good\nShip it");

        Map<String, Object> log = jdbc.sql("SELECT user_id, project_id, task_id, action FROM activity_log")
                .query().singleRow();
        assertThat(log.get("user_id")).isEqualTo(BOB);
        assertThat(log.get("task_id")).isEqualTo(MOCKUPS);
        assertThat(log.get("action")).isEqualTo("comment_added");
    }

    @Test
    void ownerCanCommentAndCountsAddUp() throws Exception {
        add(KADEN, MOCKUPS, """
                {"body":"First"}""").andExpect(jsonPath("$.commentCount").value(1));
        add(BOB, MOCKUPS, """
                {"body":"Second"}""").andExpect(jsonPath("$.commentCount").value(2));
    }

    @Test
    void longestCommentIsAccepted() throws Exception {
        add(BOB, MOCKUPS, "{\"body\":\"" + "c".repeat(2000) + "\"}").andExpect(status().isCreated());
    }

    @Test
    void onlyReviewTasksTakeNewComments() throws Exception {
        add(KADEN, WRITE_REPORT, """
                {"body":"Too early"}""")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("TASK_NOT_IN_REVIEW"))
                .andExpect(jsonPath("$.message").value("Comments can only be added while a task is in Review"));
        assertNothingWritten();
    }

    @Test
    void invalidCommentsAre400() throws Exception {
        add(BOB, MOCKUPS, """
                {"body":"  \\n  "}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_COMMENT"))
                .andExpect(jsonPath("$.message").value("Write a comment first"));
        add(BOB, MOCKUPS, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Write a comment first"));
        add(BOB, MOCKUPS, "{\"body\":\"" + "c".repeat(2001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Comments can be at most 2000 characters"));
        as(BOB, post("/api/tasks/{id}/comments", MOCKUPS))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing the comment"));
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- reading

    @Test
    void threadIsOldestFirstAndSaysWhoMayDelete() throws Exception {
        comment(101, MOCKUPS, BOB, "From Bob", "2026-12-01 09:00:00");
        comment(102, MOCKUPS, KADEN, "From Kaden", "2026-12-01 10:00:00");

        as(BOB, get("/api/tasks/{id}/comments", MOCKUPS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canComment").value(true))
                .andExpect(jsonPath("$.comments.length()").value(2))
                .andExpect(jsonPath("$.comments[0].body").value("From Bob"))
                .andExpect(jsonPath("$.comments[0].createdAt").value("2026-12-01T09:00:00"))
                .andExpect(jsonPath("$.comments[0].canDelete").value(true))
                .andExpect(jsonPath("$.comments[1].author").value("kaden"))
                .andExpect(jsonPath("$.comments[1].canDelete").value(false));

        as(KADEN, get("/api/tasks/{id}/comments", MOCKUPS)) // the owner may delete anything
                .andExpect(jsonPath("$.comments[0].canDelete").value(true))
                .andExpect(jsonPath("$.comments[1].canDelete").value(true));
    }

    @Test
    void viewersReadButCantComment() throws Exception {
        comment(101, MOCKUPS, BOB, "From Bob", "2026-12-01 09:00:00");
        as(CARA, get("/api/tasks/{id}/comments", MOCKUPS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canComment").value(false))
                .andExpect(jsonPath("$.comments[0].body").value("From Bob"))
                .andExpect(jsonPath("$.comments[0].canDelete").value(false));
        add(CARA, MOCKUPS, """
                {"body":"Nope"}""")
                .andExpect(status().isForbidden());
        assertThat(count()).isEqualTo(1);
    }

    /** After a task leaves Review its comments stay readable, but no new ones can be added. */
    @Test
    void threadStaysReadableOutsideReview() throws Exception {
        comment(101, WRITE_REPORT, BOB, "From review days", "2026-12-01 09:00:00");
        as(BOB, get("/api/tasks/{id}/comments", WRITE_REPORT))
                .andExpect(jsonPath("$.canComment").value(false))
                .andExpect(jsonPath("$.comments[0].body").value("From review days"));
    }

    @Test
    void commentsFromADeletedAccountHaveNoAuthor() throws Exception {
        comment(101, MOCKUPS, null, "Orphan", "2026-12-01 09:00:00");
        as(BOB, get("/api/tasks/{id}/comments", MOCKUPS))
                .andExpect(jsonPath("$.comments[0].authorId").isEmpty())
                .andExpect(jsonPath("$.comments[0].author").isEmpty())
                .andExpect(jsonPath("$.comments[0].canDelete").value(false));
        as(KADEN, get("/api/tasks/{id}/comments", MOCKUPS))
                .andExpect(jsonPath("$.comments[0].canDelete").value(true));
    }

    @Test
    void boardCardsCountTheirComments() throws Exception {
        comment(101, MOCKUPS, BOB, "One", "2026-12-01 09:00:00");
        comment(102, MOCKUPS, KADEN, "Two", "2026-12-01 10:00:00");
        as(CARA, get("/api/projects/{id}/tasks", 1))
                .andExpect(jsonPath("$[?(@.id == 13)].commentCount").value(2))
                .andExpect(jsonPath("$[?(@.id == 11)].commentCount").value(0));
    }

    // ---------------------------------------------------------------- deleting

    @Test
    void authorDeletesTheirOwnComment() throws Exception {
        comment(101, MOCKUPS, BOB, "Oops", "2026-12-01 09:00:00");
        comment(102, MOCKUPS, KADEN, "Keep", "2026-12-01 10:00:00");
        as(BOB, delete("/api/comments/{id}", 101))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Comment deleted"))
                .andExpect(jsonPath("$.taskId").value(MOCKUPS))
                .andExpect(jsonPath("$.commentCount").value(1));
        assertThat(ids()).containsExactly(102);
        assertThat(jdbc.sql("SELECT action FROM activity_log").query(String.class).list())
                .containsExactly("comment_deleted");
    }

    @Test
    void membersCantDeleteOtherPeoplesComments() throws Exception {
        comment(102, MOCKUPS, KADEN, "Kaden's", "2026-12-01 10:00:00");
        as(BOB, delete("/api/comments/{id}", 102))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("You can only delete your own comments"));
        assertThat(ids()).containsExactly(102);
    }

    @Test
    void ownerDeletesAnyComment() throws Exception {
        comment(101, MOCKUPS, BOB, "Bob's", "2026-12-01 09:00:00");
        as(KADEN, delete("/api/comments/{id}", 101)).andExpect(status().isOk());
        assertThat(ids()).isEmpty();
    }

    /** Deleting is moderation, so it works in any column, and for a viewer's own old comment. */
    @Test
    void deletingWorksOutsideReviewAndForViewersOwnComments() throws Exception {
        comment(101, WRITE_REPORT, BOB, "Old", "2026-12-01 09:00:00");
        comment(103, MOCKUPS, CARA, "Before Cara became a viewer", "2026-12-01 09:00:00");
        comment(104, MOCKUPS, BOB, "Bob's", "2026-12-01 10:00:00");
        as(BOB, delete("/api/comments/{id}", 101)).andExpect(status().isOk());
        as(CARA, delete("/api/comments/{id}", 104)).andExpect(status().isForbidden());
        as(CARA, delete("/api/comments/{id}", 103)).andExpect(status().isOk());
        assertThat(ids()).containsExactly(104);
    }

    @Test
    void deletingATaskDeletesItsComments() throws Exception {
        comment(101, MOCKUPS, BOB, "Gone with the task", "2026-12-01 09:00:00");
        as(KADEN, delete("/api/tasks/{id}", MOCKUPS)).andExpect(status().isOk());
        assertThat(ids()).isEmpty();
    }

    // ---------------------------------------------------------------- access

    @Test
    void outsidersAndUnknownIdsAre404() throws Exception {
        comment(101, MOCKUPS, BOB, "Private", "2026-12-01 09:00:00");
        comment(201, BETA_TASK, BOB, "Beta only", "2026-12-01 09:00:00");
        as(DAVE, get("/api/tasks/{id}/comments", MOCKUPS)).andExpect(status().isNotFound());
        add(DAVE, MOCKUPS, """
                {"body":"Nope"}""").andExpect(status().isNotFound());
        as(DAVE, delete("/api/comments/{id}", 101)).andExpect(status().isNotFound());
        as(KADEN, get("/api/tasks/{id}/comments", BETA_TASK)).andExpect(status().isNotFound());
        as(KADEN, delete("/api/comments/{id}", 201)).andExpect(status().isNotFound());
        as(KADEN, get("/api/tasks/{id}/comments", 999)).andExpect(status().isNotFound());
        add(KADEN, 999, """
                {"body":"Nope"}""").andExpect(status().isNotFound());
        as(KADEN, delete("/api/comments/{id}", 999)).andExpect(status().isNotFound());
        assertThat(ids()).containsExactly(101, 201);
    }

    /** People who can't comment learn nothing from the request: access comes first, then the column. */
    @Test
    void accessAndColumnAreCheckedBeforeTheBody() throws Exception {
        add(CARA, MOCKUPS, """
                {"body":"   "}""").andExpect(status().isForbidden());
        as(DAVE, post("/api/tasks/{id}/comments", MOCKUPS)).andExpect(status().isNotFound());
        add(BOB, WRITE_REPORT, """
                {"body":"   "}""").andExpect(status().isConflict());
        assertNothingWritten();
    }

    @Test
    void notSignedInIs401() throws Exception {
        mvc.perform(get("/api/tasks/{id}/comments", MOCKUPS)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/tasks/{id}/comments", MOCKUPS)
                .contentType(MediaType.APPLICATION_JSON).content("{\"body\":\"Nope\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/comments/{id}", 1)).andExpect(status().isUnauthorized());
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- helpers

    private void comment(int id, int taskId, Integer userId, String body, String createdAt) {
        jdbc.sql("INSERT INTO comment (id, task_id, user_id, body, created_at) VALUES (:id, :taskId, :userId, :body, :createdAt)")
                .param("id", id).param("taskId", taskId).param("userId", userId)
                .param("body", body).param("createdAt", java.sql.Timestamp.valueOf(createdAt))
                .update();
    }

    private void assertNothingWritten() {
        assertThat(count()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM activity_log").query(Integer.class).single()).isZero();
    }

    private int count() {
        return jdbc.sql("SELECT COUNT(*) FROM comment").query(Integer.class).single();
    }

    private List<Integer> ids() {
        return jdbc.sql("SELECT id FROM comment ORDER BY id").query(Integer.class).list();
    }

    private ResultActions add(int userId, int taskId, String json) throws Exception {
        return as(userId, post("/api/tasks/{id}/comments", taskId).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }
}
