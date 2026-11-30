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
 * <p>Two steps so errors can still become JSON: {@code plan...} checks access and builds the
 * Composite tree (and fails with "Project has no files" if empty), then {@link #writeZip} walks
 * the tree and streams the bytes.
 */
@Service
public class ExportService {

    /** What to put in the zip. */
    public record ExportPlan(String zipName, int projectId, FolderNode top) {
    }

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

    @Transactional
    public ExportPlan planProjectExport(int projectId, int userId) {
        access.requireMember(projectId, userId);
        String projectName = members.findProjectName(projectId).orElse("Project");
        FolderRecord root = folders.findOrCreateRoot(projectId, projectName);
        String topName = safeName(projectName);
        FolderNode top = TreeBuilder.build(new FolderIndex(folders.findByProject(projectId)), root.id(), topName,
                files.findByProject(projectId));
        if (top.fileCount() == 0) {
            throw ApiException.conflict("PROJECT_EMPTY", "Project has no files");
        }
        return new ExportPlan(topName + ".zip", projectId, top);
    }

    @Transactional(readOnly = true)
    public ExportPlan planFolderExport(int folderId, int userId) {
        FolderRecord folder = folders.findById(folderId).orElseThrow(() -> ApiException.notFound("Folder not found"));
        access.requireMember(folder.projectId(), userId);
        String name = safeName(folder.isRoot()
                ? members.findProjectName(folder.projectId()).orElse("Project")
                : folder.name());
        FolderIndex index = new FolderIndex(folders.findByProject(folder.projectId()));
        FolderNode top = TreeBuilder.build(index, folderId, name, files.findByFolders(index.subtreeIds(folderId)));
        if (top.fileCount() == 0) {
            throw ApiException.conflict("FOLDER_EMPTY", "Folder has no files");
        }
        return new ExportPlan(name + ".zip", folder.projectId(), top);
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

    /** Project names come from another API and may contain "/" etc.; make them safe as zip paths. */
    static String safeName(String name) {
        String cleaned = name.replaceAll("[/\\\\:*?\"<>|\\p{Cntrl}]", "_").strip();
        return cleaned.isEmpty() || cleaned.equals(".") || cleaned.equals("..") ? "project" : cleaned;
    }
}
