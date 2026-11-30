package com.pmd.files.api;

import java.io.IOException;
import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.pmd.auth.CurrentUserProvider;
import com.pmd.files.ExportService;
import com.pmd.files.FileSystemService;
import com.pmd.files.api.FsViews.ProjectRootView;
import com.pmd.files.api.FsViews.TreeNodeView;

import jakarta.servlet.http.HttpServletResponse;

/** The top level of the filesystem: the user's projects, a project's folder tree, and project export. */
@RestController
@RequestMapping("/api")
public class ProjectFsController {

    private final FileSystemService fs;
    private final ExportService export;
    private final CurrentUserProvider currentUser;

    public ProjectFsController(FileSystemService fs, ExportService export, CurrentUserProvider currentUser) {
        this.fs = fs;
        this.export = export;
        this.currentUser = currentUser;
    }

    /** One top-level folder per project the user belongs to. */
    @GetMapping("/fs/projects")
    public List<ProjectRootView> myProjects() {
        return fs.listMyProjects(currentUser.currentUserId());
    }

    @GetMapping("/projects/{projectId}/tree")
    public TreeNodeView tree(@PathVariable int projectId) {
        return fs.getTree(projectId, currentUser.currentUserId());
    }

    /** TC-08: whole project as a zip, or 409 "Project has no files". */
    @GetMapping("/projects/{projectId}/export")
    public void exportProject(@PathVariable int projectId, HttpServletResponse response) throws IOException {
        ZipResponses.send(export, export.planProjectExport(projectId, currentUser.currentUserId()), response);
    }
}
