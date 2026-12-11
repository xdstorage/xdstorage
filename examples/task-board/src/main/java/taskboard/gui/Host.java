package taskboard.gui;

import taskboard.model.Task;

/**
 * What a screen needs from the window: storage calls that cannot kill the window, the dialogs,
 * and a refresh of every screen after a change. The window implements it; a test can too.
 */
interface Host {

    /**
     * Runs an action on the storage. An error is shown to the user and the window stays.
     *
     * @param what   the sentence that names the action when it fails — {@code "The tasks could not
     *               be listed"}
     * @param action the action
     */
    void guarded(String what, Runnable action);

    /** Something changed: every screen refreshes. */
    void changed();

    /**
     * Asks for a few fields.
     *
     * @param title   the dialog title
     * @param labels  the field names
     * @param initial what the fields start with
     * @param problem what was wrong with the last answer, shown in red; {@code null} for none
     * @return the trimmed answers, or {@code null} when cancelled
     */
    String[] ask(String title, String[] labels, String[] initial, String problem);

    /**
     * A question with buttons.
     *
     * @param title   the dialog title
     * @param message the question
     * @param options the buttons, the safest first (it is the default)
     * @return the index of the button, or -1 when the dialog was closed
     */
    int choose(String title, String message, String[] options);

    /**
     * Opens the task editor.
     *
     * @param task the task to edit, or {@code null} for a new one
     * @return whether something was saved
     */
    boolean editTask(Task task);

    /**
     * Opens the task card — the read view (the markdown-shaped one). The edit stays one button
     * inside the card.
     *
     * @param task the task to show
     */
    void showTask(Task task);
}
