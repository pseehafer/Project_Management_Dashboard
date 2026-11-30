package com.pmd.files;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.net.URLConnection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.unit.DataSize;
import org.springframework.web.multipart.MultipartFile;

import com.pmd.activity.ActivityLogger;
import com.pmd.common.ApiException;
import com.pmd.files.api.FsViews.Crumb;
import com.pmd.files.api.FsViews.FileView;
import com.pmd.files.api.FsViews.FolderItem;
import com.pmd.files.api.FsViews.FolderView;
import com.pmd.files.api.FsViews.ProjectRootView;
import com.pmd.files.api.FsViews.TaskRef;
import com.pmd.files.api.FsViews.TreeNodeView;
import com.pmd.files.api.FsViews.UploadResult;
import com.pmd.files.model.FileRecord;
import com.pmd.files.model.FolderRecord;
import com.pmd.files.model.NewFile;
import com.pmd.files.storage.FileStorage;
import com.pmd.files.tree.FolderNode;
import com.pmd.files.tree.TreeBuilder;
import com.pmd.project.MemberRepository;
import com.pmd.project.ProjectMembership;
import com.pmd.project.ProjectRole;
import com.pmd.task.TaskInfo;
import com.pmd.task.TaskRepository;

/**
 * The one class the controllers talk to (Facade pattern). Each public method is one transaction
 * that runs the access checks, name rules, database writes, byte storage and activity logging.
 */
@Service
public class FileSystemService {

    /** The mime_type column is VARCHAR(100). */
    private static final int MAX_MIME_TYPE_LENGTH = 100;

    private final FolderRepository folders;
    private final FileRepository files;
    private final TaskRepository tasks;
    private final MemberRepository members;
    private final AccessPolicy access;
    private final FileStorage storage;
    private final ActivityLogger activity;
    private final FilesProperties properties;
    private final DataSize maxFileSize;

    public FileSystemService(FolderRepository folders, FileRepository files, TaskRepository tasks,
            MemberRepository members, AccessPolicy access, FileStorage storage, ActivityLogger activity,
            FilesProperties properties,
            @Value("${spring.servlet.multipart.max-file-size:25MB}") DataSize maxFileSize) {
        this.folders = folders;
        this.files = files;
        this.tasks = tasks;
        this.members = members;
        this.access = access;
        this.storage = storage;
        this.activity = activity;
        this.properties = properties;
        this.maxFileSize = maxFileSize;
    }

    // ---------------------------------------------------------------- top level: the user's projects

    /** The top level of the user's filesystem: one folder per project they belong to. */
    @Transactional
    public List<ProjectRootView> listMyProjects(int userId) {
        List<ProjectRootView> result = new ArrayList<>();
        for (ProjectMembership project : members.findProjectsForUser(userId)) {
            FolderRecord root = folders.findOrCreateRoot(project.projectId(), project.name());
            result.add(new ProjectRootView(project.projectId(), project.name(), project.description(),
                    project.role().dbValue(), root.id()));
        }
        return result;
    }

    /** All folders of a project as a tree, with file counts and sizes (Composite pattern). */
    @Transactional
    public TreeNodeView getTree(int projectId, int userId) {
        access.requireMember(projectId, userId);
        String projectName = projectName(projectId);
        FolderRecord root = folders.findOrCreateRoot(projectId, projectName);
        FolderNode tree = TreeBuilder.build(indexOf(projectId), root.id(), projectName, files.findByProject(projectId));
        return toTreeView(tree);
    }

    // ---------------------------------------------------------------- folders

    @Transactional(readOnly = true)
    public FolderView getFolder(int folderId, int userId) {
        FolderRecord folder = folderOr404(folderId);
        ProjectRole role = access.requireMember(folder.projectId(), userId);
        String projectName = projectName(folder.projectId());
        FolderIndex index = indexOf(folder.projectId());
        String path = index.path(folderId, projectName);

        List<Crumb> breadcrumb = index.ancestorsOf(folderId).stream()
                .map(f -> new Crumb(f.id(), displayName(f, projectName)))
                .toList();
        List<FolderItem> subfolders = index.children(folderId).stream().map(FileSystemService::toItem).toList();
        List<FileView> fileViews = files.findByFolder(folderId).stream()
                .map(f -> toView(f, role, userId, path))
                .toList();

        return new FolderView(folder.id(), folder.projectId(), projectName, folder.parentId(),
                displayName(folder, projectName), path, breadcrumb,
                role.dbValue(), role.canWrite(), subfolders, fileViews);
    }

