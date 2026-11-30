package com.pmd.files.api;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.files.ExportService;
import com.pmd.files.FileSystemService;
import com.pmd.files.api.FsRequests.CreateFolderRequest;
import com.pmd.files.api.FsRequests.UpdateFolderRequest;
import com.pmd.files.api.FsViews.FolderItem;
import com.pmd.files.api.FsViews.FolderView;
import com.pmd.files.api.FsViews.UploadResult;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;

/** Folder endpoints, plus uploading files into a folder. */
@RestController
@RequestMapping("/api/folders")
public class FolderController {

    private final FileSystemService fs;
    private final ExportService export;
    private final CurrentUserProvider currentUser;

    public FolderController(FileSystemService fs, ExportService export, CurrentUserProvider currentUser) {
        this.fs = fs;
        this.export = export;
        this.currentUser = currentUser;
    }

    /** Folder contents, breadcrumb, and what the user may do there. */
    @GetMapping("/{folderId}")
    public FolderView get(@PathVariable int folderId) {
        return fs.getFolder(folderId, currentUser.currentUserId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public FolderItem create(@Valid @RequestBody CreateFolderRequest request) {
        return fs.createFolder(request.parentId(), request.name(), currentUser.currentUserId());
    }

    /** Rename and/or move. */
    @PatchMapping("/{folderId}")
    public FolderItem update(@PathVariable int folderId, @RequestBody UpdateFolderRequest request) {
        return fs.updateFolder(folderId, request.name(), request.parentId(), currentUser.currentUserId());
    }

    @DeleteMapping("/{folderId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable int folderId) {
        fs.deleteFolder(folderId, currentUser.currentUserId());
    }

    /** Download a folder (and everything inside) as a zip. */
    @GetMapping("/{folderId}/zip")
    public void zip(@PathVariable int folderId, HttpServletResponse response) throws IOException {
        ZipResponses.send(export, export.planFolderExport(folderId, currentUser.currentUserId()), response);
    }

    /** Upload one or more files (form field "files"), optionally attaching them to a task. */
    @PostMapping(path = "/{folderId}/files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public UploadResult upload(@PathVariable int folderId,
            @RequestParam("files") List<MultipartFile> files,
            @RequestParam(required = false) Integer taskId) {
        return fs.upload(folderId, files, taskId, currentUser.currentUserId());
    }
}
