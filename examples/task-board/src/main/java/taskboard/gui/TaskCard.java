package taskboard.gui;

import taskboard.gui.TaskSections;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * The read view of a task — the card that mirrors the markdown filing: the code badge and the
 * title on top, the status/priority/project/due and the tags as colored chips (the frontmatter),
 * the Summary and the Acceptance criteria split out of the description, the provenance footer.
 * A pane, not a dialog: this part builds and tests without a screen; the dialog around it is
 * {@link #show}, and its Edit button leads back into the editor ({@link TaskDialog}).
 *
 * <p>The description convention: the "[ ]"/"[x]" lines are the acceptance criteria, everything
 * else is the summary — the same parsing the editor ({@link TaskForm}) uses.
 */
final class TaskCard extends JPanel {

    private static final long serialVersionUID = 1L;

    /** The "[CODE]" prefix of a title, the handle a task is known by — optional. */
    static final java.util.regex.Pattern CODE =
            java.util.regex.Pattern.compile("^\\[([A-Za-z0-9][A-Za-z0-9-]*)\\]\\s*(.*)$");

    /** The acceptance-criteria line: " - [ ] the text" / " - [x] the text" (as in TaskForm). */
    private static final java.util.regex.Pattern CRITERIA =
            java.util.regex.Pattern.compile("^\\s*[-*]\\s*\\[( |x|X)\\]\\s*(.*)$");

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JLabel code = new JLabel();
    private final JTextArea title = new JTextArea(2, 40);
    private final JPanel meta = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 2));
    private final JTextArea summary = new JTextArea(6, 44);
    private final javax.swing.JScrollPane summaryScroll = new javax.swing.JScrollPane(summary);
    private final JLabel summarySection = TaskForm.section("SUMMARY", null);
    private final JLabel acceptanceSection = new JLabel();
    private final JPanel criteria = new JPanel(new GridLayout(0, 1));
    private final JPanel sectionsPanel = new JPanel(new java.awt.BorderLayout());
    private final JLabel provenance = new JLabel();

    private final long number;

    /** Builds the card of one task; the pieces stay reachable for the pins (this package). */
    TaskCard(final Task task) {
        number = task.getId();
        title.setEditable(false);
        title.setFocusable(false);
        title.setLineWrap(true);
        title.setWrapStyleWord(true);
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 17));
        title.setForeground(TaskForm.TITLE_FG);
        title.setBackground(null);
        title.setBorder(null);
        summary.setEditable(false);
        summary.setFocusable(false);
        summary.setLineWrap(true);
        summary.setWrapStyleWord(true);
        summary.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        summary.setBackground(null);
        summary.setBorder(null);
        code.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 12));
        code.setOpaque(true);
        code.setBackground(new Color(0x111827));
        code.setForeground(Color.WHITE);
        code.setBorder(BorderFactory.createEmptyBorder(3, 9, 3, 9));
        code.setVisible(false);
        acceptanceSection.setFont(TaskForm.SECTION);
        acceptanceSection.setForeground(TaskForm.SECTION_FG);
        provenance.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 11));
        provenance.setForeground(TaskForm.SECTION_FG);
        criteria.setOpaque(false);
        meta.setOpaque(false);

        fill(task);
        layout_();
    }

    /** Puts the task on the card: the header, the meta chips, the sections, the footer. */
    private void fill(final Task task) {
        final java.util.regex.Matcher m = CODE.matcher(task.getTitle());
        if (m.matches()) {
            code.setText(m.group(1).toUpperCase(java.util.Locale.ROOT));
            code.setVisible(true);
            title.setText(m.group(2));
        } else {
            title.setText(task.getTitle());
        }
        meta.add(chip(enumName(task.getStatus()), TaskForm.statusColor(orDefault(task.getStatus()))));
        if (task.getPriority() >= Task.MIN_PRIORITY && task.getPriority() <= Task.MAX_PRIORITY) {
            meta.add(chip(TaskForm.priorityLabel(task.getPriority()),
                    TaskForm.priorityColor(task.getPriority())));
        }
        if (task.getDueDate() != null) {
            meta.add(chip("due " + task.getDueDate(), new Color(0x5B6470)));
        }
        if (task.getParent() != null && task.getParent().getName() != null) {
            meta.add(chip(task.getParent().getName(), new Color(0x5B6470)));
        }
        for (final Tag tag : task.getTags()) {
            meta.add(chip(tag.getName(), TaskForm.parseColor(tag.getColor(), new Color(0x5B6470))));
        }

        final String description = task.getDescription() == null ? "" : task.getDescription();
        final List<String> prose = new ArrayList<>();
        for (final String line : description.split("\n", -1)) {
            if (CRITERIA.matcher(line).matches()) {
                criteria.add(criterion(line));
            } else {
                prose.add(line);
            }
        }
        summary.setText(String.join("\n", prose).strip());
        final boolean hasSummary = !summary.getText().isEmpty();
        summary.setVisible(hasSummary);
        summarySection.setVisible(hasSummary);
        final int total = criteria.getComponentCount();
        int done = 0;
        for (final String line : description.split("\n", -1)) {
            final java.util.regex.Matcher cm = CRITERIA.matcher(line);
            if (cm.matches() && !cm.group(1).isBlank()) {
                done++;
            }
        }
        acceptanceSection.setText("ACCEPTANCE  " + done + "/" + total);
        acceptanceSection.setVisible(total > 0);
        criteria.setVisible(total > 0);

        // Sections: ## headings → header + body blocks
//        sectionsPanel.removeAll();
//        sectionsPanel.setLayout(new java.awt.GridLayout(0, 1));
//        final List<TaskSections.Section> parsed = TaskSections.parse(description);
//        for (final TaskSections.Section sec : parsed) {
//            final JLabel secHeader = new JLabel(sec.title());
//            secHeader.setFont(TaskForm.SECTION);
//            secHeader.setForeground(TaskForm.SECTION_FG);
//            secHeader.setBorder(BorderFactory.createEmptyBorder(10, 3, 3, 3));
//            sectionsPanel.add(secHeader);
//            final JTextArea secBody = new JTextArea(sec.content());
//            secBody.setEditable(false);
//            secBody.setFocusable(false);
//            secBody.setLineWrap(true);
//            secBody.setWrapStyleWord(true);
//            secBody.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
//            secBody.setBackground(null);
//            secBody.setBorder(null);
//            final javax.swing.JScrollPane secScroll = new javax.swing.JScrollPane(secBody);
//            secScroll.setVerticalScrollBarPolicy(javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
//            secScroll.setHorizontalScrollBarPolicy(javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
//            secScroll.setBorder(BorderFactory.createEmptyBorder(0, 3, 3, 3));
//            sectionsPanel.add(secScroll);
//        }

        final List<String> stamps = new ArrayList<>();
        if (task.getCreatedAt() != null) {
            stamps.add("created " + STAMP.format(task.getCreatedAt()));
        }
        if (task.getUpdatedAt() != null) {
            stamps.add("updated " + STAMP.format(task.getUpdatedAt()));
        }
        provenance.setText(String.join(" · ", stamps));
        provenance.setVisible(!stamps.isEmpty());
    }

    /** The GridBag of the card: the header, the title, the meta, the sections, the footer. */
    private void layout_() {
        setLayout(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(10, 14, 8, 14));
        final GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(3, 3, 3, 3);
        at.anchor = GridBagConstraints.WEST;
        at.fill = GridBagConstraints.HORIZONTAL;

        at.gridy = 0;
        at.gridx = 0;
        at.weightx = 0;
        add(code, at);
        at.gridx = 1;
        at.weightx = 1;
        final JLabel id = new JLabel("#" + number);
        id.setForeground(TaskForm.SECTION_FG);
        id.setHorizontalAlignment(JLabel.RIGHT);
        add(id, at);

        at.gridy = 1;
        at.gridx = 0;
        at.gridwidth = 2;
        add(title, at);

        at.gridy = 2;
        at.insets = new Insets(6, 3, 3, 3);
        add(meta, at);
        at.insets = new Insets(3, 3, 3, 3);

        at.gridy = 3;
        at.insets = new Insets(10, 3, 3, 3);
        add(summarySection, at);
        at.gridy = 4;
        at.weighty = 1;
        at.fill = GridBagConstraints.BOTH;
        summaryScroll.setVerticalScrollBarPolicy(javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        summaryScroll.setHorizontalScrollBarPolicy(javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(summaryScroll, at);
        at.fill = GridBagConstraints.HORIZONTAL;
        at.weighty = 0;

        at.gridy = 5;
        at.insets = new Insets(10, 3, 3, 3);
        add(acceptanceSection, at);
        at.gridy = 6;
        at.insets = new Insets(3, 3, 3, 3);
        add(criteria, at);

        at.gridy = 7;
        at.insets = new Insets(10, 3, 3, 3);
        sectionsPanel.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 0));
        add(sectionsPanel, at);

        at.gridy = 8;
        at.insets = new Insets(10, 3, 3, 3);
        add(provenance, at);
    }

    /** A colored chip label: the fill = the color, the text reads on it. */
    private static JLabel chip(final String text, final Color color) {
        final JLabel chip = new JLabel(text);
        chip.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 11));
        chip.setBackground(color);
        chip.setForeground(TaskForm.luminance(color) < 150 ? Color.WHITE : new Color(0x111827));
        chip.setOpaque(true);
        chip.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(color.darker(), 1, true),
                BorderFactory.createEmptyBorder(2, 8, 2, 8)));
        return chip;
    }

    /** The read-only checkbox of one criteria line. */
    private static JCheckBox criterion(final String line) {
        final java.util.regex.Matcher m = CRITERIA.matcher(line);
        if (!m.matches()) {
            return new JCheckBox(line);
        }
        final JCheckBox box = new JCheckBox(m.group(2), !m.group(1).isBlank());
        box.setEnabled(false);
        box.setOpaque(false);
        box.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
        return box;
    }

    private static String enumName(final TaskStatus status) {
        return status == null ? "" : status.name();
    }

    private static TaskStatus orDefault(final TaskStatus status) {
        return status == null ? TaskStatus.OPEN : status;
    }

    // ── the pins (the tests sit in this package) ──────────────────────────────────────────────

    /** The meta chips row, for the layout pin (the tests sit in this package). */
    javax.swing.JPanel metaPanelForPin() {
        return meta;
    }

    String codeText() {
        return code.isVisible() ? code.getText() : null;
    }

    String titleText() {
        return title.getText();
    }

    String summaryText() {
        return summary.getText();
    }

    boolean summaryVisible() {
        return summarySection.isVisible();
    }

    String acceptanceText() {
        return acceptanceSection.getText();
    }

    boolean acceptanceVisible() {
        return acceptanceSection.isVisible();
    }

    int criteriaCount() {
        return criteria.getComponentCount();
    }

    boolean criterionChecked(final int index) {
        return ((JCheckBox) criteria.getComponent(index)).isSelected();
    }

    String provenanceText() {
        return provenance.isVisible() ? provenance.getText() : null;
    }

    // ── the dialog ─────────────────────────────────────────────────────────────────────────────

    /**
     * Opens the card and returns when it closes. The Edit button closes the card and runs the
     * given action — the caller opens the editor and refreshes the screens on a save.
     *
     * @param owner  the window
     * @param task   the task to show
     * @param onEdit what a click on Edit runs after the card closes
     */
    static void show(final Window owner, final Task task, final Runnable onEdit) {
        final JDialog dialog = new JDialog(owner, "Task #" + task.getId(), JDialog.ModalityType.APPLICATION_MODAL);
        final TaskCard card = new TaskCard(task);

        final JButton edit = new JButton("Edit");
        edit.addActionListener(event -> {
            dialog.dispose();
            onEdit.run();
        });
        final JButton close = new JButton("Close");
        close.addActionListener(event -> dialog.dispose());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(close);
        buttons.add(edit);

        dialog.setLayout(new BorderLayout(8, 8));
        dialog.add(card, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        ((JPanel) dialog.getContentPane()).setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        dialog.getRootPane().setDefaultButton(close);
        dialog.getRootPane().registerKeyboardAction(event -> dialog.dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        dialog.pack();
        dialog.setMinimumSize(dialog.getSize());
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
    }
}
