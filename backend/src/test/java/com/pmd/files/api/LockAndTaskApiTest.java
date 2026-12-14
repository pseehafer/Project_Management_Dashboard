package com.pmd.files.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;

/**
 * The proposal's task rules: files of a task In Progress are read-only for everyone except
 * the person working on it, and anyone can still download them or make their own copy.
 */
class LockAndTaskApiTest extends ApiTestSupport {

    // ---------------------------------------------------------------- read-only rule

    @Test
    void fileOfSomeoneElsesInProgressTaskIsReadOnly() throws Exception {
        int id = upload(BOB, DOCS, "schema.sql", "CREATE TABLE x (id INT);", BOBS_TASK);

        as(KADEN, get("/api/files/{id}", id))
                .andExpect(jsonPath("$.locked").value(true))
                .andExpect(jsonPath("$.lockedBy").value("bob"))
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.task.name").value("Design database"))
                .andExpect(jsonPath("$.task.status").value("in_progress"));

        asJson(KADEN, patch("/api/files/{id}", id), "{\"name\": \"mine.sql\"}")
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.error").value("FILE_LOCKED"))
                .andExpect(jsonPath("$.message").value("Read-only: bob is working on \"Design database\""));
        asJson(KADEN, patch("/api/files/{id}", id), "{\"folderId\": 102}").andExpect(status().isLocked());
        as(KADEN, delete("/api/files/{id}", id)).andExpect(status().isLocked());
        as(KADEN, delete("/api/files/{id}/task", id)).andExpect(status().isLocked());
        asJson(KADEN, put("/api/files/{id}/task", id), "{\"taskId\": 11}").andExpect(status().isLocked());
    }

    @Test
    void lockedFileCanStillBeDownloadedAndCopied() throws Exception {
        int id = upload(BOB, DOCS, "schema.sql", "CREATE TABLE x (id INT);", BOBS_TASK);

        as(KADEN, get("/api/files/{id}/content", id)).andExpect(content().string("CREATE TABLE x (id INT);"));

        // "Make my copy": the copy is kaden's, not attached to bob's task, so kaden can edit it.
        as(KADEN, post("/api/files/{id}/copy", id))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.name").value("schema (1).sql"))
                .andExpect(jsonPath("$.copiedFromId").value(id))
                .andExpect(jsonPath("$.locked").value(false))
                .andExpect(jsonPath("$.canEdit").value(true))
                .andExpect(jsonPath("$.task").isEmpty());
    }

    @Test
    void assigneeCanStillEditTheirOwnFiles() throws Exception {
        int id = upload(BOB, DOCS, "schema.sql", "x", BOBS_TASK);

        as(BOB, get("/api/files/{id}", id))
                .andExpect(jsonPath("$.locked").value(false))
                .andExpect(jsonPath("$.canEdit").value(true));
        asJson(BOB, patch("/api/files/{id}", id), "{\"name\": \"schema-v2.sql\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("schema-v2.sql"));
    }

    @Test
    void lockEndsWhenTheTaskLeavesInProgress() throws Exception {
        int id = upload(BOB, DOCS, "schema.sql", "x", BOBS_TASK);
        jdbc.sql("UPDATE task SET status = 'review' WHERE id = :id").param("id", BOBS_TASK).update();

        as(KADEN, get("/api/files/{id}", id)).andExpect(jsonPath("$.locked").value(false));
        asJson(KADEN, patch("/api/files/{id}", id), "{\"name\": \"reviewed.sql\"}").andExpect(status().isOk());
    }

    /** Req 11: starting a task on the board makes the mover its assignee, so the lock engages straight away. */
    @Test
    void bobsStartedTaskLocksItsAttachedFileForKaden() throws Exception {
        int id = upload(KADEN, DOCS, "report.docx", "draft", TODO_TASK);

        asJson(BOB, post("/api/tasks/{id}/move", TODO_TASK), "{\"status\": \"in_progress\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.assignee").value("bob"));

        asJson(KADEN, patch("/api/files/{id}", id), "{\"name\": \"final.docx\"}")
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.error").value("FILE_LOCKED"))
                .andExpect(jsonPath("$.message").value("Read-only: bob is working on \"Write report\""));
        asJson(BOB, patch("/api/files/{id}", id), "{\"name\": \"final.docx\"}").andExpect(status().isOk());
    }

