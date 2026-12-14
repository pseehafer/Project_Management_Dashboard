package com.pmd.task;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Collectors;

import com.pmd.common.ApiException;

/**
 * The Kanban board's rules: what people may type into the Add Task, Edit Task and Request changes
 * forms, how a task may change column, and who has it afterwards. The checks return the cleaned
 * value or throw an error with a message the page can show as-is. Limits match the column sizes in
 * the {@code task} and {@code task_review} tables.
 */
public final class TaskRules {

    public static final int MAX_NAME_LENGTH = 100;
    public static final int MAX_DESCRIPTION_LENGTH = 1000;
    public static final int MAX_NOTE_LENGTH = 2000;

    public static final String TODO = "todo";
    public static final String IN_PROGRESS = "in_progress";
    public static final String REVIEW = "review";
    public static final String DONE = "done";

    /** The board's columns, left to right, as stored in task.status. */
    public static final List<String> STATUSES = List.of(TODO, IN_PROGRESS, REVIEW, DONE);

    /**
     * How a task changes column: by moving its card (drag and drop, "Move to..." or the Edit
     * dialog's Status), or by a reviewer's decision, stored in task_review.decision.
     */
    public enum Via {
        MOVE, APPROVE, REQUEST_CHANGES
    }

    /**
     * Every column change there is, and how it is made (Kanban Workflow, Peer Review). Tasks go To
     * Do, In Progress, Review, Done; whoever has one in progress can give it back; a task leaves
     * Review only through a teammate's decision; Done is the end.
     */
    private static final Map<String, Map<String, Via>> TRANSITIONS = Map.of(
            TODO, Map.of(IN_PROGRESS, Via.MOVE),
            IN_PROGRESS, Map.of(REVIEW, Via.MOVE, TODO, Via.MOVE),
            REVIEW, Map.of(DONE, Via.APPROVE, TODO, Via.REQUEST_CHANGES),
            DONE, Map.of());

    /** For each column, the columns a card in it can be moved to, left to right. */
    private static final Map<String, List<String>> MOVES = STATUSES.stream().collect(Collectors.toMap(
            from -> from,
            from -> STATUSES.stream().filter(to -> TRANSITIONS.get(from).get(to) == Via.MOVE).toList()));

    private TaskRules() {
    }

    /** The columns a card can be moved to from this one, left to right, for the board's menus. */
    public static List<String> movesFrom(String status) {
        return MOVES.get(status);
    }

    /** 409 unless a card may be moved from one column to the other. Reordering within a column is always fine. */
    public static void requireMove(String from, String to) {
        if (from.equals(to) || TRANSITIONS.get(from).get(to) == Via.MOVE) {
            return;
        }
        if (REVIEW.equals(from)) {
            throw ApiException.conflict("INVALID_MOVE",
                    "A task leaves Review when a teammate approves it or requests changes");
        }
        throw ApiException.conflict("INVALID_MOVE", "Tasks move To Do → In Progress → Review → Done");
    }

    /**
     * Protected Work: a task in progress belongs to its assignee. Taking it out of In Progress or
     * giving it to someone else is for them, or the project owner, to do; reordering it within the
     * column and editing its text are not.
     *
     * @param after who will have the task once it is in {@code to}
     * @return whether the change takes someone else's work in progress out of their hands
     */
    public static boolean takesSomeonesWork(TaskInfo task, String to, Integer after, int userId) {
        return task.isLockedFor(userId) && (!IN_PROGRESS.equals(to) || !task.assigneeId().equals(after));
    }