    @Transactional
    public FolderItem createFolder(int parentId, String rawName, int userId) {
        FolderRecord parent = folderOr404(parentId);
        access.requireWriter(parent.projectId(), userId);
        String name = NameRules.validate(rawName);
        requireDepthAllowed(indexOf(parent.projectId()).depth(parentId) + 1);
        requireNameFree(parentId, name, null);

        int id = folders.insert(parent.projectId(), parentId, name, userId);
        activity.log(userId, parent.projectId(), null, "folder_created");
        return toItem(folderOr404(id));
    }

    /** Rename and/or move a folder. A null name or parent keeps the current one. */
    @Transactional
    public FolderItem updateFolder(int folderId, String rawName, Integer newParentId, int userId) {
        FolderRecord folder = folderOr404(folderId);
        access.requireWriter(folder.projectId(), userId);
        if (folder.isRoot()) {
            throw ApiException.conflict("ROOT_FOLDER", "The project's top folder can't be renamed or moved");
        }
        String name = rawName == null ? folder.name() : NameRules.validate(rawName);
        int currentParentId = folder.parentId();
        int targetParentId = newParentId == null ? currentParentId : newParentId;
        boolean moving = targetParentId != currentParentId;

        if (moving) {
            requireValidFolderMove(folder, targetParentId);
        }
        requireNameFree(targetParentId, name, folderId);

        folders.update(folderId, name, targetParentId);
        activity.log(userId, folder.projectId(), null, moving ? "folder_moved" : "folder_renamed");
        return toItem(folderOr404(folderId));
    }

    /** Deletes the folder and everything in it, unless something inside is read-only for this user. */
    @Transactional
    public void deleteFolder(int folderId, int userId) {
        FolderRecord folder = folderOr404(folderId);
        access.requireWriter(folder.projectId(), userId);
        if (folder.isRoot()) {
            throw ApiException.conflict("ROOT_FOLDER", "The project's top folder can't be deleted");
        }
        List<FileRecord> filesInside = files.findByFolders(indexOf(folder.projectId()).subtreeIds(folderId));
        for (FileRecord file : filesInside) {
            if (file.isLockedFor(userId)) {
                throw ApiException.locked("Can't delete this folder: \"" + file.name() + "\" is read-only while "
                        + file.task().assigneeUsername() + " is working on \"" + file.task().name() + "\"");
            }
        }

        // The database cascade removes the subfolders and file rows; the bytes on disk are our job.
        folders.delete(folderId);
        deleteStoredFilesAfterCommit(folder.projectId(), filesInside.stream().map(FileRecord::storageKey).toList());
        activity.log(userId, folder.projectId(), null, "folder_deleted");
    }

    // ---------------------------------------------------------------- files

    /**
     * Saves uploaded files into a folder (TC-05 / TC-07), optionally attaching them all to
     * {@code taskId}. A clashing name is auto-renamed: "report.pdf" becomes "report (1).pdf".
     */
    @Transactional
    public UploadResult upload(int folderId, List<MultipartFile> uploads, Integer taskId, int userId) {
        FolderRecord folder = folderOr404(folderId);
        int projectId = folder.projectId();
        ProjectRole role = access.requireWriter(projectId, userId);
        if (uploads == null || uploads.isEmpty()) {
            throw ApiException.badRequest("NO_FILES", "Choose at least one file to upload");
        }
        if (taskId != null) {
            access.requireTaskUnlocked(taskInProject(taskId, projectId), userId);
        }

        List<String> names = validateUploads(uploads);

        String folderPath = indexOf(projectId).path(folderId, projectName(projectId));
        Set<String> taken = takenNames(folderId);
        List<FileView> saved = new ArrayList<>();
        List<String> messages = new ArrayList<>();
        for (int i = 0; i < uploads.size(); i++) {
            MultipartFile upload = uploads.get(i);
            String key = storeUploadBytes(projectId, upload);
            int id = insertWithFreeName(names.get(i), taken, folderId, name -> new NewFile(projectId, folderId, taskId,
                    name, key, mimeTypeOf(upload, name), upload.getSize(), null, userId));
            FileRecord file = fileOr404(id);
            activity.log(userId, projectId, taskId, "file_uploaded");
            saved.add(toView(file, role, userId, folderPath));
            messages.add("File Uploaded to " + folderPath + "/" + file.name());
        }
        return new UploadResult(saved, messages);
    }

    @Transactional(readOnly = true)
    public FileView getFile(int fileId, int userId) {
        FileRecord file = fileOr404(fileId);
        ProjectRole role = access.requireMember(file.projectId(), userId);
        return toView(file, role, userId, folderPathOf(file));
    }

