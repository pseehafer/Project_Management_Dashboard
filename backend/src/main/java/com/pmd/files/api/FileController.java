package com.pmd.files.api;

import java.nio.charset.StandardCharsets;
import java.util.List;

import org.springframework.core.io.InputStreamResource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.files.FileDownload;
import com.pmd.files.FileSystemService;
import com.pmd.files.api.FsRequests.AttachRequest;
import com.pmd.files.api.FsRequests.CopyFileRequest;
import com.pmd.files.api.FsRequests.UpdateFileRequest;
import com.pmd.files.api.FsViews.FileView;

import jakarta.validation.Valid;

/** File endpoints: details, download, rename / move, delete, copy, and attach to a task. */
@RestController
@RequestMapping("/api")
public class FileController {

    private final FileSystemService fs;
    private final CurrentUserProvider currentUser;

    public FileController(FileSystemService fs, CurrentUserProvider currentUser) {
        this.fs = fs;
        this.currentUser = currentUser;
    }

    @GetMapping("/files/{fileId}")
    public FileView get(@PathVariable int fileId) {
        return fs.getFile(fileId, currentUser.currentUserId());
    }

    /**
     * Always sent as a download (never displayed inside the browser) with nosniff, so an
     * uploaded .html or .svg can't run scripts on our site.
     */
    @GetMapping("/files/{fileId}/content")
    public ResponseEntity<InputStreamResource> download(@PathVariable int fileId) {
        FileDownload file = fs.openFile(fileId, currentUser.currentUserId());
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename(file.name(), StandardCharsets.UTF_8).build().toString())
                .header("X-Content-Type-Options", "nosniff")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .contentLength(file.sizeBytes())
                .body(new InputStreamResource(file.content()));
    }

    /** Rename and/or move. */
    @PatchMapping("/files/{fileId}")
    public FileView update(@PathVariable int fileId, @RequestBody UpdateFileRequest request) {
        return fs.updateFile(fileId, request.name(), request.folderId(), currentUser.currentUserId());
    }

    @DeleteMapping("/files/{fileId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable int fileId) {
        fs.deleteFile(fileId, currentUser.currentUserId());
    }

    /** "Make my copy". The body is optional: by default the copy goes next to the original. */
    @PostMapping("/files/{fileId}/copy")
    @ResponseStatus(HttpStatus.CREATED)
    public FileView copy(@PathVariable int fileId, @RequestBody(required = false) CopyFileRequest request) {
        CopyFileRequest body = request == null ? new CopyFileRequest(null, null) : request;
        return fs.copyFile(fileId, body.folderId(), body.taskId(), currentUser.currentUserId());
    }

    @PutMapping("/files/{fileId}/task")
    public FileView attach(@PathVariable int fileId, @Valid @RequestBody AttachRequest request) {
        return fs.attachToTask(fileId, request.taskId(), currentUser.currentUserId());
    }

    @DeleteMapping("/files/{fileId}/task")
    public FileView detach(@PathVariable int fileId) {
        return fs.detachFromTask(fileId, currentUser.currentUserId());
    }

    /** Files attached to a Kanban task. */
    @GetMapping("/tasks/{taskId}/files")
    public List<FileView> filesForTask(@PathVariable int taskId) {
        return fs.filesForTask(taskId, currentUser.currentUserId());
    }
}
