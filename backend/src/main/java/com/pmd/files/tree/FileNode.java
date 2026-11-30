package com.pmd.files.tree;

import com.pmd.files.model.FileRecord;

/** Composite leaf: one file. */
public record FileNode(FileRecord file) implements FsNode {

    @Override
    public String name() {
        return file.name();
    }

    @Override
    public long totalSize() {
        return file.sizeBytes();
    }

    @Override
    public int fileCount() {
        return 1;
    }

    @Override
    public void walk(String parentPath, FsVisitor visitor) {
        visitor.file(parentPath + name(), this);
    }
}
