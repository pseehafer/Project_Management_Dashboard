package com.pmd.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;

import com.pmd.ConcurrentRequests;
import com.pmd.auth.SessionCurrentUserProvider;

/**
 * The Kanban workflow (To Do → In Progress → Review → Done) and Peer Review (Req 13): which column
 * changes a move or the Edit dialog may make, and approving or requesting changes on a Review task.
 * Alpha's board in the fixture: To Do [11], In Progress [10 (bob), 12 (kaden)], Review [13 (kaden)], Done [].
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class ReviewApiTest {

    static final int KADEN = 1; // owner of Alpha
    static final int BOB = 2; // member of Alpha
    static final int CARA = 3; // viewer of Alpha
    static final int DAVE = 4; // in no project

    static final int ALPHA = 1;
    static final int DESIGN_DATABASE = 10; // in_progress, bob
    static final int WRITE_REPORT = 11; // todo, unassigned
    static final int LOGIN_PAGE = 12; // in_progress, kaden
    static final int MOCKUPS = 13; // review, kaden

    static final String NOT_THE_ORDER = "Tasks move To Do → In Progress → Review → Done";
    static final String REVIEW_DECIDES = "A task leaves Review when a teammate approves it or requests changes";

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    // ---------------------------------------------------------------- moving between columns

    @ParameterizedTest(name = "{1} → {2} is allowed")
    @CsvSource({
            "11, todo, in_progress",
            "12, in_progress, review",
            "12, in_progress, todo" })
    void allowedMoves(int taskId, String from, String to) throws Exception {
        move(KADEN, taskId, to)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.status").value(to));
        assertThat(taskRow(taskId).get("status")).isEqualTo(to);
    }

    @ParameterizedTest(name = "{1} → {2} is refused")
    @CsvSource({
            "11, todo, review",
            "11, todo, done",
            "12, in_progress, done",
            "13, review, in_progress",
            "13, review, done",
            "13, review, todo" })
    void refusedMoves(int taskId, String from, String to) throws Exception {
        String message = from.equals("review") ? REVIEW_DECIDES : NOT_THE_ORDER;
        move(BOB, taskId, to)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_MOVE"))
                .andExpect(jsonPath("$.message").value(message));
        edit(BOB, taskId, "{\"name\":\"Renamed\",\"status\":\"" + to + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(message));
        assertThat(taskRow(taskId).get("status")).isEqualTo(from);
        assertThat(actions()).isEmpty();
    }

    @Test
    void doneTasksStayInDone() throws Exception {
        jdbc.sql("UPDATE task SET status = 'done', position = 0 WHERE id = 13").update();
        for (String to : List.of("todo", "in_progress", "review")) {
            move(KADEN, MOCKUPS, to)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.message").value(NOT_THE_ORDER));
        }
    }

    @Test
    void reorderingWithinAColumnIsAlwaysAllowed() throws Exception {
        jdbc.sql("UPDATE task SET status = 'review', position = 1 WHERE id = 12").update();
        as(BOB, post("/api/tasks/{id}/move", LOGIN_PAGE).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"review\",\"position\":0}"))
                .andExpect(status().isOk());
        assertThat(taskRow(LOGIN_PAGE).get("position")).isEqualTo(0);
    }

    @Test
    void eachCardListsTheColumnsItCanBeMovedTo() throws Exception {
        as(CARA, get("/api/projects/{id}/tasks", ALPHA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].moves", contains("in_progress")))
                .andExpect(jsonPath("$[1].moves", contains("todo", "review")))
                .andExpect(jsonPath("$[3].moves").isEmpty())
                .andExpect(jsonPath("$[3].reviewCount").value(0));
    }

    // ---------------------------------------------------------------- approve

    @Test
    void memberApprovesSomeoneElsesTask() throws Exception {
        approve(BOB, MOCKUPS)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Task approved and moved to Done"))
                .andExpect(jsonPath("$.task.status").value("done"))
                .andExpect(jsonPath("$.task.assignee").value("kaden"))
                .andExpect(jsonPath("$.task.reviewCount").value(1))
                .andExpect(jsonPath("$.task.moves").isEmpty());

        assertThat(taskRow(MOCKUPS).get("status")).isEqualTo("done");
        Map<String, Object> review = reviewRow();
        assertThat(review.get("task_id")).isEqualTo(MOCKUPS);
        assertThat(review.get("reviewer_id")).isEqualTo(BOB);
        assertThat(review.get("decision")).isEqualTo("approve");
        assertThat(review.get("notes")).isNull();
        assertThat(actions()).containsExactly("task_approved", "task_moved");
    }

    @Test
    void ownerApprovesAMembersTask() throws Exception {
        jdbc.sql("UPDATE task SET status = 'review', position = 1 WHERE id = 10").update();
        approve(KADEN, DESIGN_DATABASE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").value("bob"));
    }

    @Test
    void assigneeCantApproveTheirOwnTask() throws Exception {
        approve(KADEN, MOCKUPS)
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ReviewService.OWN_TASK));
        assertNothingReviewed();
    }

    /** Otherwise the assignee could hand the task to someone else, or to nobody, and approve it themselves. */
    @Test
    void theAssigneeCantChangeWhileTheTaskIsInReview() throws Exception {
        for (String assignee : List.of("null", "2")) {
            edit(KADEN, MOCKUPS, "{\"name\":\"Mockups\",\"assigneeId\":" + assignee + "}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("ASSIGNEE_LOCKED"))
                    .andExpect(jsonPath("$.message").value("Who a task is assigned to can't change while it is in Review"));
        }
        approve(KADEN, MOCKUPS).andExpect(status().isForbidden());
        assertNothingReviewed();
    }

    @Test
    void anUnassignedTaskCantGoToReview() throws Exception {
        jdbc.sql("UPDATE task SET assignee_id = NULL WHERE id = 12").update();
        move(KADEN, LOGIN_PAGE, "review")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NO_ASSIGNEE"));
        edit(KADEN, LOGIN_PAGE, "{\"name\":\"Login page\",\"status\":\"review\",\"assigneeId\":null}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NO_ASSIGNEE"));
        assertThat(taskRow(LOGIN_PAGE).get("status")).isEqualTo("in_progress");
    }

    @Test
    void onlyTasksInReviewCanBeApproved() throws Exception {
        for (int taskId : new int[] { WRITE_REPORT, DESIGN_DATABASE, LOGIN_PAGE }) {
            approve(BOB, taskId)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("TASK_NOT_IN_REVIEW"))
                    .andExpect(jsonPath("$.message").value("Only tasks in Review can be approved or sent back"));
        }
        assertThat(reviewCount()).isZero();
    }

    // ---------------------------------------------------------------- request changes

    @Test
    void requestingChangesSendsTheTaskBackToTodoUnassignedWithTheNote() throws Exception {
        requestChanges(BOB, MOCKUPS, "{\"note\":\"  Add the mobile layout  \"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Changes requested: task moved back to To Do"))
                .andExpect(jsonPath("$.task.status").value("todo"))
                .andExpect(jsonPath("$.task.position").value(1))
                .andExpect(jsonPath("$.task.assigneeId").isEmpty())
                .andExpect(jsonPath("$.task.reviewCount").value(1));

        assertThat(taskRow(MOCKUPS).get("assignee_id")).isNull();
        Map<String, Object> review = reviewRow();
        assertThat(review.get("reviewer_id")).isEqualTo(BOB);
        assertThat(review.get("decision")).isEqualTo("request_changes");
        assertThat(review.get("notes")).isEqualTo("Add the mobile layout");
        assertThat(actions()).containsExactly("task_rejected", "task_moved", "task_released");
    }

    @Test
    void theNoteStaysInTheTasksHistoryForEveryMember() throws Exception {
        requestChanges(BOB, MOCKUPS, "{\"note\":\"Add the mobile layout\"}").andExpect(status().isOk());

        as(CARA, get("/api/tasks/{id}/reviews", MOCKUPS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviews.length()").value(1))
                .andExpect(jsonPath("$.reviews[0].decision").value("request_changes"))
                .andExpect(jsonPath("$.reviews[0].note").value("Add the mobile layout"))
                .andExpect(jsonPath("$.reviews[0].reviewer").value("bob"))
                .andExpect(jsonPath("$.reviews[0].reviewerName").value("Bob Member"))
                .andExpect(jsonPath("$.reviews[0].createdAt").isNotEmpty());
    }

    @Test
    void requestingChangesNeedsANote() throws Exception {
        requestChanges(BOB, MOCKUPS, "{\"note\":\"   \"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_NOTE"))
                .andExpect(jsonPath("$.message").value("Say what needs to change"));
        requestChanges(BOB, MOCKUPS, "{}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_NOTE"));
        requestChanges(BOB, MOCKUPS, "{\"note\":\"" + "n".repeat(2001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Notes can be at most 2000 characters"));
        as(BOB, post("/api/tasks/{id}/request-changes", MOCKUPS))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing the note"));
        assertNothingReviewed();
    }

    @Test
    void assigneeCantRequestChangesOnTheirOwnTask() throws Exception {
        requestChanges(KADEN, MOCKUPS, "{\"note\":\"Redo it\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value(ReviewService.OWN_TASK));
        assertNothingReviewed();
    }

    @Test
    void onlyTasksInReviewCanBeSentBack() throws Exception {
        requestChanges(BOB, LOGIN_PAGE, "{\"note\":\"Redo it\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("TASK_NOT_IN_REVIEW"));
        assertThat(reviewCount()).isZero();
    }

    /** Two teammates deciding at once: the second waits, then finds the task already out of Review. */
    @Test
    void aSecondDecisionAtTheSameMomentIsRefused() throws Exception {
        MvcResult result = ConcurrentRequests.whileHolding(transactions, () -> {
            // Kaden's approval of Bob's task, not yet committed.
            jdbc.sql("UPDATE task SET status = 'review', position = 1 WHERE id = 10").update();
            jdbc.sql("SELECT id FROM task WHERE id = 10 FOR UPDATE").query(Integer.class).single();
            jdbc.sql("UPDATE task SET status = 'done', position = 0 WHERE id = 10").update();
        }, () -> requestChanges(KADEN, DESIGN_DATABASE, "{\"note\":\"Redo it\"}").andReturn());

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(result.getResponse().getContentAsString()).contains("TASK_NOT_IN_REVIEW");
        assertThat(taskRow(DESIGN_DATABASE).get("status")).isEqualTo("done");
        assertThat(reviewCount()).isZero();
    }

    // ---------------------------------------------------------------- access

    @Test
    void viewersCantApproveOrRequestChanges() throws Exception {
        approve(CARA, MOCKUPS).andExpect(status().isForbidden());
        requestChanges(CARA, MOCKUPS, "{\"note\":\"Redo it\"}").andExpect(status().isForbidden());
        assertNothingReviewed();
    }

    @Test
    void outsidersAndUnknownTasksAre404() throws Exception {
        approve(DAVE, MOCKUPS).andExpect(status().isNotFound());
        requestChanges(DAVE, MOCKUPS, "{\"note\":\"Redo it\"}").andExpect(status().isNotFound());
        as(DAVE, get("/api/tasks/{id}/reviews", MOCKUPS)).andExpect(status().isNotFound());
        approve(BOB, 999).andExpect(status().isNotFound());
        as(BOB, get("/api/tasks/{id}/reviews", 999)).andExpect(status().isNotFound());
        assertNothingReviewed();
    }

    @Test
    void notSignedInIs401() throws Exception {
        mvc.perform(post("/api/tasks/{id}/approve", MOCKUPS)).andExpect(status().isUnauthorized());
        assertNothingReviewed();
    }

    // ---------------------------------------------------------------- who the dialog offers the buttons to

    @Test
    void reviewButtonsAreOfferedToOtherOwnersAndMembers() throws Exception {
        as(BOB, get("/api/tasks/{id}/reviews", MOCKUPS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canReview").value(true))
                .andExpect(jsonPath("$.reviewNote").isEmpty())
                .andExpect(jsonPath("$.reviews").isEmpty());
    }

    @Test
    void theAssigneeIsToldSomeoneElseMustReview() throws Exception {
        as(KADEN, get("/api/tasks/{id}/reviews", MOCKUPS))
                .andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviewNote").value(ReviewService.OWN_TASK));
    }

    @Test
    void nobodyIsOfferedTheButtonsOutsideReviewOrAsAViewer() throws Exception {
        as(BOB, get("/api/tasks/{id}/reviews", LOGIN_PAGE))
                .andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviewNote").isEmpty());
        as(KADEN, get("/api/tasks/{id}/reviews", LOGIN_PAGE))
                .andExpect(jsonPath("$.reviewNote").isEmpty());
        as(CARA, get("/api/tasks/{id}/reviews", MOCKUPS))
                .andExpect(jsonPath("$.canReview").value(false))
                .andExpect(jsonPath("$.reviewNote").isEmpty());
    }

    // ---------------------------------------------------------------- the whole loop

    @Test
    void sentBackRestartedAndApproved() throws Exception {
        requestChanges(BOB, MOCKUPS, "{\"note\":\"Add the mobile layout\"}").andExpect(status().isOk());
        move(KADEN, MOCKUPS, "in_progress").andExpect(jsonPath("$.task.assignee").value("kaden"));
        move(KADEN, MOCKUPS, "review").andExpect(status().isOk());
        approve(BOB, MOCKUPS).andExpect(jsonPath("$.task.status").value("done"));

        assertThat(jdbc.sql("SELECT decision FROM task_review WHERE task_id = 13 ORDER BY id")
                .query(String.class).list()).containsExactly("request_changes", "approve");
        as(BOB, get("/api/tasks/{id}/reviews", MOCKUPS)).andExpect(jsonPath("$.reviews.length()").value(2));
    }

    // ---------------------------------------------------------------- helpers

    private void assertNothingReviewed() {
        assertThat(reviewCount()).isZero();
        assertThat(taskRow(MOCKUPS).get("status")).isEqualTo("review");
        assertThat(taskRow(MOCKUPS).get("assignee_id")).isEqualTo(KADEN);
        assertThat(actions()).isEmpty();
    }

    private int reviewCount() {
        return jdbc.sql("SELECT COUNT(*) FROM task_review").query(Integer.class).single();
    }

    private Map<String, Object> reviewRow() {
        return jdbc.sql("SELECT task_id, reviewer_id, decision, notes FROM task_review").query().singleRow();
    }

    private List<String> actions() {
        return jdbc.sql("SELECT action FROM activity_log ORDER BY id").query(String.class).list();
    }

    private Map<String, Object> taskRow(int taskId) {
        return jdbc.sql("SELECT status, position, assignee_id FROM task WHERE id = :id")
                .param("id", taskId)
                .query().singleRow();
    }

    private ResultActions move(int userId, int taskId, String status) throws Exception {
        return as(userId, post("/api/tasks/{id}/move", taskId).contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"" + status + "\"}"));
    }

    private ResultActions edit(int userId, int taskId, String json) throws Exception {
        return as(userId, put("/api/tasks/{id}", taskId).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions approve(int userId, int taskId) throws Exception {
        return as(userId, post("/api/tasks/{id}/approve", taskId));
    }

    private ResultActions requestChanges(int userId, int taskId, String json) throws Exception {
        return as(userId, post("/api/tasks/{id}/request-changes", taskId)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }
}
