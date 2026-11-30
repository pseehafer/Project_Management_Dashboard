package com.pmd.project;

import java.util.Locale;

/**
 * A member's role in a project (project_member.role). In TC-09 terms:
 * VIEWER = "read", MEMBER = "write", OWNER = write + manage members.
 */
public enum ProjectRole {
    OWNER, MEMBER, VIEWER;

    /** Can create, upload, rename, move, delete, copy and attach. */
    public boolean canWrite() {
        return this != VIEWER;
    }

    /** The value stored in the database / sent as JSON: "owner", "member" or "viewer". */
    public String dbValue() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static ProjectRole fromDb(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