    /** Opens a file for download. Allowed for every member, even when the file is locked. */
    @Transactional(readOnly = true)
    public FileDownload openFile(int fileId, int userId) {
        FileRecord file = fileOr404(fileId);
        access.requireMember(file.projectId(), userId);
        return new FileDownload(file.name(), file.sizeBytes(), storage.open(file.projectId(), file.storageKey()));
    }

    /**
     * Rename and/or move a file; null keeps the current value. A new name the user typed that's
     * already taken gets a 409, but a plain move into a folder with a clashing name auto-renames.
     */
    @Transactional
    public FileView updateFile(int fileId, String rawName, Integer newFolderId, int userId) {
        FileRecord file = fileOr404(fileId);
        ProjectRole role = access.requireCanModify(file, userId);
        int targetFolderId = newFolderId == null ? file.folderId() : newFolderId;
        boolean moving = targetFolderId != file.folderId();
        if (moving && folderOr404(targetFolderId).projectId() != file.projectId()) {
            throw ApiException.conflict("INVALID_MOVE", "Files can only be moved within the same project");
        }

        Set<String> taken = takenNames(targetFolderId);
        if (!moving) {
            taken.remove(NameRules.key(file.name())); // renaming in place: the file doesn't clash with itself
        }
        String name;
        if (rawName == null) {
            name = NameRules.nextAvailable(file.name(), taken);
        } else {
            name = NameRules.validate(rawName);
            requireAllowedType(name);
            if (taken.contains(NameRules.key(name))) {
                throw nameTaken(name);
            }
        }

        files.update(fileId, name, targetFolderId);
        activity.log(userId, file.projectId(), taskIdOf(file), moving ? "file_moved" : "file_renamed");
        return freshView(fileId, role, userId);
    }

    @Transactional
    public void deleteFile(int fileId, int userId) {
        FileRecord file = fileOr404(fileId);
        access.requireCanModify(file, userId);
        files.delete(fileId);
        deleteStoredFilesAfterCommit(file.projectId(), List.of(file.storageKey()));
        activity.log(userId, file.projectId(), taskIdOf(file), "file_deleted");
    }

    /**
     * "Make my copy": someone picks up a task that was handed back and copies its files to work on.
     * Only reading the original is needed, so this works even while the original is locked.
     * A null {@code targetFolderId} puts the copy next to the original; {@code taskId} is optional.
     */
    @Transactional
    public FileView copyFile(int fileId, Integer targetFolderId, Integer taskId, int userId) {
        FileRecord source = fileOr404(fileId);
        int projectId = source.projectId();
        // Membership is checked first so outsiders get a 404 before any other error.
        access.requireMember(projectId, userId);
        FolderRecord target = folderOr404(targetFolderId == null ? source.folderId() : targetFolderId);
        if (target.projectId() != projectId) {
            throw ApiException.conflict("INVALID_COPY", "Files can only be copied within the same project");
        }
        ProjectRole role = access.requireWriter(projectId, userId);
        if (taskId != null) {
            access.requireTaskUnlocked(taskInProject(taskId, projectId), userId);
        }

        String key = UUID.randomUUID().toString();
        storage.copy(projectId, source.storageKey(), key);
        deleteStoredFileIfRolledBack(projectId, key);
        int id = insertWithFreeName(source.name(), takenNames(target.id()), target.id(), name -> new NewFile(projectId,
                target.id(), taskId, name, key, source.mimeType(), source.sizeBytes(), source.id(), userId));
        activity.log(userId, projectId, taskId, "file_copied");
        return freshView(id, role, userId);
    }

    @Transactional
    public FileView attachToTask(int fileId, int taskId, int userId) {
        FileRecord file = fileOr404(fileId);
        ProjectRole role = access.requireCanModify(file, userId);
        access.requireTaskUnlocked(taskInProject(taskId, file.projectId()), userId);
        files.setTask(fileId, taskId);
        activity.log(userId, file.projectId(), taskId, "file_attached");
        return freshView(fileId, role, userId);
    }

    @Transactional
    public FileView detachFromTask(int fileId, int userId) {
        FileRecord file = fileOr404(fileId);
        ProjectRole role = access.requireCanModify(file, userId);
        if (file.task() != null) {
            files.setTask(fileId, null);
            activity.log(userId, file.projectId(), file.task().id(), "file_detached");
        }
        return freshView(fileId, role, userId);
    }

