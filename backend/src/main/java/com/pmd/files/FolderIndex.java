package com.pmd.files;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.pmd.files.model.FolderRecord;

/**
 * All folders of one project, indexed in memory for tree questions: path, breadcrumb, depth,
 * "is X inside Y?", and "everything under X".
 *
 * <p>A project holds at most a few hundred folders, so loading them all with one query is cheap,
 * and it avoids database-specific recursive SQL (the same code works on MySQL and H2).
 */
public final class FolderIndex {

    private static final Comparator<FolderRecord> BY_NAME =
            Comparator.comparing((FolderRecord f) -> NameRules.key(f.name())).thenComparing(FolderRecord::id);

    private final Map<Integer, FolderRecord> byId = new HashMap<>();
    private final Map<Integer, List<FolderRecord>> childrenByParent = new HashMap<>();
    private final FolderRecord root;

    public FolderIndex(List<FolderRecord> folders) {
        FolderRecord foundRoot = null;
        for (FolderRecord f : folders) {
            byId.put(f.id(), f);
            if (f.isRoot()) {
                foundRoot = f;
            } else {
                childrenByParent.computeIfAbsent(f.parentId(), k -> new ArrayList<>()).add(f);
            }
        }
        if (foundRoot == null) {
            throw new IllegalStateException("Project has no root folder");
        }
        childrenByParent.values().forEach(list -> list.sort(BY_NAME));
        this.root = foundRoot;
    }

    public FolderRecord root() {
        return root;
    }

    /** @return the folder, or {@code null} if it isn't in this project */
    public FolderRecord get(int folderId) {
        return byId.get(folderId);
    }

    /** Direct subfolders, sorted by name. */
    public List<FolderRecord> children(int folderId) {
        return childrenByParent.getOrDefault(folderId, List.of());
    }

    /** Root first, ending with the folder itself (the breadcrumb). */
    public List<FolderRecord> ancestorsOf(int folderId) {
        Deque<FolderRecord> chain = new ArrayDeque<>();
        FolderRecord current = byId.get(folderId);
        while (current != null) {
            chain.addFirst(current);
            current = current.isRoot() ? null : byId.get(current.parentId());
        }
        return List.copyOf(chain);
    }

    /**
     * In-app path shown to users, starting with the project (the user's top-level folder):
     * {@code /Capstone/Docs/Specs}. The root folder's path is {@code /Capstone}.
     */
    public String path(int folderId, String projectName) {
        StringBuilder path = new StringBuilder("/").append(projectName);
        for (FolderRecord f : ancestorsOf(folderId)) {
            if (!f.isRoot()) {
                path.append('/').append(f.name());
            }
        }
        return path.toString();
    }

    /** Root is 0, its subfolders 1, and so on. */
    public int depth(int folderId) {
        return ancestorsOf(folderId).size() - 1;
    }

    /** How many levels of subfolders are below this folder (0 if it has none). */
    public int height(int folderId) {
        int max = 0;
        for (FolderRecord child : children(folderId)) {
            max = Math.max(max, 1 + height(child.id()));
        }
        return max;
    }

    /** The folder and every folder below it. */
    public List<Integer> subtreeIds(int folderId) {
        List<Integer> ids = new ArrayList<>();
        Deque<Integer> todo = new ArrayDeque<>(List.of(folderId));
        while (!todo.isEmpty()) {
            int id = todo.pop();
            ids.add(id);
            children(id).forEach(child -> todo.push(child.id()));
        }
        return ids;
    }

    /** True if {@code candidateId} is {@code ancestorId} itself or somewhere below it. */
    public boolean isInSubtree(int candidateId, int ancestorId) {
        return ancestorsOf(candidateId).stream().anyMatch(f -> f.id() == ancestorId);
    }
}
