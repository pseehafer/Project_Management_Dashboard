package com.pmd.files.api;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.AfterEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.AbstractMockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMultipartHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.pmd.auth.DevHeaderCurrentUserProvider;
import com.pmd.files.storage.FileStorage;

/**
 * Base class for the API tests: a full app on in-memory H2, with the database reset from
 * fixture.sql before each test. See fixture.sql for the users / projects / tasks / folders.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Sql("/fixture.sql")
abstract class ApiTestSupport {

    static final int ALICE = 1; // owner of Alpha
    static final int BOB = 2;   // member of Alpha, owner of Beta
    static final int CARA = 3;  // viewer of Alpha
    static final int DAVE = 4;  // in no project

    static final int ALPHA = 1;
    static final int BETA = 2;
    static final int GAMMA = 3;

    static final int ALPHA_ROOT = 100;
    static final int DOCS = 101;
    static final int SPECS = 102;
    static final int BETA_ROOT = 200;

    static final int BOBS_TASK = 10;     // in_progress, assignee bob
    static final int TODO_TASK = 11;     // todo
    static final int ALICES_TASK = 12;   // in_progress, assignee alice
    static final int BETA_TASK = 20;     // other project

    @Autowired
    MockMvc mvc;

    @Autowired
    FileStorage storage;

    @Autowired
    JdbcClient jdbc;

    @AfterEach
    void removeStoredFiles() {
        for (int project : new int[] { ALPHA, BETA, GAMMA }) {
            storage.deleteProject(project);
        }
    }

    /** Sends the request as the given user (the dev login stub reads this header). */
    ResultActions as(int userId, AbstractMockHttpServletRequestBuilder<?> request) throws Exception {
        return mvc.perform(request.header(DevHeaderCurrentUserProvider.HEADER, userId));
    }

    /** Same as {@link #as}, with a JSON body. */
    ResultActions asJson(int userId, AbstractMockHttpServletRequestBuilder<?> request, String json) throws Exception {
        return as(userId, request.contentType(MediaType.APPLICATION_JSON).content(json));
    }

    static MockMultipartFile file(String name, String content) {
        return new MockMultipartFile("files", name, "text/plain", content.getBytes(StandardCharsets.UTF_8));
    }

    static MockMultipartHttpServletRequestBuilder uploadTo(int folderId, MockMultipartFile... files) {
        MockMultipartHttpServletRequestBuilder request = multipart("/api/folders/{id}/files", folderId);
        for (MockMultipartFile f : files) {
            request.file(f);
        }
        return request;
    }

    /** Uploads one file and returns its new id. */
    int upload(int userId, int folderId, String name, String content) throws Exception {
        return idOf(as(userId, uploadTo(folderId, file(name, content))).andExpect(status().isCreated()), "$.files[0].id");
    }

    /** Uploads one file attached to a task and returns its new id. */
    int upload(int userId, int folderId, String name, String content, int taskId) throws Exception {
        return idOf(as(userId, uploadTo(folderId, file(name, content)).param("taskId", String.valueOf(taskId)))
                .andExpect(status().isCreated()), "$.files[0].id");
    }

    static int idOf(ResultActions result, String jsonPath) throws Exception {
        Integer id = JsonPath.read(result.andReturn().getResponse().getContentAsString(), jsonPath);
        return id;
    }

    String storageKeyOf(int fileId) {
        return jdbc.sql("SELECT storage_key FROM project_file WHERE id = :id").param("id", fileId)
                .query(String.class).single();
    }
}
