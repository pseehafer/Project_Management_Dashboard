package com.pmd.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.jayway.jsonpath.JsonPath;
import com.pmd.auth.SessionCurrentUserProvider;
import com.pmd.files.storage.FileStorage;

/** The Collaborators page: a project's team, and adding, re-roling and removing people (spec §5.2, §5.3). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class MemberApiTest {

    static final int KADEN = 1; // owner of Alpha and Gamma
    static final int BOB = 2;   // member of Alpha, owner of Beta
    static final int CARA = 3;  // viewer of Alpha
    static final int DAVE = 4;  // in no project

    static final int ALPHA = 1;
    static final int BETA = 2;
    static final int GAMMA = 3;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    @Autowired
    FileStorage storage;

    @Autowired
    PlatformTransactionManager transactions;

    // ---------------------------------------------------------------- the team

    @Test
    void teamListsOwnerFirstThenByNameAndMarksYou() throws Exception {
        as(BOB, get(members(ALPHA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(3))
                .andExpect(jsonPath("$[0].username").value("kaden"))
                .andExpect(jsonPath("$[0].role").value("owner"))
                .andExpect(jsonPath("$[0].you").value(false))
                .andExpect(jsonPath("$[1].username").value("bob"))
                .andExpect(jsonPath("$[1].you").value(true))
                .andExpect(jsonPath("$[2].username").value("cara"))
                .andExpect(jsonPath("$[2].role").value("viewer"));
    }

    @Test
    void teamIsHiddenFromNonMembers() throws Exception {
        as(DAVE, get(members(ALPHA))).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- adding

    @Test
    void ownerAddsDaveAsViewer() throws Exception {
        add(KADEN, ALPHA, "{\"userId\":4,\"role\":\"viewer\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Dave Outsider added to Alpha as Viewer"))
                .andExpect(jsonPath("$.member.userId").value(DAVE))
                .andExpect(jsonPath("$.member.role").value("viewer"))
                .andExpect(jsonPath("$.member.you").value(false));

        assertThat(roleOf(ALPHA, DAVE)).isEqualTo("viewer");
        assertThat(actions(ALPHA)).contains("member_added");
    }

    @Test
    void roleDefaultsToEditor() throws Exception {
        add(KADEN, ALPHA, "{\"userId\":4}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.member.role").value("member"))
                .andExpect(jsonPath("$.message").value(Matchers.endsWith("as Editor")));
    }

    @Test
    void addedPersonSeesTheProject() throws Exception {
        add(KADEN, ALPHA, "{\"userId\":4,\"role\":\"viewer\"}").andExpect(status().isCreated());
        as(DAVE, get("/api/projects"))
                .andExpect(jsonPath("$[?(@.name == 'Alpha')].role").value(Matchers.contains("viewer")));
    }

    @Test
    void onlyTheOwnerCanAdd() throws Exception {
        add(BOB, ALPHA, "{\"userId\":4}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Only the project's owner can manage collaborators"));
        add(CARA, ALPHA, "{\"userId\":4}").andExpect(status().isForbidden());
        add(DAVE, ALPHA, "{\"userId\":4}").andExpect(status().isNotFound());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM project_member WHERE user_id = 4")
                .query(Integer.class).single()).isZero();
    }

    @Test
    void addingAnExistingMemberIs409() throws Exception {
        add(KADEN, ALPHA, "{\"userId\":2}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ALREADY_MEMBER"))
                .andExpect(jsonPath("$.message").value("Bob Member is already in Alpha"));
    }

    @Test
    void addingYourselfOrNobody() throws Exception {
        expectBadRequest(add(KADEN, ALPHA, "{\"userId\":1}"), "INVALID_COLLABORATOR");
        expectBadRequest(add(KADEN, ALPHA, "{\"userId\":999}"), "COLLABORATOR_NOT_FOUND");
        expectBadRequest(add(KADEN, ALPHA, "{}"), "COLLABORATOR_NOT_FOUND");
        expectBadRequest(as(KADEN, post(members(ALPHA))), "INVALID_REQUEST");
    }

    @Test
    void ownerRoleCantBeGiven() throws Exception {
        expectBadRequest(add(KADEN, ALPHA, "{\"userId\":4,\"role\":\"owner\"}"), "INVALID_ROLE");
        expectBadRequest(add(KADEN, ALPHA, "{\"userId\":4,\"role\":\"admin\"}"), "INVALID_ROLE");
    }

    @Test
    void projectHasACapOf50Collaborators() throws Exception {
        for (int id = 500; id < 548; id++) {
            insertUser(id);
            jdbc.sql("INSERT INTO project_member (project_id, user_id, role) VALUES (1, :id, 'member')")
                    .param("id", id).update();
        }
        expectBadRequest(add(KADEN, ALPHA, "{\"userId\":4}"), "TOO_MANY_COLLABORATORS");
    }

    // ---------------------------------------------------------------- changing roles

    @Test
    void ownerChangesCaraToEditor() throws Exception {
        changeRole(KADEN, CARA, "{\"role\":\"editor\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Cara Viewer is now an Editor on Alpha"))
                .andExpect(jsonPath("$.member.role").value("member"));

        assertThat(roleOf(ALPHA, CARA)).isEqualTo("member");
        assertThat(actions(ALPHA)).contains("member_role_changed");
    }

    @Test
    void sameRoleIsANoOp() throws Exception {
        changeRole(KADEN, CARA, "{\"role\":\"viewer\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Cara Viewer is already a Viewer on Alpha"));
        assertThat(actions(ALPHA)).doesNotContain("member_role_changed");
    }

    @Test
    void changingRoleNeedsARole() throws Exception {
        expectBadRequest(changeRole(KADEN, CARA, "{}"), "INVALID_ROLE");
        expectBadRequest(changeRole(KADEN, CARA, "{\"role\":\"  \"}"), "INVALID_ROLE");
        expectBadRequest(changeRole(KADEN, CARA, "{\"role\":\"owner\"}"), "INVALID_ROLE");
        expectBadRequest(as(KADEN, patch(member(ALPHA, CARA))), "INVALID_REQUEST");
        assertThat(roleOf(ALPHA, CARA)).isEqualTo("viewer");
    }

    @Test
    void ownersRoleCantChange() throws Exception {
        expectBadRequest(changeRole(KADEN, KADEN, "{\"role\":\"viewer\"}"), "CANNOT_CHANGE_OWNER");
        assertThat(roleOf(ALPHA, KADEN)).isEqualTo("owner");
    }

    @Test
    void changingSomeoneWhoLeftIs404() throws Exception {
        changeRole(KADEN, DAVE, "{\"role\":\"editor\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("MEMBER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("That person isn't in this project"));
    }

    @Test
    void onlyTheOwnerCanChangeOrRemove() throws Exception {
        changeRole(BOB, CARA, "{\"role\":\"editor\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Only the project's owner can manage collaborators"));
        as(BOB, delete(member(ALPHA, CARA))).andExpect(status().isForbidden());
        as(DAVE, delete(member(ALPHA, BOB))).andExpect(status().isNotFound());
        assertThat(roleOf(ALPHA, CARA)).isEqualTo("viewer");
        assertThat(roleOf(ALPHA, BOB)).isEqualTo("member");
    }

    // ---------------------------------------------------------------- removing and leaving

    @Test
    void ownerRemovesBob() throws Exception {
        as(KADEN, delete(member(ALPHA, BOB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Bob Member removed from Alpha"));
        assertThat(roleOf(ALPHA, BOB)).isNull();
        assertThat(actions(ALPHA)).contains("member_removed");
    }

    @Test
    void removingSomeoneNotInTheProjectIs404() throws Exception {
        as(KADEN, delete(member(ALPHA, DAVE)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("MEMBER_NOT_FOUND"));
    }

    @Test
    void removedMembersTasksGoBackToToDo() throws Exception {
        jdbc.sql("""
                INSERT INTO task (id, project_id, name, status, position, assignee_id, created_by)
                VALUES (14, 1, 'Finished', 'done', 0, 2, 1)
                """).update();

        as(KADEN, delete(member(ALPHA, BOB))).andExpect(status().isOk());

        assertThat(task(10)).isEqualTo("todo 1 null");
        assertThat(task(11)).isEqualTo("todo 0 null");
        assertThat(task(12)).isEqualTo("in_progress 0 1");
        assertThat(task(14)).isEqualTo("done 0 null");
        assertThat(jdbc.sql("SELECT action FROM activity_log WHERE task_id = 10").query(String.class).list())
                .contains("task_moved");
    }

    @Test
    void removedMembersFilesUnlock() throws Exception {
        String body = as(BOB, multipart("/api/folders/100/files")
                .file(new MockMultipartFile("files", "notes.txt", "text/plain", "hi".getBytes(StandardCharsets.UTF_8)))
                .param("taskId", "10"))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        int fileId = JsonPath.read(body, "$.files[0].id");
        String rename = "{\"name\":\"renamed.txt\"}";
        asJson(KADEN, patch("/api/files/" + fileId), rename).andExpect(status().isLocked());

        as(KADEN, delete(member(ALPHA, BOB))).andExpect(status().isOk());

        asJson(KADEN, patch("/api/files/" + fileId), rename).andExpect(status().isOk());
    }

    @Test
    void removedMemberLosesBoardAndFiles() throws Exception {
        as(KADEN, delete(member(ALPHA, BOB))).andExpect(status().isOk());
        as(BOB, get("/api/projects/1/tasks")).andExpect(status().isNotFound());
        as(BOB, get("/api/folders/100")).andExpect(status().isNotFound());
    }

    @Test
    void downgradeToViewerReleasesTasks() throws Exception {
        changeRole(KADEN, BOB, "{\"role\":\"viewer\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Bob Member is now a Viewer on Alpha"));
        assertThat(task(10)).isEqualTo("todo 1 null");
    }

    @Test
    void memberLeaves() throws Exception {
        as(BOB, delete(member(ALPHA, BOB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("You left Alpha"));
        assertThat(roleOf(ALPHA, BOB)).isNull();
        assertThat(actions(ALPHA)).contains("member_left");
        assertThat(task(10)).isEqualTo("todo 1 null");
    }

    @Test
    void ownerCannotLeave() throws Exception {
        as(KADEN, delete(member(ALPHA, KADEN)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("OWNER_CANNOT_LEAVE"))
                .andExpect(jsonPath("$.message").value("Owners can't leave their own project"));
        assertThat(roleOf(ALPHA, KADEN)).isEqualTo("owner");
    }

    @Test
    void viewerCanLeave() throws Exception {
        as(CARA, delete(member(ALPHA, CARA))).andExpect(status().isOk());
        assertThat(roleOf(ALPHA, CARA)).isNull();
    }

    // ---------------------------------------------------------------- two requests at the same time
    // Each test holds a transaction open in this thread (standing in for the other request) while a
    // second thread sends the real request, then commits and checks what the request saw.

    @Test
    void addsAtTheSameTimeStillRespectTheCap() throws Exception {
        for (int id = 500; id < 548; id++) {
            insertUser(id);
            if (id < 547) {
                jdbc.sql("INSERT INTO project_member (project_id, user_id, role) VALUES (1, :id, 'member')")
                        .param("id", id).update();
            }
        } // Alpha now has 49 collaborators; user 547 is about to become the 50th in another request.

        MvcResult result = whileHolding(() -> {
            jdbc.sql("SELECT id FROM project WHERE id = 1 FOR UPDATE").query(Integer.class).single();
            jdbc.sql("INSERT INTO project_member (project_id, user_id, role) VALUES (1, 547, 'member')").update();
        }, () -> add(KADEN, ALPHA, "{\"userId\":4}").andReturn());

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("TOO_MANY_COLLABORATORS");
        assertThat(roleOf(ALPHA, DAVE)).isNull();
    }

    @Test
    void removalWaitsForAnAssignmentInProgress() throws Exception {
        MvcResult result = whileHolding(() -> {
            // An editor saving the Edit dialog: checks bob can be assigned, then assigns him task 11.
            jdbc.sql("SELECT role FROM project_member WHERE project_id = 1 AND user_id = 2 FOR UPDATE")
                    .query(String.class).single();
            jdbc.sql("UPDATE task SET assignee_id = 2, status = 'in_progress', position = 2 WHERE id = 11").update();
        }, () -> as(KADEN, delete(member(ALPHA, BOB))).andReturn());

        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(task(11)).startsWith("todo ").endsWith(" null");
    }

    @Test
    void assignmentWaitsForARemovalInProgress() throws Exception {
        MvcResult result = whileHolding(() -> jdbc.sql(
                "DELETE FROM project_member WHERE project_id = 1 AND user_id = 2").update(),
                () -> asJson(KADEN, put("/api/tasks/11"),
                        "{\"name\":\"Write report\",\"status\":\"in_progress\",\"assigneeId\":2}").andReturn());

        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(result.getResponse().getContentAsString()).contains("INVALID_ASSIGNEE");
        assertThat(task(11)).isEqualTo("todo 0 null");
    }

    // ---------------------------------------------------------------- collaborators and profile cards

    @Test
    void collaboratorsListsPeopleYouShareProjectsWith() throws Exception {
        as(KADEN, get("/api/collaborators"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(2))
                .andExpect(jsonPath("$[0].username").value("bob"))
                .andExpect(jsonPath("$[0].name").value("Bob Member"))
                .andExpect(jsonPath("$[0].email").doesNotExist())
                .andExpect(jsonPath("$[0].projects.length()").value(1))
                .andExpect(jsonPath("$[0].projects[0].projectId").value(ALPHA))
                .andExpect(jsonPath("$[0].projects[0].projectName").value("Alpha"))
                .andExpect(jsonPath("$[0].projects[0].role").value("member"))
                .andExpect(jsonPath("$[0].projects[0].youOwn").value(true))
                .andExpect(jsonPath("$[1].username").value("cara"))
                .andExpect(jsonPath("$[1].projects[0].role").value("viewer"));
    }

    @Test
    void collaboratorsShowsOthersOwnership() throws Exception {
        as(BOB, get("/api/collaborators"))
                .andExpect(jsonPath("$[?(@.username == 'kaden')].projects[0].role").value(Matchers.contains("owner")))
                .andExpect(jsonPath("$[?(@.username == 'kaden')].projects[0].youOwn").value(Matchers.contains(false)));
    }

    @Test
    void daveHasNoCollaboratorsUntilAdded() throws Exception {
        as(DAVE, get("/api/collaborators")).andExpect(jsonPath("$.length()").value(0));
        add(KADEN, ALPHA, "{\"userId\":4}").andExpect(status().isCreated());
        as(DAVE, get("/api/collaborators")).andExpect(jsonPath("$.length()").value(3));
    }

    @Test
    void collaboratorsNeedASignIn() throws Exception {
        mvc.perform(get("/api/collaborators")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/collaborators/2")).andExpect(status().isUnauthorized());
    }

    @Test
    void profileCardHasNoEmail() throws Exception {
        as(KADEN, get("/api/collaborators/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(BOB))
                .andExpect(jsonPath("$.username").value("bob"))
                .andExpect(jsonPath("$.name").value("Bob Member"))
                .andExpect(jsonPath("$.email").doesNotExist())
                .andExpect(jsonPath("$.sharedProjects.length()").value(1))
                .andExpect(jsonPath("$.sharedProjects[0].projectName").value("Alpha"))
                .andExpect(jsonPath("$.sharedProjects[0].role").value("member"));
    }

    @Test
    void profileCardOfAStranger() throws Exception {
        as(DAVE, get("/api/collaborators/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value("bob"))
                .andExpect(jsonPath("$.sharedProjects.length()").value(0));
    }

    @Test
    void profileCardOfNobody() throws Exception {
        as(KADEN, get("/api/collaborators/999"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("USER_NOT_FOUND"))
                .andExpect(jsonPath("$.message").value("User not found"));
    }

    // ---------------------------------------------------------------- helpers

    @AfterEach
    void removeStoredFiles() {
        storage.deleteProject(ALPHA);
    }

    private void insertUser(int id) {
        jdbc.sql("""
                INSERT INTO user (id, name, username, email, password_hash)
                VALUES (:id, :name, :username, :email, 'not-a-real-hash')
                """)
                .param("id", id).param("name", "User " + id).param("username", "user" + id)
                .param("email", "user" + id + "@test.local").update();
    }

    /**
     * Runs {@code other} in a transaction, sends {@code request} from a second thread while that
     * transaction is still open, checks the request had to wait for it, then commits.
     */
    private MvcResult whileHolding(Runnable other, Callable<MvcResult> request) throws Exception {
        CompletableFuture<MvcResult> sent = new CompletableFuture<>();
        new TransactionTemplate(transactions).executeWithoutResult(tx -> {
            other.run();
            Thread thread = new Thread(() -> {
                try {
                    sent.complete(request.call());
                } catch (Exception e) {
                    sent.completeExceptionally(e);
                }
            });
            thread.start();
            try {
                Thread.sleep(400);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            assertThat(sent).as("the request should wait for the other transaction").isNotDone();
        });
        return sent.get(10, TimeUnit.SECONDS);
    }

    private static String members(int projectId) {
        return "/api/projects/" + projectId + "/members";
    }

    private static String member(int projectId, int userId) {
        return members(projectId) + "/" + userId;
    }

    private ResultActions changeRole(int ownerId, int userId, String json) throws Exception {
        return asJson(ownerId, patch(member(ALPHA, userId)), json);
    }

    /** "status position assigneeId" of a task. */
    private String task(int taskId) {
        return jdbc.sql("SELECT status, position, assignee_id FROM task WHERE id = :id").param("id", taskId)
                .query((rs, row) -> rs.getString("status") + " " + rs.getInt("position") + " "
                        + rs.getObject("assignee_id", Integer.class))
                .single();
    }

    private ResultActions add(int userId, int projectId, String json) throws Exception {
        return asJson(userId, post(members(projectId)), json);
    }

    private static void expectBadRequest(ResultActions result, String code) throws Exception {
        result.andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(code))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    private String roleOf(int projectId, int userId) {
        return jdbc.sql("SELECT role FROM project_member WHERE project_id = :p AND user_id = :u")
                .param("p", projectId).param("u", userId).query(String.class).optional().orElse(null);
    }

    private List<String> actions(int projectId) {
        return jdbc.sql("SELECT action FROM activity_log WHERE project_id = :p").param("p", projectId)
                .query(String.class).list();
    }

    private ResultActions asJson(int userId, AbstractMockHttpServletRequestBuilder<?> request, String json)
            throws Exception {
        return as(userId, request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }
}
