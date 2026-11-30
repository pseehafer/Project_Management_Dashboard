package com.pmd.files.tree;

/**
 * Composite pattern: a folder and a file are both {@code FsNode}s, and a folder holds other
 * nodes. Code that walks the tree (zip export, sizes, counts) treats them the same way and
 * never needs to know how deep the tree goes.
 */
public sealed interface FsNode permits FolderNode, FileNode {

    String name();

    /** Bytes in this node: the file's size, or the sum of everything inside a folder. */
    long totalSize();

    /** 1 for a file; the number of files anywhere inside a folder. */
    int fileCount();

    /**
     * Visits this node and everything under it, giving each its path inside the tree,
     * e.g. {@code "Capstone/Docs/report.pdf"} (folders end in "/").
     */
    void walk(String parentPath, FsVisitor visitor);
}