    /** Files attached to a task (the Kanban card's file drawer). */
    @Transactional(readOnly = true)
    public List<FileView> filesForTask(int taskId, int userId) {
        TaskInfo task = tasks.findById(taskId).orElseThrow(() -> ApiException.notFound("Task not found"));
        ProjectRole role = access.requireMember(task.projectId(), userId);
        List<FileRecord> attached = files.findByTask(taskId);
        if (attached.isEmpty()) {
            return List.of();
        }
        FolderIndex index = indexOf(task.projectId());
        String projectName = projectName(task.projectId());
        return attached.stream()
                .map(f -> toView(f, role, userId, index.path(f.folderId(), projectName)))
                .toList();
    }

    /**
     * For the delete-project code (not built yet): call it in the same transaction that deletes
     * the project. The cascade would remove the rows anyway, but not the bytes on disk.
     */
    @Transactional
    public void deleteAllFilesOfProject(int projectId) {
        folders.findRoot(projectId).ifPresent(root -> folders.delete(root.id()));
        afterCommit(() -> storage.deleteProject(projectId));
    }

    // ---------------------------------------------------------------- helpers

    private FolderRecord folderOr404(int folderId) {
        return folders.findById(folderId).orElseThrow(() -> ApiException.notFound("Folder not found"));
    }

    private FileRecord fileOr404(int fileId) {
        return files.findById(fileId).orElseThrow(() -> ApiException.notFound("File not found"));
    }

    private TaskInfo taskInProject(int taskId, int projectId) {
        TaskInfo task = tasks.findById(taskId).orElse(null);
        if (task == null || task.projectId() != projectId) {
            throw ApiException.badRequest("INVALID_TASK", "That task isn't part of this project");
        }
        return task;
    }

    private String projectName(int projectId) {
        return members.findProjectName(projectId).orElse("Project");
    }

    private FolderIndex indexOf(int projectId) {
        return new FolderIndex(folders.findByProject(projectId));
    }

    private String folderPathOf(FileRecord file) {
        return indexOf(file.projectId()).path(file.folderId(), projectName(file.projectId()));
    }

    /** Users see the root folder under the project's name, not the name stored on the row. */
    private static String displayName(FolderRecord folder, String projectName) {
        return folder.isRoot() ? projectName : folder.name();
    }

    /** Moves must stay in the project, can't go into the folder's own subtree, and can't nest too deep. */
    private void requireValidFolderMove(FolderRecord folder, int targetParentId) {
        FolderRecord target = folderOr404(targetParentId);
        if (target.projectId() != folder.projectId()) {
            throw ApiException.conflict("INVALID_MOVE", "Folders can only be moved within the same project");
        }
        FolderIndex index = indexOf(folder.projectId());
        if (index.isInSubtree(targetParentId, folder.id())) {
            throw ApiException.conflict("INVALID_MOVE", "A folder can't be moved into itself or one of its own subfolders");
        }
        // The deepest subfolder ends up at: new parent's depth + 1 (the folder) + its own height.
        requireDepthAllowed(index.depth(targetParentId) + 1 + index.height(folder.id()));
    }

    /**
     * Checks every upload before any of them is saved, so one bad file doesn't leave half an
     * upload behind. Returns the cleaned-up names in the same order as {@code uploads}.
     */
    private List<String> validateUploads(List<MultipartFile> uploads) {
        List<String> names = new ArrayList<>();
        for (MultipartFile upload : uploads) {
            String name = NameRules.validate(NameRules.fromUpload(upload.getOriginalFilename()));
            requireAllowedType(name);
            if (upload.getSize() > maxFileSize.toBytes()) {
                throw ApiException.tooLarge("\"" + name + "\" is larger than the " + maxFileSize.toMegabytes() + " MB upload limit");
            }
            names.add(name);
        }
        return names;
    }

    /** Saves an upload's bytes under a new random key, and returns that key. */
    private String storeUploadBytes(int projectId, MultipartFile upload) {
        String key = UUID.randomUUID().toString();
        try (InputStream in = upload.getInputStream()) {
            storage.save(projectId, key, in);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read upload", e);
        }
        deleteStoredFileIfRolledBack(projectId, key);
        return key;
    }

    private void requireAllowedType(String fileName) {
        if (!properties.isAllowed(fileName)) {
            throw ApiException.unsupportedType("Non supported file type: " + fileName);
        }
    }

    /** Names already used in a folder (subfolders and files), lower-cased. */
    private Set<String> takenNames(int folderId) {
        Set<String> taken = new HashSet<>();
        folders.childNames(folderId).forEach(n -> taken.add(NameRules.key(n)));
        files.namesInFolder(folderId).forEach(n -> taken.add(NameRules.key(n)));
        return taken;
    }

