package taskboard.gui;

import taskboard.model.Task;

import java.util.ArrayList;
import java.util.LinkedList;
import java.util.List;

/**
 * A {@link Host} for tests: no dialogs. The storage actions run as they are and their failures
 * are recorded; the answers of {@code ask} and {@code choose} are scripted.
 */
final class RecordingHost implements Host {

    /** What the guarded actions answered with "{@code what}: {@code message}". */
    final List<String> failures = new ArrayList<>();

    /** The problems the dialogs were reopened with, in order; {@code null} for a first ask. */
    final List<String> problemsShown = new ArrayList<>();

    /** The questions asked. */
    final List<String> questions = new ArrayList<>();

    /** The answers of {@code ask}, in order; {@code null} stands for a cancel. */
    final List<String[]> answers = new LinkedList<>();

    /** How many times a change was announced. */
    int changes;

    /** What {@code choose} answers: the index of the button, -1 for a closed dialog. */
    int answer;

    /** What {@code editTask} answers. */
    boolean editResult;

    /** The tasks {@code editTask} was asked about, in order; {@code null} stands for a new task. */
    final List<Task> edits = new ArrayList<>();

    @Override
    public void guarded(final String what, final Runnable action) {
        try {
            action.run();
        } catch (taskboard.core.AppException e) {
            failures.add(what + ": " + e.getMessage());
        }
    }

    @Override
    public void changed() {
        changes++;
    }

    @Override
    public String[] ask(final String title, final String[] labels, final String[] initial, final String problem) {
        problemsShown.add(problem);
        return answers.isEmpty() ? null : answers.remove(0);
    }

    @Override
    public int choose(final String title, final String message, final String[] options) {
        questions.add(message);
        return answer;
    }

    @Override
    public boolean editTask(final Task task) {
        edits.add(task);
        return editResult;
    }

    /** The tasks shown in the card, in order — the pin reads it. */
    final List<Task> shown = new ArrayList<>();

    @Override
    public void showTask(final Task task) {
        if (task != null) {
            shown.add(task);
        }
    }
}
