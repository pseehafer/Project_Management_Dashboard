package com.pmd.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

/** Creating a task from the Kanban board's "+ Add Task" dialog (Req 2, TC-04). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class TaskApiTest {

    static final int KADEN = 1; // owner of Alpha and Gamma
    static final int BOB = 2; // member of Alpha
    static final int CARA = 3; // viewer of Alpha
    static final int DAVE = 4; // in no project

    static final int ALPHA = 1; // its only To Do task is 11, at position 0
    static final int GAMMA = 3; // no tasks

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    // ---------------------------------------------------------------- creating

    @Test
    void ownerCreatesATodoTask() throws Exception {
        String body = create(KADEN, ALPHA, """
                {"name":"Test_Task1","description":"A test task"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Task created successfully"))
                .andExpect(jsonPath("$.task.id").isNumber())
                .andExpect(jsonPath("$.task.name").value("Test_Task1"))
                .andExpect(jsonPath("$.task.description").value("A test task"))
                .andExpect(jsonPath("$.task.status").value("todo"))
                .andExpect(jsonPath("$.task.assigneeId").isEmpty())
                .andExpect(jsonPath("$.task.assignee").isEmpty())
                .andExpect(jsonPath("$.task.fileCount").value(0))
                .andReturn().getResponse().getContentAsString();
        int taskId = JsonPath.read(body, "$.task.id");

        Map<String, Object> row = taskRow(taskId);
        assertThat(row.get("project_id")).isEqualTo(ALPHA);
        assertThat(row.get("status")).isEqualTo("todo");
        assertThat(row.get("assignee_id")).isNull();
        assertThat(row.get("created_by")).isEqualTo(KADEN);
    }

    @Test
    void memberCanCreate() throws Exception {
        String body = create(BOB, ALPHA, """
                {"name":"Bob's task"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.name").value("Bob's task"))
                .andExpect(jsonPath("$.task.description").isEmpty())
                .andReturn().getResponse().getContentAsString();
        int taskId = JsonPath.read(body, "$.task.id");

        Map<String, Object> row = taskRow(taskId);
        assertThat(row.get("created_by")).isEqualTo(BOB);
        assertThat(row.get("description")).isNull();
    }

    @Test
    void newTaskGoesAfterTheExistingTodoTasks() throws Exception {
        create(KADEN, ALPHA, """
                {"name":"Second"}""")
                .andExpect(jsonPath("$.task.position").value(1));
        create(KADEN, ALPHA, """
                {"name":"Third"}""")
                .andExpect(jsonPath("$.task.position").value(2));
    }

    @Test
    void firstTaskInAnEmptyProjectIsAtPositionZero() throws Exception {
        create(KADEN, GAMMA, """
                {"name":"First"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.position").value(0));
    }

    @Test
    void nameIsTrimmedAndABlankDescriptionIsStoredAsNull() throws Exception {
        String body = create(KADEN, ALPHA, """
                {"name":"  Write tests  ","description":"   "}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.name").value("Write tests"))
                .andExpect(jsonPath("$.task.description").isEmpty())
                .andReturn().getResponse().getContentAsString();
        int taskId = JsonPath.read(body, "$.task.id");

        Map<String, Object> row = taskRow(taskId);
        assertThat(row.get("name")).isEqualTo("Write tests");
        assertThat(row.get("description")).isNull();
    }

    @Test
    void descriptionIsTrimmed() throws Exception {
        create(KADEN, ALPHA, """
                {"name":"T","description":"  Some detail  "}""")
                .andExpect(jsonPath("$.task.description").value("Some detail"));
    }

    @Test
    void longestNameAndDescriptionAreAccepted() throws Exception {
        create(KADEN, ALPHA, "{\"name\":\"" + "n".repeat(100) + "\",\"description\":\"" + "d".repeat(1000) + "\"}")
                .andExpect(status().isCreated());
    }

    // ---------------------------------------------------------------- invalid input

    @Test
    void missingNameIs400() throws Exception {
        create(KADEN, ALPHA, """
                {"description":"No name"}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Give the task a name"));
        assertThat(taskCount()).isEqualTo(5);
    }

    @Test
    void blankNameIs400() throws Exception {
        create(KADEN, ALPHA, """
                {"name":"   "}""")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Give the task a name"));
    }

    @Test
    void nameOver100CharactersIs400() throws Exception {
        create(KADEN, ALPHA, "{\"name\":\"" + "n".repeat(101) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Task names can be at most 100 characters"));
    }

    @Test
    void descriptionOver1000CharactersIs400() throws Exception {
        create(KADEN, ALPHA, "{\"name\":\"T\",\"description\":\"" + "d".repeat(1001) + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Descriptions can be at most 1000 characters"));
        assertThat(taskCount()).isEqualTo(5);
    }

    @Test
    void missingBodyIs400() throws Exception {
        as(KADEN, post("/api/projects/{id}/tasks", ALPHA))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value("Missing task details"));
    }

    // ---------------------------------------------------------------- access

    @Test
    void viewerIs403() throws Exception {
        create(CARA, ALPHA, """
                {"name":"Nope"}""")
                .andExpect(status().isForbidden());
        assertNothingWritten();
    }

    @Test
    void outsiderIs404() throws Exception {
        create(DAVE, ALPHA, """
                {"name":"Nope"}""")
                .andExpect(status().isNotFound());
        assertNothingWritten();
    }

    /** People who can't add tasks learn nothing from the form: the access answer comes first. */
    @Test
    void accessIsCheckedBeforeTheForm() throws Exception {
        create(CARA, ALPHA, """
                {"name":"   "}""")
                .andExpect(status().isForbidden());
        as(DAVE, post("/api/projects/{id}/tasks", ALPHA))
                .andExpect(status().isNotFound());
        assertNothingWritten();
    }

    @Test
    void notSignedInIs401() throws Exception {
        mvc.perform(post("/api/projects/{id}/tasks", ALPHA)
                .contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"Nope\"}"))
                .andExpect(status().isUnauthorized());
        assertNothingWritten();
    }

    // ---------------------------------------------------------------- side effects

    @Test
    void creatingLogsTaskCreated() throws Exception {
        String body = create(BOB, ALPHA, """
                {"name":"Logged"}""")
                .andReturn().getResponse().getContentAsString();
        int taskId = JsonPath.read(body, "$.task.id");

        Map<String, Object> log = jdbc.sql("SELECT user_id, project_id, task_id, action FROM activity_log")
                .query().singleRow();
        assertThat(log.get("user_id")).isEqualTo(BOB);
        assertThat(log.get("project_id")).isEqualTo(ALPHA);
        assertThat(log.get("task_id")).isEqualTo(taskId);
        assertThat(log.get("action")).isEqualTo("task_created");
    }

    @Test
    void newTaskShowsUpOnTheBoard() throws Exception {
        create(KADEN, ALPHA, """
                {"name":"On the board"}""");
        as(BOB, get("/api/projects/{id}/tasks", ALPHA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(5))
                .andExpect(jsonPath("$[0].id").value(11))
                .andExpect(jsonPath("$[1].name").value("On the board"))
                .andExpect(jsonPath("$[1].status").value("todo"));
    }

    // ---------------------------------------------------------------- helpers

    /** The task's row. Column names are case-insensitive. */
    private Map<String, Object> taskRow(int taskId) {
        return jdbc.sql("SELECT project_id, name, description, status, assignee_id, created_by FROM task WHERE id = :id")
                .param("id", taskId)
                .query().singleRow();
    }

    private void assertNothingWritten() {
        assertThat(taskCount()).isEqualTo(5);
        assertThat(jdbc.sql("SELECT COUNT(*) FROM activity_log").query(Integer.class).single()).isZero();
    }

    private int taskCount() {
        return jdbc.sql("SELECT COUNT(*) FROM task").query(Integer.class).single();
    }

    private ResultActions create(int userId, int projectId, String json) throws Exception {
        return as(userId, post("/api/projects/{id}/tasks", projectId)
                .contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }
}