    /**
     * Folder names must not match a sibling folder or a file in the same parent. When renaming,
     * pass the folder's own id as {@code folderBeingRenamed} so it doesn't clash with itself.
     */
    private void requireNameFree(int parentId, String name, Integer folderBeingRenamed) {
        String key = NameRules.key(name);
        boolean folderClash = folders.findChildren(parentId).stream()
                .anyMatch(f -> !Objects.equals(f.id(), folderBeingRenamed) && NameRules.key(f.name()).equals(key));
        boolean fileClash = files.namesInFolder(parentId).stream().anyMatch(n -> NameRules.key(n).equals(key));
        if (folderClash || fileClash) {
            throw nameTaken(name);
        }
    }

    private static ApiException nameTaken(String name) {
        return ApiException.conflict("NAME_TAKEN", "Something named \"" + name + "\" already exists in this folder");
    }

    private void requireDepthAllowed(int deepestLevel) {
        if (deepestLevel > properties.maxFolderDepth()) {
            throw ApiException.conflict("TOO_DEEP",
                    "Folders can be nested at most " + properties.maxFolderDepth() + " levels deep");
        }
    }

    /**
     * Picks a free name and inserts the row. If another request grabbed the same name a moment
     * ago (the UNIQUE index rejects it), reload the taken names and try once more. Adds the final
     * name to {@code taken} so the next file in the same upload sees it.
     */
    private int insertWithFreeName(String wanted, Set<String> taken, int folderId, Function<String, NewFile> rowForName) {
        String name = NameRules.nextAvailable(wanted, taken);
        int id;
        try {
            id = files.insert(rowForName.apply(name));
        } catch (DuplicateKeyException race) {
            taken.addAll(takenNames(folderId));
            taken.add(NameRules.key(name));
            name = NameRules.nextAvailable(wanted, taken);
            id = files.insert(rowForName.apply(name));
        }
        taken.add(NameRules.key(name));
        return id;
    }

    private static Integer taskIdOf(FileRecord file) {
        return file.task() == null ? null : file.task().id();
    }

    /** Trust the browser's type unless it's missing or generic; then guess from the file name. */
    private static String mimeTypeOf(MultipartFile upload, String name) {
        String type = upload.getContentType();
        if (type == null || type.isBlank() || type.equals("application/octet-stream")) {
            type = URLConnection.guessContentTypeFromName(name);
        }
        if (type == null) {
            return "application/octet-stream";
        }
        if (type.length() > MAX_MIME_TYPE_LENGTH) {
            return type.substring(0, MAX_MIME_TYPE_LENGTH);
        }
        return type;
    }

    /** Reloads a file after a change and turns it into the JSON view. */
    private FileView freshView(int fileId, ProjectRole role, int userId) {
        FileRecord file = fileOr404(fileId);
        return toView(file, role, userId, folderPathOf(file));
    }

    private FileView toView(FileRecord file, ProjectRole role, int userId, String folderPath) {
        TaskInfo attached = file.task();
        TaskRef task = null;
        if (attached != null) {
            task = new TaskRef(attached.id(), attached.name(), attached.status(), attached.assigneeUsername());
        }
        boolean locked = file.isLockedFor(userId);
        String lockedBy = locked ? attached.assigneeUsername() : null;
        return new FileView(file.id(), file.projectId(), file.folderId(), file.name(), folderPath, file.sizeBytes(),
                file.mimeType(), file.uploadedByUsername(), file.createdAt(), file.updatedAt(), file.copiedFromId(),
                task, locked, lockedBy, AccessPolicy.canEdit(role, file, userId));
    }

    private static FolderItem toItem(FolderRecord f) {
        return new FolderItem(f.id(), f.parentId(), f.name(), f.createdAt(), f.updatedAt());
    }

    private static TreeNodeView toTreeView(FolderNode node) {
        return new TreeNodeView(node.id(), node.name(), node.fileCount(), node.totalSize(),
                node.folders().stream().map(FileSystemService::toTreeView).toList());
    }

    // ---------------------------------------------------------------- keeping disk and database in step

    /** Bytes are saved before the row exists, so if the transaction fails we delete them again. */
    private void deleteStoredFileIfRolledBack(int projectId, String key) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED) {
                    storage.delete(projectId, key);
                }
            }
        });
    }

    /** Only delete bytes once the rows are really gone, so a failed delete loses nothing. */
    private void deleteStoredFilesAfterCommit(int projectId, List<String> keys) {
        afterCommit(() -> keys.forEach(key -> storage.delete(projectId, key)));
    }

    /** Runs {@code action} after the current transaction commits, or right away if there isn't one. */
    private void afterCommit(Runnable action) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }
}
