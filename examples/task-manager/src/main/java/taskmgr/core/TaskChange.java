package taskmgr.core;

/**
 * One task of a bulk change: the task and what to change on it — an item of the array
 * {@code edit --input} takes, or one of the ids the command line names.
 *
 * @param id      the task
 * @param changes what to change — see {@link TaskInput}
 */
public record TaskChange(long id, TaskInput changes) {
}
