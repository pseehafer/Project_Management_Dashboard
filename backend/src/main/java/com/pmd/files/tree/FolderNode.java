package com.pmd.files.tree;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Composite container: a folder holding files and other folders. */
public final class FolderNode implements FsNode {

    private final int id;
    private final String name;
    private final List<FsNode> children = new ArrayList<>();

    public FolderNode(int id, String name) {
        this.id = id;
        this.name = name;
    }

    public int id() {
        return id;
    }

    @Override
    public String name() {
        return name;
    }

    public void add(FsNode child) {
        children.add(child);
    }

    public List<FsNode> children() {
        return Collections.unmodifiableList(children);
    }

    /** Only the subfolders (for the folder tree in the sidebar / "Move to..." picker). */
    public List<FolderNode> folders() {
        List<FolderNode> folders = new ArrayList<>();
        for (FsNode child : children) {
            if (child instanceof FolderNode folder) {
                folders.add(folder);
            }
        }
        return folders;
    }

    @Override
    public long totalSize() {
        long total = 0;
        for (FsNode child : children) {
            total += child.totalSize();
        }
        return total;
    }

    @Override
    public int fileCount() {
        int count = 0;
        for (FsNode child : children) {
            count += child.fileCount();
        }
        return count;
    }

    @Override
    public void walk(String parentPath, FsVisitor visitor) {
        String path = parentPath + name + "/";
        visitor.folder(path, this);
        for (FsNode child : children) {
            child.walk(path, visitor);
        }
    }
}
