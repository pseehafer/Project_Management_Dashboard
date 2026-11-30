package com.pmd.project;

/** One project the user belongs to, and their role in it. */
public record ProjectMembership(int projectId, String name, String description, ProjectRole role) {
}