    /**
     * Peer Review needs to know whose work a task in Review is, so that person can't approve it: a
     * task goes to Review only with an assignee, and keeps that assignee until a reviewer decides.
     *
     * @param before who has the task now
     * @param after  who will have it once it is in {@code to}
     */
    public static void requireReviewAssignee(String from, String to, Integer before, Integer after) {
        if (!REVIEW.equals(to)) {
            return;
        }
        if (REVIEW.equals(from) && !Objects.equals(before, after)) {
            throw ApiException.conflict("ASSIGNEE_LOCKED",
                    "Who a task is assigned to can't change while it is in Review");
        }
        if (!REVIEW.equals(from) && after == null) {
            throw ApiException.conflict("NO_ASSIGNEE", "Assign the task to whoever worked on it before sending it to Review");
        }
    }

    /** Whether a task in this column is waiting for a reviewer's decision. */
    public static boolean awaitsReview(String status) {
        return REVIEW.equals(status);
    }

    /** Where a reviewer's decision sends the task, or 409 if it isn't waiting for one. */
    public static String afterDecision(String from, Via decision) {
        return TRANSITIONS.get(from).entrySet().stream()
                .filter(change -> change.getValue() == decision)
                .map(Map.Entry::getKey)
                .findFirst()
                .orElseThrow(() -> ApiException.conflict("TASK_NOT_IN_REVIEW",
                        "Only tasks in Review can be approved or sent back"));
    }

    /** What needs to change, from Request changes. Line breaks inside it are kept. */
    public static String reviewNote(String raw) {
        String note = raw == null ? "" : raw.replace("\r\n", "\n").strip();
        if (note.isEmpty()) {
            throw ApiException.badRequest("INVALID_NOTE", "Say what needs to change");
        }
        if (note.length() > MAX_NOTE_LENGTH) {
            throw ApiException.badRequest("INVALID_NOTE", "Notes can be at most " + MAX_NOTE_LENGTH + " characters");
        }
        return note;
    }

    public static String name(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty()) {
            throw ApiException.badRequest("INVALID_TASK_NAME", "Give the task a name");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.badRequest("INVALID_TASK_NAME",
                    "Task names can be at most " + MAX_NAME_LENGTH + " characters");
        }
        return name;
    }

    /** @return the description, or null when it was left empty */
    public static String description(String raw) {
        String description = raw == null ? "" : raw.strip();
        if (description.length() > MAX_DESCRIPTION_LENGTH) {
            throw ApiException.badRequest("INVALID_DESCRIPTION",
                    "Descriptions can be at most " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return description.isEmpty() ? null : description;
    }

    /** @return the status, if it is one of the board's columns */
    public static String status(String raw) {
        if (raw == null || !STATUSES.contains(raw)) {
            throw ApiException.badRequest("INVALID_STATUS", "Choose To Do, In Progress, Review or Done");
        }
        return raw;
    }

    /** @return where in the column the card goes: null means the bottom */
    public static int position(Integer raw) {
        if (raw == null) {
            return Integer.MAX_VALUE;
        }
        if (raw < 0) {
            throw ApiException.badRequest("INVALID_POSITION", "Position can't be negative");
        }
        return raw;
    }

    /**
     * Who has the task after it changes column (Req 11, Task Ownership). Starting it (into In
     * Progress) gives it to whoever moved it if nobody has it, so its files lock for everyone else;
     * someone who already has it keeps it, so moving a card out and back can't take their work.
     * Giving it back (into To Do) clears it; Review and Done keep it. Staying in the same column
     * changes nothing.
     *
     * @param assignee who has it now, or for the Edit dialog the person picked there (null for Nobody)
     */
    public static Integer assigneeAfterMove(String from, String to, Integer assignee, int moverId) {
        if (from.equals(to)) {
            return assignee;
        }
        return switch (to) {
            case TODO -> null;
            case IN_PROGRESS -> assignee != null ? assignee : moverId;
            default -> assignee;
        };
    }

    /** The column's title on the board, for messages. */
    public static String statusLabel(String status) {
        return switch (status) {
            case TODO -> "To Do";
            case IN_PROGRESS -> "In Progress";
            case REVIEW -> "Review";
            default -> "Done";
        };
    }
}
