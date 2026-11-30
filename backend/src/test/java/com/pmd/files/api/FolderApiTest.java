package com.pmd.files.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

class FolderApiTest extends ApiTestSupport {

    // ---------------------------------------------------------------- top level

    @Test
    void topLevelShowsOnlyTheUsersProjects() throws Exception {
        as(BOB, get("/api/fs/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Alpha", "Beta")))
                .andExpect(jsonPath("$[0].role").value("member"))
                .andExpect(jsonPath("$[0].rootFolderId").value(ALPHA_ROOT))
                .andExpect(jsonPath("$[1].role").value("owner"));

        as(DAVE, get("/api/fs/projects")).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void rootFolderIsCreatedTheFirstTimeAProjectIsOpened() throws Exception {
        as(ALICE, get("/api/fs/projects"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("Alpha", "Gamma")))
                .andExpect(jsonPath("$[1].rootFolderId", greaterThanOrEqualTo(1000)));

        int roots = jdbc.sql("SELECT COUNT(*) FROM folder WHERE project_id = 3 AND parent_id IS NULL")
                .query(Integer.class).single();
        assertThat(roots).isEqualTo(1);

        // Asking again doesn't create a second root.
        as(ALICE, get("/api/fs/projects")).andExpect(status().isOk());
        assertThat(jdbc.sql("SELECT COUNT(*) FROM folder WHERE project_id = 3").query(Integer.class).single()).isEqualTo(1);
    }

    @Test
    void requestWithoutAUserIsRejected() throws Exception {
        mvc.perform(get("/api/fs/projects")).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error").value("NOT_LOGGED_IN"));
    }

    // ---------------------------------------------------------------- browsing

