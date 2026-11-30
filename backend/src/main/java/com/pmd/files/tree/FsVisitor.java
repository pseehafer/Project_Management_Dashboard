package com.pmd.files.tree;

/** Called for every node during {@link FsNode#walk}. */
public interface FsVisitor {

    void folder(String path, FolderNode folder);

    void file(String path, FileNode file);
}
