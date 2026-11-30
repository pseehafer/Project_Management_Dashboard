package com.pmd.files;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.http.HttpStatus;

import com.pmd.common.ApiException;
import com.pmd.files.AccessPolicy.Action;
import com.pmd.files.model.FileRecord;
import com.pmd.project.ProjectRole;
import com.pmd.task.TaskInfo;

/** Every role x action x lock combination of the rule table, without a database. */
class AccessPolicyTest {

    static final int ME = 1;
    static final int SOMEONE_ELSE = 2;

    static TaskInfo task(String status, Integer assignee) {
        return new TaskInfo(10, 1, "Design database", status, assignee, assignee == null ? null : "bob");
    }

    static final TaskInfo LOCKED = task("in_progress", SOMEONE_ELSE);

    static HttpStatus statusOf(Runnable call) {
        try {
            call.run();
            return HttpStatus.OK;
        } catch (ApiException e) {
            return e.getStatus();
        }
    }

    @ParameterizedTest
    @EnumSource(Action.class)
    void nonMembersGet404ForEverything(Action action) {
        assertThat(statusOf(() -> AccessPolicy.check(null, action, null, ME))).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void viewerCanOnlyView() {
        assertThat(statusOf(() -> AccessPolicy.check(ProjectRole.VIEWER, Action.VIEW, LOCKED, ME))).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(() -> AccessPolicy.check(ProjectRole.VIEWER, Action.CREATE, null, ME))).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(statusOf(() -> AccessPolicy.check(ProjectRole.VIEWER, Action.MODIFY, null, ME))).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @ParameterizedTest
    @EnumSource(value = ProjectRole.class, names = { "OWNER", "MEMBER" })
    void writersCanDoEverythingOnUnlockedFiles(ProjectRole role) {
        for (Action action : Action.values()) {
            assertThat(statusOf(() -> AccessPolicy.check(role, action, null, ME))).isEqualTo(HttpStatus.OK);
        }
    }

    @ParameterizedTest
    @EnumSource(value = ProjectRole.class, names = { "OWNER", "MEMBER" })
    void lockOnlyBlocksModifyingSomeoneElsesInProgressWork(ProjectRole role) {
        assertThat(statusOf(() -> AccessPolicy.check(role, Action.MODIFY, LOCKED, ME))).isEqualTo(HttpStatus.LOCKED);
        assertThat(statusOf(() -> AccessPolicy.check(role, Action.VIEW, LOCKED, ME))).isEqualTo(HttpStatus.OK);
        assertThat(statusOf(() -> AccessPolicy.check(role, Action.CREATE, LOCKED, ME))).isEqualTo(HttpStatus.OK);
    }

    @Test
    void lockDependsOnStatusAndAssignee() {
        assertThat(task("in_progress", SOMEONE_ELSE).isLockedFor(ME)).isTrue();
        assertThat(task("in_progress", ME).isLockedFor(ME)).isFalse();      // my own task
        assertThat(task("in_progress", null).isLockedFor(ME)).isFalse();    // nobody working on it
        assertThat(task("todo", SOMEONE_ELSE).isLockedFor(ME)).isFalse();
        assertThat(task("review", SOMEONE_ELSE).isLockedFor(ME)).isFalse();
        assertThat(task("done", SOMEONE_ELSE).isLockedFor(ME)).isFalse();
    }

    @Test
    void lockedMessageNamesTheAssigneeAndTask() {
        assertThatThrownBy(() -> AccessPolicy.check(ProjectRole.MEMBER, Action.MODIFY, LOCKED, ME))
                .hasMessage("Read-only: bob is working on \"Design database\"");
    }

    @Test
    void canEditFlagForTheUi() {
        FileRecord plain = file(null);
        FileRecord locked = file(LOCKED);
        assertThat(AccessPolicy.canEdit(ProjectRole.MEMBER, plain, ME)).isTrue();
        assertThat(AccessPolicy.canEdit(ProjectRole.MEMBER, locked, ME)).isFalse();
        assertThat(AccessPolicy.canEdit(ProjectRole.MEMBER, locked, SOMEONE_ELSE)).isTrue();
        assertThat(AccessPolicy.canEdit(ProjectRole.VIEWER, plain, ME)).isFalse();
    }

    @Test
    void roleConversions() {
        assertThat(ProjectRole.fromDb("viewer")).isEqualTo(ProjectRole.VIEWER);
        assertThat(ProjectRole.OWNER.dbValue()).isEqualTo("owner");
        assertThat(ProjectRole.OWNER.canWrite()).isTrue();
        assertThat(ProjectRole.VIEWER.canWrite()).isFalse();
    }

    private static FileRecord file(TaskInfo task) {
        LocalDateTime now = LocalDateTime.now();
        return new FileRecord(1, 1, 101, "a.txt", "00000000-0000-0000-0000-000000000000", "text/plain", 1,
                null, ME, "alice", now, now, task);
    }
}
