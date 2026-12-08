package com.pmd.project;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
 * TC-02 (create a project) and TC-03 (add collaborators), plus the user search the form uses.
 * Data comes from fixture.sql: 1 alice, 2 bob, 3 cara, 4 dave (in no project).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
class ProjectApiTest {

    static final int ALICE = 1;
    static final int BOB = 2;
    static final int CARA = 3;
    static final int DAVE = 4;

    @Autowired
    MockMvc mvc;

    @Autowired
    JdbcClient jdbc;

    // ---------------------------------------------------------------- creating

    @Test
    void createWithJustANameMakesTheUserOwnerAndAddsARootFolder() throws Exception {
        String body = create(DAVE, """
                {"name":"  New Project 1  "}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.message").value("Project created successfully"))
                .andExpect(jsonPath("$.project.name").value("New Project 1"))
                .andExpect(jsonPath("$.project.description").isEmpty())
                .andExpect(jsonPath("$.project.visibility").value("private"))
                .andExpect(jsonPath("$.project.dueDate").isEmpty())
                .andExpect(jsonPath("$.project.role").value("owner"))
                .andExpect(jsonPath("$.project.ownerUsername").value("dave"))
                .andExpect(jsonPath("$.project.memberCount").value(1))
                .andExpect(jsonPath("$.project.rootFolderId").isNumber())
                .andReturn().getResponse().getContentAsString();
        int projectId = JsonPath.read(body, "$.project.id");

        assertThat(roleOf(projectId, DAVE)).isEqualTo("owner");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM folder WHERE root_project_id = :id").param("id", projectId)
                .query(Integer.class).single()).isEqualTo(1);
        as(DAVE, get("/api/projects/" + projectId + "/tree"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New Project 1"));
        assertThat(jdbc.sql("SELECT action FROM activity_log WHERE project_id = :id").param("id", projectId)
                .query(String.class).list()).containsExactly("project_created");
    }

    @Test
    void createSavesDescriptionVisibilityAndDueDate() throws Exception {
        create(ALICE, """
                {"name":"Capstone","description":"  Final project  ","visibility":"Public","dueDate":"2026-12-18"}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.project.description").value("Final project"))
                .andExpect(jsonPath("$.project.visibility").value("public"))
                .andExpect(jsonPath("$.project.dueDate").value("2026-12-18"));
    }

    @Test
    void collaboratorsGetTheRoleChosenForThem() throws Exception {
        String body = create(ALICE, """
                {"name":"Team project","collaborators":[
                    {"userId":2,"role":"editor"},
                    {"userId":3,"role":"viewer"}]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.project.memberCount").value(3))
                .andReturn().getResponse().getContentAsString();
        int projectId = JsonPath.read(body, "$.project.id");
        int rootFolderId = JsonPath.read(body, "$.project.rootFolderId");

        assertThat(roleOf(projectId, BOB)).isEqualTo("member");
        assertThat(roleOf(projectId, CARA)).isEqualTo("viewer");

        // They see it on their own Projects page, with their own role.
        as(BOB, get("/api/projects"))
                .andExpect(jsonPath("$[?(@.id == " + projectId + ")].role").value("member"));
        as(CARA, get("/api/projects"))
                .andExpect(jsonPath("$[?(@.id == " + projectId + ")].role").value("viewer"));

        // The existing filesystem rules apply: bob can add a folder, cara (viewer) can't.
        json(BOB, post("/api/folders"), "{\"parentId\":" + rootFolderId + ",\"name\":\"Docs\"}")
                .andExpect(status().isCreated());
        json(CARA, post("/api/folders"), "{\"parentId\":" + rootFolderId + ",\"name\":\"Mine\"}")
                .andExpect(status().isForbidden());

        assertThat(jdbc.sql("SELECT COUNT(*) FROM activity_log WHERE project_id = :id AND action = 'member_added'")
                .param("id", projectId).query(Integer.class).single()).isEqualTo(2);
    }

    @Test
    void roleDefaultsToEditorAndAListedTwiceUserIsAddedOnce() throws Exception {
        String body = create(ALICE, """
                {"name":"Dupes","collaborators":[{"userId":2},{"userId":2,"role":"viewer"}]}""")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.project.memberCount").value(2))
                .andReturn().getResponse().getContentAsString();
        assertThat(roleOf(JsonPath.read(body, "$.project.id"), BOB)).isEqualTo("viewer"); // last entry wins

        body = create(ALICE, """
                {"name":"Default role","collaborators":[{"userId":2}]}""")
                .andReturn().getResponse().getContentAsString();
        assertThat(roleOf(JsonPath.read(body, "$.project.id"), BOB)).isEqualTo("member");
    }

    @Test
    void badInputIsRejectedWithAMessageAndNothingIsSaved() throws Exception {
        expectBadRequest("{\"name\":\"   \"}", "INVALID_PROJECT_NAME");
        expectBadRequest("{\"name\":\"" + "x".repeat(51) + "\"}", "INVALID_PROJECT_NAME");
        expectBadRequest("{\"name\":\"P\",\"description\":\"" + "x".repeat(501) + "\"}", "INVALID_DESCRIPTION");
        expectBadRequest("{\"name\":\"P\",\"visibility\":\"secret\"}", "INVALID_VISIBILITY");
        expectBadRequest("{\"name\":\"P\",\"dueDate\":\"2026-13-45\"}", "INVALID_DUE_DATE");
        expectBadRequest("{\"name\":\"P\",\"collaborators\":[{\"userId\":2,\"role\":\"owner\"}]}", "INVALID_ROLE");
        expectBadRequest("{\"name\":\"P\",\"collaborators\":[{\"userId\":9999}]}", "COLLABORATOR_NOT_FOUND");
        expectBadRequest("{\"name\":\"P\",\"collaborators\":[{\"role\":\"viewer\"}]}", "COLLABORATOR_NOT_FOUND");
        expectBadRequest("{\"name\":\"P\",\"collaborators\":[{\"userId\":1}]}", "INVALID_COLLABORATOR");
        json(ALICE, post("/api/projects"), "not json").andExpect(status().isBadRequest());

        assertThat(jdbc.sql("SELECT COUNT(*) FROM project").query(Integer.class).single()).isEqualTo(3);
    }

    @Test
    void aValidProjectWithOneUnknownCollaboratorIsNotHalfCreated() throws Exception {
        expectBadRequest("{\"name\":\"Half\",\"collaborators\":[{\"userId\":2},{\"userId\":9999}]}",
                "COLLABORATOR_NOT_FOUND");
        assertThat(jdbc.sql("SELECT COUNT(*) FROM project WHERE name = 'Half'").query(Integer.class).single())
                .isZero();
    }

    @Test
    void anOwnerCantReuseANameButSomeoneElseCan() throws Exception {
        create(ALICE, "{\"name\":\"alpha\"}") // fixture: alice already owns "Alpha"
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("PROJECT_NAME_TAKEN"))
                .andExpect(jsonPath("$.message").value("You already have a project named \"alpha\""));
        create(DAVE, "{\"name\":\"Alpha\"}").andExpect(status().isCreated());
    }

    @Test
    void notSignedInIs401() throws Exception {
        mvc.perform(get("/api/projects")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/projects").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"P\"}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/users/search").param("q", "bob")).andExpect(status().isUnauthorized());
    }

    // ---------------------------------------------------------------- listing

    @Test
    void listShowsOnlyTheUsersOwnProjectsWithTheirRole() throws Exception {
        as(CARA, get("/api/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Alpha"))
                .andExpect(jsonPath("$[0].role").value("viewer"))
                .andExpect(jsonPath("$[0].ownerUsername").value("alice"))
                .andExpect(jsonPath("$[0].memberCount").value(3))
                .andExpect(jsonPath("$[0].rootFolderId").value(100));

        as(DAVE, get("/api/projects")).andExpect(jsonPath("$.length()").value(0));
        create(DAVE, "{\"name\":\"Mine\"}");
        as(DAVE, get("/api/projects"))
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Mine"));
    }

    // ---------------------------------------------------------------- user search

    @Test
    void searchFindsPeopleByUsernameOrNameButNeverShowsEmails() throws Exception {
        as(ALICE, get("/api/users/search").param("q", "BO"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].id").value(BOB))
                .andExpect(jsonPath("$[0].username").value("bob"))
                .andExpect(jsonPath("$[0].name").value("Bob Member"))
                .andExpect(jsonPath("$[0].email").doesNotExist());

        as(ALICE, get("/api/users/search").param("q", "viewer")) // part of cara's name
                .andExpect(jsonPath("$[0].username").value("cara"));
        as(ALICE, get("/api/users/search").param("q", "@dave"))
                .andExpect(jsonPath("$[0].username").value("dave"));
    }

    @Test
    void searchLeavesOutTheSearcherAndShortOrWildcardQueries() throws Exception {
        as(ALICE, get("/api/users/search").param("q", "alice")).andExpect(jsonPath("$.length()").value(0));
        as(BOB, get("/api/users/search").param("q", "alice")).andExpect(jsonPath("$.length()").value(1));
        as(ALICE, get("/api/users/search").param("q", "b")).andExpect(jsonPath("$.length()").value(0));
        as(ALICE, get("/api/users/search")).andExpect(jsonPath("$.length()").value(0));
        as(ALICE, get("/api/users/search").param("q", "%%")).andExpect(jsonPath("$.length()").value(0));
        as(ALICE, get("/api/users/search").param("q", "__")).andExpect(jsonPath("$.length()").value(0));
        as(ALICE, get("/api/users/search").param("q", "test.local")).andExpect(jsonPath("$.length()").value(0));
    }

    // ---------------------------------------------------------------- helpers

    private void expectBadRequest(String json, String code) throws Exception {
        create(ALICE, json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value(code))
                .andExpect(jsonPath("$.message").isNotEmpty());
    }

    private String roleOf(int projectId, int userId) {
        return jdbc.sql("SELECT role FROM project_member WHERE project_id = :p AND user_id = :u")
                .param("p", projectId).param("u", userId).query(String.class).single();
    }

    private ResultActions create(int userId, String json) throws Exception {
        return json(userId, post("/api/projects"), json);
    }

    private ResultActions json(int userId, AbstractMockHttpServletRequestBuilder<?> request, String json)
            throws Exception {
        return as(userId, request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(SessionCurrentUserProvider.HEADER, userId));
    }
}