    @Test
    void rootFolderShowsProjectNameAndSubfolders() throws Exception {
        as(ALICE, get("/api/folders/{id}", ALPHA_ROOT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Alpha"))
                .andExpect(jsonPath("$.path").value("/Alpha"))
                .andExpect(jsonPath("$.parentId").isEmpty())
                .andExpect(jsonPath("$.role").value("owner"))
                .andExpect(jsonPath("$.canWrite").value(true))
                .andExpect(jsonPath("$.folders[*].name", contains("Docs")))
                .andExpect(jsonPath("$.files", hasSize(0)));
    }

    @Test
    void nestedFolderHasPathAndBreadcrumb() throws Exception {
        as(ALICE, get("/api/folders/{id}", SPECS))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.path").value("/Alpha/Docs/Specs"))
                .andExpect(jsonPath("$.breadcrumb[*].name", contains("Alpha", "Docs", "Specs")))
                .andExpect(jsonPath("$.breadcrumb[*].id", contains(ALPHA_ROOT, DOCS, SPECS)));
    }

    @Test
    void viewerCanBrowseButNotWrite() throws Exception {
        as(CARA, get("/api/folders/{id}", ALPHA_ROOT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value("viewer"))
                .andExpect(jsonPath("$.canWrite").value(false));

        asJson(CARA, post("/api/folders"), "{\"parentId\": 100, \"name\": \"Mine\"}")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error").value("FORBIDDEN"));
    }

    @Test
    void nonMembersGet404() throws Exception {
        as(DAVE, get("/api/folders/{id}", ALPHA_ROOT)).andExpect(status().isNotFound());
        asJson(DAVE, post("/api/folders"), "{\"parentId\": 100, \"name\": \"Mine\"}").andExpect(status().isNotFound());
        as(ALICE, get("/api/folders/{id}", BETA_ROOT)).andExpect(status().isNotFound());
        as(ALICE, get("/api/folders/{id}", 9999)).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- create

    @Test
    void createFolder() throws Exception {
        asJson(BOB, post("/api/folders"), "{\"parentId\": 101, \"name\": \"  Meeting notes \"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("Meeting notes"))
                .andExpect(jsonPath("$.parentId").value(DOCS));

        as(BOB, get("/api/folders/{id}", DOCS))
                .andExpect(jsonPath("$.folders[*].name", contains("Meeting notes", "Specs")));

        int logged = jdbc.sql("SELECT COUNT(*) FROM activity_log WHERE action = 'folder_created' AND user_id = 2")
                .query(Integer.class).single();
        assertThat(logged).isEqualTo(1);
    }

    @Test
    void duplicateFolderNameIsRejectedIgnoringCase() throws Exception {
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 101, \"name\": \"SPECS\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NAME_TAKEN"));
    }

    @Test
    void folderNameMayNotMatchAFileInTheSameFolder() throws Exception {
        upload(ALICE, DOCS, "notes.txt", "x");
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 101, \"name\": \"Notes.txt\"}")
                .andExpect(status().isConflict());
    }

    @Test
    void invalidFolderNamesAreRejected() throws Exception {
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 101, \"name\": \"a/b\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_NAME"));
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 101, \"name\": \"..\"}")
                .andExpect(status().isBadRequest());
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 101, \"name\": \"   \"}")
                .andExpect(status().isBadRequest());
        asJson(ALICE, post("/api/folders"), "{\"name\": \"No parent\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_REQUEST"));
    }

    @Test
    void foldersCanOnlyNestTenLevelsDeep() throws Exception {
        int parent = SPECS; // depth 2
        for (int depth = 3; depth <= 10; depth++) {
            parent = idOf(asJson(ALICE, post("/api/folders"), "{\"parentId\": " + parent + ", \"name\": \"L" + depth + "\"}")
                    .andExpect(status().isCreated()), "$.id");
        }
        asJson(ALICE, post("/api/folders"), "{\"parentId\": " + parent + ", \"name\": \"L11\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("TOO_DEEP"));
    }

    // ---------------------------------------------------------------- rename / move

    @Test
    void renameFolder() throws Exception {
        asJson(ALICE, patch("/api/folders/{id}", SPECS), "{\"name\": \"Requirements\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Requirements"));
        as(ALICE, get("/api/folders/{id}", SPECS)).andExpect(jsonPath("$.path").value("/Alpha/Docs/Requirements"));
    }

    @Test
    void renameOnlyChangingCaseIsAllowed() throws Exception {
        asJson(ALICE, patch("/api/folders/{id}", SPECS), "{\"name\": \"specs\"}").andExpect(status().isOk());
    }

    @Test
    void moveFolder() throws Exception {
        int archive = idOf(asJson(ALICE, post("/api/folders"), "{\"parentId\": 100, \"name\": \"Archive\"}"), "$.id");

        asJson(ALICE, patch("/api/folders/{id}", SPECS), "{\"parentId\": " + archive + "}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.parentId").value(archive));

        as(ALICE, get("/api/folders/{id}", SPECS)).andExpect(jsonPath("$.path").value("/Alpha/Archive/Specs"));
        as(ALICE, get("/api/folders/{id}", DOCS)).andExpect(jsonPath("$.folders", hasSize(0)));
    }

    @Test
    void folderCannotMoveIntoItselfOrItsChildren() throws Exception {
        asJson(ALICE, patch("/api/folders/{id}", DOCS), "{\"parentId\": 102}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_MOVE"));
        asJson(ALICE, patch("/api/folders/{id}", DOCS), "{\"parentId\": 101}")
                .andExpect(status().isConflict());
    }

    @Test
    void folderCannotMoveToAnotherProject() throws Exception {
        asJson(BOB, patch("/api/folders/{id}", SPECS), "{\"parentId\": 200}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_MOVE"));
    }

    @Test
    void moveIntoFolderWithSameNameIsRejected() throws Exception {
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 100, \"name\": \"Specs\"}").andExpect(status().isCreated());
        asJson(ALICE, patch("/api/folders/{id}", SPECS), "{\"parentId\": 100}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NAME_TAKEN"));
    }

    @Test
    void rootFolderCannotBeRenamedMovedOrDeleted() throws Exception {
        asJson(ALICE, patch("/api/folders/{id}", ALPHA_ROOT), "{\"name\": \"New\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("ROOT_FOLDER"));
        as(ALICE, delete("/api/folders/{id}", ALPHA_ROOT)).andExpect(status().isConflict());
    }

    // ---------------------------------------------------------------- delete

    @Test
    void deleteFolderRemovesEverythingInsideIncludingStoredBytes() throws Exception {
        int inDocs = upload(ALICE, DOCS, "a.txt", "A");
        int inSpecs = upload(ALICE, SPECS, "b.txt", "B");
        String keyA = storageKeyOf(inDocs);
        String keyB = storageKeyOf(inSpecs);

        as(ALICE, delete("/api/folders/{id}", DOCS)).andExpect(status().isNoContent());

        as(ALICE, get("/api/folders/{id}", SPECS)).andExpect(status().isNotFound());
        as(ALICE, get("/api/files/{id}", inSpecs)).andExpect(status().isNotFound());
        assertThat(storage.exists(ALPHA, keyA)).isFalse();
        assertThat(storage.exists(ALPHA, keyB)).isFalse();
        as(ALICE, get("/api/folders/{id}", ALPHA_ROOT)).andExpect(jsonPath("$.folders", hasSize(0)));
    }

    @Test
    void viewerCannotDeleteFolders() throws Exception {
        as(CARA, delete("/api/folders/{id}", DOCS)).andExpect(status().isForbidden());
    }
}
