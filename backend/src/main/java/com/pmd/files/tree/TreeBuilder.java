package com.pmd.files.tree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.pmd.files.FolderIndex;
import com.pmd.files.NameRules;
import com.pmd.files.model.FileRecord;
import com.pmd.files.model.FolderRecord;

/** Builds the Composite tree ({@link FolderNode} / {@link FileNode}) from database rows. */
public final class TreeBuilder {

    private TreeBuilder() {
    }

    /**
     * @param index    all folders of the project
     * @param topId    folder to start from (the root for a whole-project export)
     * @param topName  name to give the top folder (the project name for the root)
     * @param files    files to place; those outside the subtree are ignored
     */
    public static FolderNode build(FolderIndex index, int topId, String topName, List<FileRecord> files) {
        Map<Integer, List<FileRecord>> filesByFolder = new HashMap<>();
        for (FileRecord f : files) {
            filesByFolder.computeIfAbsent(f.folderId(), k -> new ArrayList<>()).add(f);
        }
        filesByFolder.values().forEach(list -> list.sort(Comparator.comparing(f -> NameRules.key(f.name()))));
        return buildFolder(index, index.get(topId), topName, filesByFolder);
    }

    private static FolderNode buildFolder(FolderIndex index, FolderRecord folder, String name,
            Map<Integer, List<FileRecord>> filesByFolder) {
        FolderNode node = new FolderNode(folder.id(), name);
        for (FolderRecord child : index.children(folder.id())) {
            node.add(buildFolder(index, child, child.name(), filesByFolder));
        }
        for (FileRecord file : filesByFolder.getOrDefault(folder.id(), List.of())) {
            node.add(new FileNode(file));
        }
        return node;
    }
}
