package com.pmd.files;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.pmd.common.ApiException;
import com.pmd.files.model.FolderRecord;
import com.pmd.files.storage.FileStorage;
import com.pmd.files.tree.FileNode;
import com.pmd.files.tree.FolderNode;
import com.pmd.files.tree.FsVisitor;
import com.pmd.files.tree.TreeBuilder;
import com.pmd.project.MemberRepository;

/**
 * Downloads a project or folder as a .zip that keeps the in-app folder structure (TC-08).
 *
 * <p>It works in two steps. A {@code plan...} method checks access, builds the tree, and fails if
 * there's nothing to export. Then {@link #writeZip} streams the bytes. All the checks happen
 * before the first byte goes out, so errors can still be sent back as normal JSON.
 */
@Service
public class ExportService {

    /** What to put in the zip. */
    public record ExportPlan(String zipName, int projectId, FolderNode top) {
    }

    private static final String DEFAULT_PROJECT_NAME = "Project";

    private final FolderRepository folders;
    private final FileRepository files;
    private final MemberRepository members;
    private final AccessPolicy access;
    private final FileStorage storage;

    public ExportService(FolderRepository folders, FileRepository files, MemberRepository members,
            AccessPolicy access, FileStorage storage) {
        this.folders = folders;
        this.files = files;
        this.members = members;
        this.access = access;
        this.storage = storage;
    }

    /** Not read-only: opening a project's files for the first time creates its root folder. */
    @Transactional
    public ExportPlan planProjectExport(int projectId, int userId) {
        access.requireMember(projectId, userId);
        String projectName = members.findProjectName(projectId).orElse(DEFAULT_PROJECT_NAME);
        FolderRecord root = folders.findOrCreateRoot(projectId, projectName);
        String topName = safeName(projectName);
        FolderIndex index = new FolderIndex(folders.findByProject(projectId));
        FolderNode top = TreeBuilder.build(index, root.id(), topName, files.findByProject(projectId));
        if (top.fileCount() == 0) {
            throw ApiException.conflict("PROJECT_EMPTY", "Project has no files");
        }
        return new ExportPlan(topName + ".zip", projectId, top);
    }

    @Transactional(readOnly = true)
    public ExportPlan planFolderExport(int folderId, int userId) {
        FolderRecord folder = folders.findById(folderId).orElseThrow(() -> ApiException.notFound("Folder not found"));
        int projectId = folder.projectId();
        access.requireMember(projectId, userId);
        // The root folder is shown under the project's name, so its zip is named after the project too.
        String folderName = folder.name();
        if (folder.isRoot()) {
            folderName = members.findProjectName(projectId).orElse(DEFAULT_PROJECT_NAME);
        }
        String topName = safeName(folderName);
        FolderIndex index = new FolderIndex(folders.findByProject(projectId));
        FolderNode top = TreeBuilder.build(index, folderId, topName, files.findByFolders(index.subtreeIds(folderId)));
        if (top.fileCount() == 0) {
            throw ApiException.conflict("FOLDER_EMPTY", "Folder has no files");
        }
        return new ExportPlan(topName + ".zip", projectId, top);
    }

    /** Streams the zip: one entry per folder ("Docs/") and per file ("Docs/report.pdf"). */
    public void writeZip(ExportPlan plan, OutputStream out) throws IOException {
        ZipOutputStream zip = new ZipOutputStream(out);
        plan.top().walk("", new FsVisitor() {
            @Override
            public void folder(String path, FolderNode folder) {
                putEntry(zip, path, null);
            }

            @Override
            public void file(String path, FileNode file) {
                try (InputStream in = storage.open(plan.projectId(), file.file().storageKey())) {
                    putEntry(zip, path, in);
                } catch (IOException e) {
                    throw new UncheckedIOException(e);
                }
            }
        });
        // finish() rather than close(): closing would also close the caller's stream (the HTTP response).
        zip.finish();
    }

    private static void putEntry(ZipOutputStream zip, String path, InputStream content) {
        try {
            zip.putNextEntry(new ZipEntry(path));
            if (content != null) {
                content.transferTo(zip);
            }
            zip.closeEntry();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /**
     * Project names come from another API and haven't passed our name rules, so they may contain
     * "/" and the like. Swap those for "_" so the name is safe as a zip path.
     */
    static String safeName(String name) {
        String cleaned = NameRules.FORBIDDEN_CHARS.matcher(name).replaceAll("_").strip();
        if (cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..")) {
            return "project";
        }
        return cleaned;
    }
}
