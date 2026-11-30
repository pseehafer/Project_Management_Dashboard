package com.pmd.files.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockMultipartFile;

class FileApiTest extends ApiTestSupport {

    // ---------------------------------------------------------------- upload + download (TC-05, TC-07)

    @Test
    void uploadThenListThenDownloadReturnsTheSameBytes() throws Exception {
        as(ALICE, uploadTo(DOCS, file("report.pdf", "hello world")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.messages[0]").value("File Uploaded to /Alpha/Docs/report.pdf"))
                .andExpect(jsonPath("$.files[0].name").value("report.pdf"))
                .andExpect(jsonPath("$.files[0].folderPath").value("/Alpha/Docs"))
                .andExpect(jsonPath("$.files[0].sizeBytes").value(11))
                .andExpect(jsonPath("$.files[0].uploadedBy").value("alice"))
                .andExpect(jsonPath("$.files[0].canEdit").value(true));

        int id = idOf(as(ALICE, get("/api/folders/{id}", DOCS))
                .andExpect(jsonPath("$.files[*].name", contains("report.pdf"))), "$.files[0].id");

        // Another member can get it too (TC-05: shared with collaborators).
        as(BOB, get("/api/files/{id}/content", id))
                .andExpect(status().isOk())
                .andExpect(content().bytes("hello world".getBytes()))
                .andExpect(header().string("Content-Disposition", containsString("attachment")))
                .andExpect(header().string("Content-Disposition", containsString("report.pdf")))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void uploadSeveralFilesAtOnce() throws Exception {
        as(BOB, uploadTo(ALPHA_ROOT, file("Main.java", "class Main {}"), file("util.c", "int x;")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.files", hasSize(2)))
                .andExpect(jsonPath("$.messages[*]", contains(
                        "File Uploaded to /Alpha/Main.java", "File Uploaded to /Alpha/util.c")));
    }

    @Test
    void browserFakePathIsStrippedFromUploadName() throws Exception {
        as(ALICE, uploadTo(DOCS, file("C:\\fakepath\\notes.txt", "x")))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.files[0].name").value("notes.txt"));
    }

    @Test
    void unsupportedTypeIsRejectedAndNothingIsSaved() throws Exception {
        as(ALICE, uploadTo(DOCS, file("ok.txt", "fine"), file("setup.exe", "MZ")))
                .andExpect(status().isUnsupportedMediaType())
                .andExpect(jsonPath("$.error").value("UNSUPPORTED_TYPE"))
                .andExpect(jsonPath("$.message").value("Non supported file type: setup.exe"));

        as(ALICE, get("/api/folders/{id}", DOCS)).andExpect(jsonPath("$.files", hasSize(0)));
    }

    @Test
    void fileOverTheSizeLimitIsRejected() throws Exception {
        byte[] justOverOneMb = new byte[1024 * 1024 + 1]; // test profile limit is 1MB
        as(ALICE, uploadTo(DOCS, new MockMultipartFile("files", "big.pdf", "application/pdf", justOverOneMb)))
                .andExpect(status().is(413))
                .andExpect(jsonPath("$.error").value("FILE_TOO_LARGE"));
    }

    @Test
    void uploadWithoutFilesIsABadRequest() throws Exception {
        as(ALICE, multipart("/api/folders/{id}/files", DOCS)).andExpect(status().isBadRequest());
    }

    @Test
    void duplicateUploadsAreAutoRenamed() throws Exception {
        upload(ALICE, DOCS, "report.pdf", "v1");
        as(BOB, uploadTo(DOCS, file("report.pdf", "v2")))
                .andExpect(jsonPath("$.files[0].name").value("report (1).pdf"))
                .andExpect(jsonPath("$.messages[0]").value("File Uploaded to /Alpha/Docs/report (1).pdf"));
        as(BOB, uploadTo(DOCS, file("Report.PDF", "v3")))
                .andExpect(jsonPath("$.files[0].name").value("Report (2).PDF"));
    }

    @Test
    void uploadIsAutoRenamedWhenAFolderHasTheSameName() throws Exception {
        asJson(ALICE, post("/api/folders"), "{\"parentId\": 101, \"name\": \"data.csv\"}").andExpect(status().isCreated());
        as(ALICE, uploadTo(DOCS, file("data.csv", "a,b")))
                .andExpect(jsonPath("$.files[0].name").value("data (1).csv"));
    }

    @Test
    void viewersAndOutsidersCannotUpload() throws Exception {
        as(CARA, uploadTo(DOCS, file("a.txt", "x"))).andExpect(status().isForbidden());
        as(DAVE, uploadTo(DOCS, file("a.txt", "x"))).andExpect(status().isNotFound());
    }

    @Test
    void viewerCanReadAndDownload() throws Exception {
        int id = upload(ALICE, DOCS, "a.txt", "readable");
        as(CARA, get("/api/files/{id}", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.locked").value(false));
        as(CARA, get("/api/files/{id}/content", id)).andExpect(content().string("readable"));
        as(DAVE, get("/api/files/{id}/content", id)).andExpect(status().isNotFound());
    }

    // ---------------------------------------------------------------- rename / move

    @Test
    void renameFile() throws Exception {
        int id = upload(ALICE, DOCS, "draft.pdf", "x");
        asJson(BOB, patch("/api/files/{id}", id), "{\"name\": \"final.pdf\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("final.pdf"))
                .andExpect(jsonPath("$.folderPath").value("/Alpha/Docs"));
    }

    @Test
    void renameToATakenNameIsRejected() throws Exception {
        upload(ALICE, DOCS, "a.txt", "x");
        int b = upload(ALICE, DOCS, "b.txt", "y");
        asJson(ALICE, patch("/api/files/{id}", b), "{\"name\": \"A.TXT\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("NAME_TAKEN"));
        asJson(ALICE, patch("/api/files/{id}", b), "{\"name\": \"Specs\"}")
                .andExpect(status().isUnsupportedMediaType()); // also not an allowed type
    }

    @Test
    void renameCanOnlyChangeCase() throws Exception {
        int id = upload(ALICE, DOCS, "readme.md", "x");
        asJson(ALICE, patch("/api/files/{id}", id), "{\"name\": \"README.md\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("README.md"));
    }

    @Test
    void renameToADisallowedTypeIsRejected() throws Exception {
        int id = upload(ALICE, DOCS, "script.txt", "x");
        asJson(ALICE, patch("/api/files/{id}", id), "{\"name\": \"script.exe\"}")
                .andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void moveFileAutoRenamesOnClash() throws Exception {
        int a = upload(ALICE, DOCS, "a.txt", "from docs");
        upload(ALICE, SPECS, "a.txt", "already in specs");

        asJson(ALICE, patch("/api/files/{id}", a), "{\"folderId\": 102}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("a (1).txt"))
                .andExpect(jsonPath("$.folderId").value(SPECS))
                .andExpect(jsonPath("$.folderPath").value("/Alpha/Docs/Specs"));
    }

    @Test
    void fileCannotMoveToAnotherProject() throws Exception {
        int id = upload(BOB, DOCS, "a.txt", "x");
        asJson(BOB, patch("/api/files/{id}", id), "{\"folderId\": 200}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_MOVE"));
    }

    @Test
    void viewerCannotRenameOrDelete() throws Exception {
        int id = upload(ALICE, DOCS, "a.txt", "x");
        asJson(CARA, patch("/api/files/{id}", id), "{\"name\": \"b.txt\"}").andExpect(status().isForbidden());
        as(CARA, delete("/api/files/{id}", id)).andExpect(status().isForbidden());
    }

    // ---------------------------------------------------------------- delete

    @Test
    void deleteFileRemovesRowAndStoredBytes() throws Exception {
        int id = upload(ALICE, DOCS, "a.txt", "x");
        String key = storageKeyOf(id);
        assertThat(storage.exists(ALPHA, key)).isTrue();

        as(BOB, delete("/api/files/{id}", id)).andExpect(status().isNoContent());

        as(BOB, get("/api/files/{id}", id)).andExpect(status().isNotFound());
        assertThat(storage.exists(ALPHA, key)).isFalse();
    }

    // ---------------------------------------------------------------- copy

    @Test
    void copyNextToTheOriginalGetsANewName() throws Exception {
        int original = upload(ALICE, DOCS, "report.pdf", "content");
        int copy = idOf(as(BOB, post("/api/files/{id}/copy", original))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("report (1).pdf"))
                .andExpect(jsonPath("$.copiedFromId").value(original))
                .andExpect(jsonPath("$.uploadedBy").value("bob")), "$.id");

        // The copy has its own bytes: deleting the original doesn't affect it.
        as(ALICE, delete("/api/files/{id}", original)).andExpect(status().isNoContent());
        as(BOB, get("/api/files/{id}/content", copy)).andExpect(content().string("content"));
        as(BOB, get("/api/files/{id}", copy)).andExpect(jsonPath("$.copiedFromId").isEmpty());
    }

    @Test
    void copyIntoAnotherFolder() throws Exception {
        int original = upload(ALICE, DOCS, "report.pdf", "content");
        asJson(ALICE, post("/api/files/{id}/copy", original), "{\"folderId\": 102}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("report.pdf"))
                .andExpect(jsonPath("$.folderPath").value("/Alpha/Docs/Specs"));
    }

    @Test
    void copyRulesForViewersAndOtherProjects() throws Exception {
        int original = upload(ALICE, DOCS, "report.pdf", "content");
        as(CARA, post("/api/files/{id}/copy", original)).andExpect(status().isForbidden());
        asJson(BOB, post("/api/files/{id}/copy", original), "{\"folderId\": 200}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("INVALID_COPY"));
    }

    @Test
    void unknownFileIs404() throws Exception {
        as(ALICE, get("/api/files/{id}", 9999)).andExpect(status().isNotFound());
        as(ALICE, delete("/api/files/{id}", 9999)).andExpect(status().isNotFound());
    }
}
