package com.pmd.files.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.pmd.files.FileSystemService;

/** TC-08 (export), the folder tree endpoint, and cleaning up a deleted project's files. */
class ExportApiTest extends ApiTestSupport {

    @Autowired
    FileSystemService fileSystem;

    @Test
    void exportingAnEmptyProjectSaysSo() throws Exception {
        as(KADEN, get("/api/projects/{id}/export", ALPHA))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("PROJECT_EMPTY"))
                .andExpect(jsonPath("$.message").value("Project has no files"));
    }

    @Test
    void projectExportKeepsTheFolderStructure() throws Exception {
        upload(KADEN, DOCS, "a.txt", "A");
        upload(KADEN, SPECS, "b.txt", "BB");
        upload(KADEN, ALPHA_ROOT, "readme.md", "top");

        byte[] zip = as(CARA, get("/api/projects/{id}/export", ALPHA)) // viewers may export too
                .andExpect(status().isOk())
                .andExpect(content().contentType("application/zip"))
                .andExpect(header().string("Content-Disposition", containsString("Alpha.zip")))
                .andReturn().getResponse().getContentAsByteArray();

        Map<String, String> entries = unzip(zip);
        assertThat(entries).containsExactlyInAnyOrderEntriesOf(Map.of(
                "Alpha/", "",
                "Alpha/Docs/", "",
                "Alpha/Docs/Specs/", "",
                "Alpha/Docs/a.txt", "A",
                "Alpha/Docs/Specs/b.txt", "BB",
                "Alpha/readme.md", "top"));
    }

    @Test
    void folderZipContainsOnlyThatFolder() throws Exception {
        upload(KADEN, DOCS, "a.txt", "A");
        upload(KADEN, SPECS, "b.txt", "B");

        byte[] zip = as(KADEN, get("/api/folders/{id}/zip", SPECS))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsByteArray();

        assertThat(unzip(zip)).containsOnlyKeys("Specs/", "Specs/b.txt");
    }

    @Test
    void emptyFolderZipAndOutsidersAreRejected() throws Exception {
        as(KADEN, get("/api/folders/{id}/zip", SPECS))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("FOLDER_EMPTY"));
        upload(KADEN, DOCS, "a.txt", "A");
        as(DAVE, get("/api/projects/{id}/export", ALPHA)).andExpect(status().isNotFound());
        as(DAVE, get("/api/folders/{id}/zip", DOCS)).andExpect(status().isNotFound());
    }

    @Test
    void treeShowsFoldersWithCountsAndSizes() throws Exception {
        upload(KADEN, DOCS, "a.txt", "AAAA");
        upload(KADEN, SPECS, "b.txt", "BB");

        as(BOB, get("/api/projects/{id}/tree", ALPHA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(ALPHA_ROOT))
                .andExpect(jsonPath("$.name").value("Alpha"))
                .andExpect(jsonPath("$.fileCount").value(2))
                .andExpect(jsonPath("$.totalSize").value(6))
                .andExpect(jsonPath("$.folders[0].name").value("Docs"))
                .andExpect(jsonPath("$.folders[0].folders[0].name").value("Specs"))
                .andExpect(jsonPath("$.folders[0].folders[0].fileCount").value(1));

        as(DAVE, get("/api/projects/{id}/tree", ALPHA)).andExpect(status().isNotFound());
    }

    @Test
    void treeOfANewProjectIsJustItsRoot() throws Exception {
        as(KADEN, get("/api/projects/{id}/tree", GAMMA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Gamma"))
                .andExpect(jsonPath("$.fileCount").value(0))
                .andExpect(jsonPath("$.folders").isEmpty());
    }

    @Test
    void deleteAllFilesOfProjectRemovesRowsAndStoredBytes() throws Exception {
        int id = upload(KADEN, SPECS, "b.txt", "B");
        String key = storageKeyOf(id);

        fileSystem.deleteAllFilesOfProject(ALPHA);

        assertThat(storage.exists(ALPHA, key)).isFalse();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM folder WHERE project_id = 1").query(Integer.class).single()).isZero();
        assertThat(jdbc.sql("SELECT COUNT(*) FROM project_file WHERE project_id = 1").query(Integer.class).single()).isZero();
    }

    private static Map<String, String> unzip(byte[] zip) throws IOException {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (ZipEntry e = in.getNextEntry(); e != null; e = in.getNextEntry()) {
                entries.put(e.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return entries;
    }
}
