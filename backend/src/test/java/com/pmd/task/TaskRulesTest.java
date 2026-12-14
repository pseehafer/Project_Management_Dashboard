package com.pmd.task;

import static com.pmd.task.TaskRules.DONE;
import static com.pmd.task.TaskRules.IN_PROGRESS;
import static com.pmd.task.TaskRules.REVIEW;
import static com.pmd.task.TaskRules.TODO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

import com.pmd.common.ApiException;
import com.pmd.task.TaskRules.Via;

/** How a task may change column, and who has it afterwards (Req 11, Kanban Workflow, Peer Review). */
class TaskRulesTest {

    static final int KADEN = 1;
    static final int BOB = 2;

    @Test
    void startingAnUnassignedTaskGivesItToTheMover() {
        assertThat(TaskRules.assigneeAfterMove(TODO, IN_PROGRESS, null, BOB)).isEqualTo(BOB);
    }

    @Test
    void startingATaskSomeoneAlreadyHasKeepsThem() {
        assertThat(TaskRules.assigneeAfterMove(TODO, IN_PROGRESS, KADEN, BOB)).isEqualTo(KADEN);
        assertThat(TaskRules.assigneeAfterMove(REVIEW, IN_PROGRESS, KADEN, BOB)).isEqualTo(KADEN);
    }

    @Test
    void givingATaskBackClearsTheAssignee() {
        assertThat(TaskRules.assigneeAfterMove(IN_PROGRESS, TODO, KADEN, KADEN)).isNull();
        assertThat(TaskRules.assigneeAfterMove(REVIEW, TODO, KADEN, BOB)).isNull();
    }

    @Test
    void reviewAndDoneKeepTheAssignee() {
        assertThat(TaskRules.assigneeAfterMove(IN_PROGRESS, REVIEW, KADEN, BOB)).isEqualTo(KADEN);
        assertThat(TaskRules.assigneeAfterMove(REVIEW, DONE, KADEN, BOB)).isEqualTo(KADEN);
    }

    @Test
    void stayingInTheSameColumnChangesNothing() {
        assertThat(TaskRules.assigneeAfterMove(IN_PROGRESS, IN_PROGRESS, KADEN, BOB)).isEqualTo(KADEN);
        assertThat(TaskRules.assigneeAfterMove(TODO, TODO, KADEN, BOB)).isEqualTo(KADEN);
        assertThat(TaskRules.assigneeAfterMove(IN_PROGRESS, IN_PROGRESS, null, BOB)).isNull();
    }

    // ---------------------------------------------------------------- the workflow (Kanban Workflow, Peer Review)

    @Test
    void cardsMoveForwardOneColumnOrBackFromInProgress() {
        assertThat(TaskRules.movesFrom(TODO)).containsExactly(IN_PROGRESS);
        assertThat(TaskRules.movesFrom(IN_PROGRESS)).containsExactly(TODO, REVIEW);
        assertThat(TaskRules.movesFrom(REVIEW)).isEmpty();
        assertThat(TaskRules.movesFrom(DONE)).isEmpty();
    }

    @Test
    void onlyChangesThatTakeAWorkInProgressAwayFromItsAssigneeCount() {
        TaskInfo bobsTask = new TaskInfo(10, 1, "Design database", IN_PROGRESS, BOB, "bob");
        assertThat(TaskRules.takesSomeonesWork(bobsTask, TODO, null, KADEN)).isTrue();
        assertThat(TaskRules.takesSomeonesWork(bobsTask, REVIEW, BOB, KADEN)).isTrue();
        assertThat(TaskRules.takesSomeonesWork(bobsTask, IN_PROGRESS, KADEN, KADEN)).isTrue();
        assertThat(TaskRules.takesSomeonesWork(bobsTask, IN_PROGRESS, BOB, KADEN)).isFalse(); // reorder or rename
        assertThat(TaskRules.takesSomeonesWork(bobsTask, TODO, null, BOB)).isFalse(); // bob gives it back
        TaskInfo unassigned = new TaskInfo(10, 1, "Design database", IN_PROGRESS, null, null);
        assertThat(TaskRules.takesSomeonesWork(unassigned, REVIEW, null, KADEN)).isFalse();
        TaskInfo inReview = new TaskInfo(13, 1, "Mockups", REVIEW, BOB, "bob");
        assertThat(TaskRules.takesSomeonesWork(inReview, TODO, null, KADEN)).isFalse();
    }

    @Test
    void aTaskInReviewAlwaysBelongsToSomeoneAndKeepsThem() {
        TaskRules.requireReviewAssignee(IN_PROGRESS, REVIEW, KADEN, KADEN);
        TaskRules.requireReviewAssignee(REVIEW, REVIEW, KADEN, KADEN);
        TaskRules.requireReviewAssignee(IN_PROGRESS, TODO, KADEN, null);
        assertThatThrownBy(() -> TaskRules.requireReviewAssignee(IN_PROGRESS, REVIEW, null, null))
                .hasMessage("Assign the task to whoever worked on it before sending it to Review");
        assertThatThrownBy(() -> TaskRules.requireReviewAssignee(REVIEW, REVIEW, KADEN, BOB))
                .hasMessage("Who a task is assigned to can't change while it is in Review");
        assertThatThrownBy(() -> TaskRules.requireReviewAssignee(REVIEW, REVIEW, KADEN, null))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void onlyReviewWaitsForADecision() {
        assertThat(TaskRules.STATUSES).filteredOn(TaskRules::awaitsReview).containsExactly(REVIEW);
    }

    @Test
    void decisionsSendAReviewTaskToDoneOrBackToTodo() {
        assertThat(TaskRules.afterDecision(REVIEW, Via.APPROVE)).isEqualTo(DONE);
        assertThat(TaskRules.afterDecision(REVIEW, Via.REQUEST_CHANGES)).isEqualTo(TODO);
        assertThatThrownBy(() -> TaskRules.afterDecision(IN_PROGRESS, Via.APPROVE))
                .isInstanceOf(ApiException.class)
                .hasMessage("Only tasks in Review can be approved or sent back");
    }

    @Test
    void reviewNotesAreTrimmedAndRequired() {
        assertThat(TaskRules.reviewNote("  Fix the header\r\nand the footer  ")).isEqualTo("Fix the header\nand the footer");
        assertThatThrownBy(() -> TaskRules.reviewNote(null)).hasMessage("Say what needs to change");
    }
}
