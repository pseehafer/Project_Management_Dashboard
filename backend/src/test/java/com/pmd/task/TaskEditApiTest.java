package com.pmd.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;

import com.jayway.jsonpath.JsonPath;
import com.pmd.ConcurrentRequests;
import com.pmd.auth.SessionCurrentUserProvider;

/**
 * Editing, moving and deleting tasks on the Kanban board (Req 2 and 3), and the assignee list.
 * Alpha's board in the fixture: To Do [11], In Progress [10 (bob), 12 (kaden)], Review [13 (kaden)], Done [].
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class TaskEditApiTest {

    static final int KADEN = 1; // owner of Alpha
    static final int BOB = 2; // member of Alpha, owner of Beta
    static final int CARA = 3; // viewer of Alpha
    static final int DAVE = 4; // in no project

    static final int ALPHA = 1;
    static final int DESIGN_DATABASE = 10; // Alpha, in_progress 0, bob
    static final int WRITE_REPORT = 11; // Alpha, todo 0, unassigned
    static final int LOGIN_PAGE = 12; // Alpha, in_progress 1, kaden
    static final int MOCKUPS = 13; // Alpha, review 0, kaden
    static final int BETA_TASK = 20; // Beta, todo 0

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    PlatformTransactionManager transactions;

    // ---------------------------------------------------------------- editing

    @Test
    void memberEditsNameDescriptionAndAssignee() throws Exception {
        edit(BOB, WRITE_REPORT, """
                {"name":"  Final report  ","description":" Ten pages ","status":"todo","assigneeId":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Task updated successfully"))
                .andExpect(jsonPath("$.task.id").value(WRITE_REPORT))
                .andExpect(jsonPath("$.task.name").value("Final report"))
                .andExpect(jsonPath("$.task.description").value("Ten pages"))
                .andExpect(jsonPath("$.task.assigneeId").value(KADEN))
                .andExpect(jsonPath("$.task.assignee").value("kaden"))
                .andExpect(jsonPath("$.board.length()").value(4));

        Map<String, Object> row = taskRow(WRITE_REPORT);
        assertThat(row.get("name")).isEqualTo("Final report");
        assertThat(row.get("description")).isEqualTo("Ten pages");
        assertThat(row.get("assignee_id")).isEqualTo(KADEN);
        assertThat(row.get("status")).isEqualTo("todo");
        assertThat(actions()).containsExactly("task_edited");
    }

    @Test
    void nullAssigneeUnassignsAndBlankDescriptionClearsIt() throws Exception {
        jdbc.sql("UPDATE task SET description = 'Old' WHERE id = 10").update();
        edit(KADEN, DESIGN_DATABASE, """
                {"name":"Design database","description":"  ","status":"in_progress","assigneeId":null}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assigneeId").isEmpty())
                .andExpect(jsonPath("$.task.description").isEmpty());
        assertThat(taskRow(DESIGN_DATABASE).get("assignee_id")).isNull();
        assertThat(taskRow(DESIGN_DATABASE).get("description")).isNull();
    }

    @Test
    void newStatusPutsTheCardAtTheBottomOfThatColumn() throws Exception {
        edit(KADEN, LOGIN_PAGE, """
                {"name":"Login page","status":"review","assigneeId":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.status").value("review"))
                .andExpect(jsonPath("$.task.position").value(1));
        assertThat(column("review")).containsExactly(MOCKUPS, LOGIN_PAGE);
        assertThat(column("in_progress")).containsExactly(DESIGN_DATABASE);
        assertThat(actions()).containsExactly("task_moved");
    }

    @Test
    void changingTextAndStatusLogsBoth() throws Exception {
        edit(KADEN, LOGIN_PAGE, """
                {"name":"Login page v2","status":"review","assigneeId":1}""")
                .andExpect(status().isOk());
        assertThat(column("review")).containsExactly(MOCKUPS, LOGIN_PAGE);
        assertThat(actions()).containsExactly("task_edited", "task_moved");
    }

    @Test
    void missingStatusKeepsTheColumn() throws Exception {
        edit(KADEN, LOGIN_PAGE, """
                {"name":"Login page","assigneeId":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.status").value("in_progress"))
                .andExpect(jsonPath("$.task.position").value(1));
        assertNothingWritten();
    }

    @Test
    void savingWithoutChangesWritesNothing() throws Exception {
        edit(KADEN, MOCKUPS, """
                {"name":"Mockups","status":"review","assigneeId":1}""")
                .andExpect(status().isOk());
        assertNothingWritten();
    }

    @Test
    void keepingAnAssigneeWhoIsNoLongerAMemberIsAllowed() throws Exception {
        jdbc.sql("UPDATE project_member SET role = 'viewer' WHERE project_id = 1 AND user_id = 2").update();
        edit(KADEN, DESIGN_DATABASE, """
                {"name":"Renamed","status":"in_progress","assigneeId":2}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").value("bob"));
    }

    @Test
    void viewersOutsidersAndUnknownUsersCantBeAssigned() throws Exception {
        for (int assignee : new int[] { CARA, DAVE, 999 }) {
            edit(KADEN, WRITE_REPORT, "{\"name\":\"Write report\",\"assigneeId\":" + assignee + "}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("INVALID_ASSIGNEE"))
                    .andExpect(jsonPath("$.message").value("Only the project's owner and members can be assigned tasks"));
        }
        assertNothingWritten();
    }

    @Test
    void invalidEditsAre400() throws Exception {
        edit(KADEN, WRITE_REPORT, """
                {"name":"   "}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Give the task a name"));
        edit(KADEN, WRITE_REPORT, "{\"name\":\"T\",\"description\":\"" + "d".repeat(1001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_DESCRIPTION"));
        edit(KADEN, WRITE_REPORT, """
                {"name":"T","status":"blocked"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_STATUS"))
                .andExpect(jsonPath("$.message").value("Choose To Do, In Progress, Review or Done"));
        as(KADEN, put("/api/tasks/{id}", WRITE_REPORT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing task details"));
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- moving

    @Test
    void moveToAnotherColumnAtAPosition() throws Exception {
        move(BOB, WRITE_REPORT, """
                {"status":"in_progress","position":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Task moved to In Progress"))
                .andExpect(jsonPath("$.task.status").value("in_progress"))
                .andExpect(jsonPath("$.task.position").value(1))
                .andExpect(jsonPath("$.board[0].id").value(DESIGN_DATABASE))
                .andExpect(jsonPath("$.board[1].id").value(WRITE_REPORT))
                .andExpect(jsonPath("$.board[2].id").value(LOGIN_PAGE));
        assertThat(column("in_progress")).containsExactly(DESIGN_DATABASE, WRITE_REPORT, LOGIN_PAGE);
        assertThat(positions("in_progress")).containsExactly(0, 1, 2);
        assertThat(column("todo")).isEmpty();
    }

    @Test
    void reorderWithinAColumn() throws Exception {
        move(KADEN, LOGIN_PAGE, """
                {"status":"in_progress","position":0}""")
                .andExpect(status().isOk());
        assertThat(column("in_progress")).containsExactly(LOGIN_PAGE, DESIGN_DATABASE);
        assertThat(positions("in_progress")).containsExactly(0, 1);

        move(KADEN, LOGIN_PAGE, """
                {"status":"in_progress","position":1}""")
                .andExpect(status().isOk());
        assertThat(column("in_progress")).containsExactly(DESIGN_DATABASE, LOGIN_PAGE);
        assertThat(actions()).containsExactly("task_moved", "task_moved");
    }

    @Test
    void positionPastTheEndOrMissingGoesToTheBottom() throws Exception {
        move(KADEN, LOGIN_PAGE, """
                {"status":"review","position":99}""")
                .andExpect(jsonPath("$.task.position").value(1));
        move(KADEN, DESIGN_DATABASE, """
                {"status":"review"}""")
                .andExpect(jsonPath("$.task.position").value(2));
        assertThat(column("review")).containsExactly(MOCKUPS, LOGIN_PAGE, DESIGN_DATABASE);
        assertThat(positions("review")).containsExactly(0, 1, 2);
        assertThat(column("in_progress")).isEmpty();
    }

    // ---------------------------------------------------------------- who has the task after a move (Req 11)

    @Test
    void startingATaskGivesItToWhoeverMovedIt() throws Exception {
        move(BOB, WRITE_REPORT, """
                {"status":"in_progress"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assigneeId").value(BOB))
                .andExpect(jsonPath("$.task.assignee").value("bob"))
                .andExpect(jsonPath("$.board[?(@.id == 11)].assignee").value("bob"));
        assertThat(taskRow(WRITE_REPORT).get("assignee_id")).isEqualTo(BOB);
        assertThat(actions()).containsExactly("task_moved", "task_claimed");
    }

    @Test
    void startingATaskSomeoneWasPickedForKeepsThem() throws Exception {
        jdbc.sql("UPDATE task SET assignee_id = 1 WHERE id = 11").update();
        move(BOB, WRITE_REPORT, """
                {"status":"in_progress"}""")
                .andExpect(jsonPath("$.task.assignee").value("kaden"));
        assertThat(actions()).containsExactly("task_moved");
    }

    /** Two people starting the same card at once: the second waits, then is told someone else got there first. */
    @Test
    void secondPersonToStartACardAtTheSameTimeDoesNotGetIt() throws Exception {
        MvcResult result = ConcurrentRequests.whileHolding(transactions,
                // Kaden's move, not yet committed: the task is already his.
                () -> jdbc.sql("UPDATE task SET status = 'in_progress', position = 2, assignee_id = 1 WHERE id = 11").update(),
                () -> move(BOB, WRITE_REPORT, """
                        {"status":"in_progress"}""").andReturn());

        assertThat(result.getResponse().getStatus()).isEqualTo(409);
        assertThat(JsonPath.<String>read(result.getResponse().getContentAsString(), "$.error")).isEqualTo("TASK_CHANGED");
        assertThat(taskRow(WRITE_REPORT).get("assignee_id")).isEqualTo(KADEN);
        assertThat(column("in_progress")).containsExactly(DESIGN_DATABASE, LOGIN_PAGE, WRITE_REPORT);
        assertThat(actions()).isEmpty();
    }

    @Test
    void givingATaskBackToTodoClearsTheAssignee() throws Exception {
        move(KADEN, LOGIN_PAGE, """
                {"status":"todo","position":0}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assigneeId").isEmpty())
                .andExpect(jsonPath("$.task.assignee").isEmpty());
        assertThat(taskRow(LOGIN_PAGE).get("assignee_id")).isNull();
        assertThat(actions()).containsExactly("task_moved", "task_released");
    }

    @Test
    void sendingATaskForReviewKeepsTheAssignee() throws Exception {
        move(KADEN, DESIGN_DATABASE, """
                {"status":"review"}""")
                .andExpect(jsonPath("$.task.assignee").value("bob"));
        assertThat(taskRow(DESIGN_DATABASE).get("assignee_id")).isEqualTo(BOB);
        assertThat(actions()).containsExactly("task_moved");
    }

    @Test
    void reorderingSomeoneElsesTaskDoesNotTakeIt() throws Exception {
        move(KADEN, DESIGN_DATABASE, """
                {"status":"in_progress","position":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").value("bob"));
        assertThat(column("in_progress")).containsExactly(LOGIN_PAGE, DESIGN_DATABASE);
        assertThat(actions()).containsExactly("task_moved");
    }

    // ---------------------------------------------------------------- someone's work in progress (Protected Work)

    @Test
    void aMemberCantTakeSomeoneElsesTaskOutOfInProgress() throws Exception {
        String message = "kaden is working on \"Login page\": only they or the project owner can move it out of"
                + " In Progress or reassign it";
        for (String to : List.of("todo", "review")) {
            move(BOB, LOGIN_PAGE, "{\"status\":\"" + to + "\"}")
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.message").value(message));
        }
        for (String assignee : List.of("2", "null")) {
            edit(BOB, LOGIN_PAGE, "{\"name\":\"Login page\",\"status\":\"in_progress\",\"assigneeId\":" + assignee + "}")
                    .andExpect(status().isForbidden());
        }
        assertNothingWritten();
    }

    @Test
    void aMemberCanStillReorderAndRenameSomeoneElsesTask() throws Exception {
        move(BOB, LOGIN_PAGE, """
                {"status":"in_progress","position":0}""").andExpect(status().isOk());
        edit(BOB, LOGIN_PAGE, """
                {"name":"Login page v2","status":"in_progress","assigneeId":1}""").andExpect(status().isOk());
        assertThat(taskRow(LOGIN_PAGE).get("assignee_id")).isEqualTo(KADEN);
    }

    @Test
    void theAssigneeGivesTheirOwnTaskBack() throws Exception {
        move(BOB, DESIGN_DATABASE, """
                {"status":"todo"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").isEmpty());
    }

    @Test
    void theOwnerCanTakeAMembersTaskBack() throws Exception {
        move(KADEN, DESIGN_DATABASE, """
                {"status":"todo"}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").isEmpty());
        assertThat(actions()).containsExactly("task_moved", "task_released");
    }

    @Test
    void startingATaskInTheEditDialogWithNobodyPickedGivesItToTheSaver() throws Exception {
        edit(BOB, WRITE_REPORT, """
                {"name":"Write report","status":"in_progress","assigneeId":null}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").value("bob"));
        assertThat(actions()).containsExactly("task_edited", "task_moved");
    }

    @Test
    void someonePickedInTheEditDialogWinsWhenTheTaskStarts() throws Exception {
        edit(BOB, WRITE_REPORT, """
                {"name":"Write report","status":"in_progress","assigneeId":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").value("kaden"));
        assertThat(taskRow(WRITE_REPORT).get("assignee_id")).isEqualTo(KADEN);
    }

    @Test
    void givingATaskBackInTheEditDialogClearsTheAssignee() throws Exception {
        edit(KADEN, LOGIN_PAGE, """
                {"name":"Login page","status":"todo","assigneeId":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assigneeId").isEmpty());
        assertThat(taskRow(LOGIN_PAGE).get("assignee_id")).isNull();
    }

    @Test
    void movingToWhereItAlreadyIsWritesNothing() throws Exception {
        move(KADEN, LOGIN_PAGE, """
                {"status":"in_progress","position":1}""")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.position").value(1));
        move(KADEN, LOGIN_PAGE, """
                {"status":"in_progress"}""")
                .andExpect(status().isOk());
        assertNothingWritten();
    }

    @Test
    void invalidMovesAre400() throws Exception {
        move(KADEN, WRITE_REPORT, """
                {"status":"blocked","position":0}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_STATUS"));
        move(KADEN, WRITE_REPORT, """
                {"position":0}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_STATUS"));
        move(KADEN, WRITE_REPORT, """
                {"status":"done","position":-1}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_POSITION"))
                .andExpect(jsonPath("$.message").value("Position can't be negative"));
        as(KADEN, post("/api/tasks/{id}/move", WRITE_REPORT))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing where to move the task"));
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- deleting

    @Test
    void deleteDetachesFilesAndRenumbersTheColumn() throws Exception {
        jdbc.sql("""
                INSERT INTO project_file (id, project_id, folder_id, task_id, name, storage_key, uploaded_by)
                VALUES (500, 1, 100, 10, 'schema.sql', '00000000-0000-0000-0000-000000000500', 2)
                """).update();
        jdbc.sql("INSERT INTO activity_log (user_id, project_id, task_id, action) VALUES (1, 1, 10, 'task_created')").update();

        as(BOB, delete("/api/tasks/{id}", DESIGN_DATABASE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Task deleted"))
                .andExpect(jsonPath("$.board.length()").value(3))
                .andExpect(jsonPath("$.board[1].id").value(LOGIN_PAGE))
                .andExpect(jsonPath("$.board[1].position").value(0));

        assertThat(jdbc.sql("SELECT COUNT(*) FROM task WHERE id = 10").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT task_id FROM project_file WHERE id = 500").query().singleRow().get("task_id")).isNull();
        assertThat(column("in_progress")).containsExactly(LOGIN_PAGE);
        assertThat(positions("in_progress")).containsExactly(0);

        List<Map<String, Object>> log = jdbc.sql("SELECT user_id, task_id, action FROM activity_log ORDER BY id").query().listOfRows();
        assertThat(log).hasSize(2);
        assertThat(log.get(0).get("task_id")).isNull(); // the old entry stays, without the task
        assertThat(log.get(1).get("user_id")).isEqualTo(BOB);
        assertThat(log.get(1).get("task_id")).isNull();
        assertThat(log.get(1).get("action")).isEqualTo("task_deleted");
    }

    // ---------------------------------------------------------------- access

    @Test
    void viewerIs403ForEveryChange() throws Exception {
        edit(CARA, WRITE_REPORT, """
                {"name":"Nope"}""").andExpect(status().isForbidden());
        move(CARA, WRITE_REPORT, """
                {"status":"done"}""").andExpect(status().isForbidden());
        as(CARA, delete("/api/tasks/{id}", WRITE_REPORT)).andExpect(status().isForbidden());
        assertNothingWritten();
    }

    @Test
    void outsidersAndUnknownTasksAre404() throws Exception {
        for (int[] userAndTask : new int[][] { { DAVE, WRITE_REPORT }, { KADEN, BETA_TASK }, { KADEN, 999 } }) {
            int user = userAndTask[0];
            int task = userAndTask[1];
            edit(user, task, """
                    {"name":"Nope"}""").andExpect(status().isNotFound());
            move(user, task, """
                    {"status":"done"}""").andExpect(status().isNotFound());
            as(user, delete("/api/tasks/{id}", task)).andExpect(status().isNotFound());
        }
        assertNothingWritten();
    }

    /** People who can't change tasks learn nothing from the request body: the access answer comes first. */
    @Test
    void accessIsCheckedBeforeTheBody() throws Exception {
        edit(CARA, WRITE_REPORT, """
                {"name":"   "}""").andExpect(status().isForbidden());
        as(DAVE, post("/api/tasks/{id}/move", WRITE_REPORT)).andExpect(status().isNotFound());
        assertNothingWritten();
    }

    @Test
    void notSignedInIs401() throws Exception {
        mvc.perform(put("/api/tasks/{id}", WRITE_REPORT)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Nope\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/api/tasks/{id}/move", WRITE_REPORT)
                .contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"done\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/tasks/{id}", WRITE_REPORT)).andExpect(status().isUnauthorized());
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- assignees

    @Test
    void assigneesAreTheOwnerAndMembers() throws Exception {
        for (int user : new int[] { KADEN, CARA }) {
            as(user, get("/api/projects/{id}/assignees", ALPHA))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(2))
                    .andExpect(jsonPath("$[0].username").value("bob"))
                    .andExpect(jsonPath("$[0].name").value("Bob Member"))
                    .andExpect(jsonPath("$[1].id").value(KADEN))
                    .andExpect(jsonPath("$[1].username").value("kaden"));
        }
        as(DAVE, get("/api/projects/{id}/assignees", ALPHA)).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- helpers

    /** The fixture's tasks are untouched and nothing was logged. */
    private void assertNothingWritten() {
        assertThat(column("todo")).containsExactly(WRITE_REPORT);
        assertThat(column("in_progress")).containsExactly(DESIGN_DATABASE, LOGIN_PAGE);
        assertThat(column("review")).containsExactly(MOCKUPS);
        assertThat(column("done")).isEmpty();
        assertThat(taskRow(WRITE_REPORT).get("name")).isEqualTo("Write report");
        assertThat(taskRow(DESIGN_DATABASE).get("assignee_id")).isEqualTo(BOB);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM task").query(Integer.class).single()).isEqualTo(5);
        assertThat(actions()).isEmpty();
    }

    private List<Integer> column(String status) {
        return jdbc.sql("SELECT id FROM task WHERE project_id = 1 AND status = :status ORDER BY position, id")
                .param("status", status).query(Integer.class).list();
    }

    private List<Integer> positions(String status) {
        return jdbc.sql("SELECT position FROM task WHERE project_id = 1 AND status = :status ORDER BY position, id")
                .param("status", status).query(Integer.class).list();
    }

    private List<String> actions() {
        return jdbc.sql("SELECT action FROM activity_log ORDER BY id").query(String.class).list();
    }

    /** The task's row. Column names are case-insensitive. */
    private Map<String, Object> taskRow(int taskId) {
        return jdbc.sql("SELECT name, description, status, position, assignee_id FROM task WHERE id = :id")
                .param("id", taskId)
                .query().singleRow();
    }

    private ResultActions edit(int userId, int taskId, String json) throws Exception {
        return as(userId, put("/api/tasks/{id}", taskId).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions move(int userId, int taskId, String json) throws Exception {
        return as(userId, post("/api/tasks/{id}/move", taskId).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }
}
