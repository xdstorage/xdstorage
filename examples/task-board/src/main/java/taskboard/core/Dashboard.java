package taskboard.core;

import taskboard.model.Task;

import java.time.LocalDate;
import java.util.List;

/**
 * The dashboard: how many tasks sit in every status, and the dated work that is not done yet.
 *
 * @param today    the day the relative windows count from
 * @param draft    tasks in {@code DRAFT}
 * @param open     tasks in {@code OPEN}
 * @param inProgress tasks in {@code WIP}
 * @param done     tasks in {@code DONE}
 * @param overdue  not-done tasks due before today
 * @param dueToday not-done tasks due today
 * @param upcoming not-done tasks due within the week after today
 */
public record Dashboard(LocalDate today, long draft, long open, long inProgress, long done,
                        List<Task> overdue, List<Task> dueToday, List<Task> upcoming) {

    public Dashboard {
        overdue = List.copyOf(overdue);
        dueToday = List.copyOf(dueToday);
        upcoming = List.copyOf(upcoming);
    }

    /** The not-done tasks: draft + open + in progress. */
    public long active() {
        return draft + open + inProgress;
    }

    /** Every task in every status. */
    public long total() {
        return active() + done;
    }
}