    @Test
    void folderWithALockedFileInsideCannotBeDeletedByOthers() throws Exception {
        upload(BOB, SPECS, "schema.sql", "x", BOBS_TASK);

        as(KADEN, delete("/api/folders/{id}", DOCS))
                .andExpect(status().isLocked())
                .andExpect(jsonPath("$.message").value(
                        "Can't delete this folder: \"schema.sql\" is read-only while bob is working on \"Design database\""));

        as(BOB, delete("/api/folders/{id}", DOCS)).andExpect(status().isNoContent());
    }

    // ---------------------------------------------------------------- attaching files to tasks

    @Test
    void cannotAttachFilesToATaskSomeoneElseIsWorkingOn() throws Exception {
        as(KADEN, uploadTo(DOCS, file("a.txt", "x")).param("taskId", String.valueOf(BOBS_TASK)))
                .andExpect(status().isLocked());

        int id = upload(KADEN, DOCS, "a.txt", "x");
        asJson(KADEN, put("/api/files/{id}/task", id), "{\"taskId\": 10}").andExpect(status().isLocked());
    }

    @Test
    void attachToOwnOrUnclaimedTaskThenDetach() throws Exception {
        upload(KADEN, DOCS, "login.html", "<form>", KADENS_TASK);

        int id = upload(KADEN, DOCS, "notes.md", "x");
        asJson(KADEN, put("/api/files/{id}/task", id), "{\"taskId\": 11}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task.id").value(TODO_TASK))
                .andExpect(jsonPath("$.task.status").value("todo"));

        as(KADEN, delete("/api/files/{id}/task", id))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.task").isEmpty());

        int logged = jdbc.sql("SELECT COUNT(*) FROM activity_log WHERE action IN ('file_attached', 'file_detached')")
                .query(Integer.class).single();
        assertThat(logged).isEqualTo(2);
    }

    @Test
    void taskMustBeInTheSameProject() throws Exception {
        int id = upload(BOB, DOCS, "a.txt", "x");
        asJson(BOB, put("/api/files/{id}/task", id), "{\"taskId\": 20}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("INVALID_TASK"));
        asJson(BOB, put("/api/files/{id}/task", id), "{}").andExpect(status().isBadRequest());
    }

    @Test
    void copyCanBeAttachedToTheTaskYouPickedUp() throws Exception {
        int original = upload(BOB, DOCS, "schema.sql", "x", BOBS_TASK);
        asJson(KADEN, post("/api/files/{id}/copy", original), "{\"taskId\": 12}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.task.id").value(KADENS_TASK));
    }

    // ---------------------------------------------------------------- task endpoints

    @Test
    void filesOfATask() throws Exception {
        upload(BOB, SPECS, "schema.sql", "x", BOBS_TASK);
        upload(BOB, DOCS, "erd.png", "x", BOBS_TASK);
        upload(BOB, DOCS, "unrelated.txt", "x");

        as(CARA, get("/api/tasks/{id}/files", BOBS_TASK))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].name", contains("erd.png", "schema.sql")))
                .andExpect(jsonPath("$[1].folderPath").value("/Alpha/Docs/Specs"))
                .andExpect(jsonPath("$[0].locked").value(true));

        as(KADEN, get("/api/tasks/{id}/files", TODO_TASK)).andExpect(jsonPath("$", hasSize(0)));
        as(DAVE, get("/api/tasks/{id}/files", BOBS_TASK)).andExpect(status().isNotFound());
        as(KADEN, get("/api/tasks/{id}/files", 9999)).andExpect(status().isNotFound());
    }

    @Test
    void taskListIsOrderedByColumnThenPosition() throws Exception {
        upload(BOB, DOCS, "schema.sql", "x", BOBS_TASK);

        as(CARA, get("/api/projects/{id}/tasks", ALPHA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].id", contains(TODO_TASK, BOBS_TASK, KADENS_TASK, 13)))
                .andExpect(jsonPath("$[1].status").value("in_progress"))
                .andExpect(jsonPath("$[1].assignee").value("bob"))
                .andExpect(jsonPath("$[1].fileCount").value(1))
                .andExpect(jsonPath("$[0].assignee").isEmpty());

        as(DAVE, get("/api/projects/{id}/tasks", ALPHA)).andExpect(status().isNotFound());
    }
}
