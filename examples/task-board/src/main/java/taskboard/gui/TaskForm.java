package taskboard.gui;

import taskboard.core.AppException;
import taskboard.core.TaskInput;
import taskboard.model.Project;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.border.LineBorder;
import java.awt.Color;
import java.awt.Component;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The fields of a task: title, status, priority, due date, project, tags, description — and the
 * translation between them and a {@link TaskInput}. A pane, not a dialog: the dialog around it is
 * {@link TaskDialog}; this part builds and tests without a screen.
 *
 * <p>The look: the title is the headline; the status and the priority speak by COLOR (the
 * combos render the colored chips); the tags are the colored toggle chips in each tag's own
 * hue — selected = filled, unselected = the pale tint; the hints live in the tooltips, not
 * on the form.
 */
final class TaskForm extends JPanel {

    private static final long serialVersionUID = 1L;

    /** An entry of the project list; {@code id} is {@code null} for "no project". */
    private record ProjectChoice(String label, Long id) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final Font SECTION = new Font(Font.SANS_SERIF, Font.BOLD, 10);
    private static final Color SECTION_FG = new Color(0x6B7280);
    private static final Color TITLE_FG = new Color(0x111827);
    private static final Color PROBLEM_FG = new Color(0xB00020);

    private final JTextArea title = new JTextArea(2, 40);
    private final JTextArea description = new JTextArea(6, 44);
    /** The acceptance-criteria checkboxes parsed from the "[ ]"/"[x]" lines of the description. */
    private final JPanel criteria = new JPanel();
    private final javax.swing.JScrollPane descriptionScroll =
            new javax.swing.JScrollPane(description);
    private final JComboBox<TaskStatus> status = new JComboBox<>(TaskStatus.values());
    private final JComboBox<Integer> priority = new JComboBox<>(new Integer[] {1, 2, 3, 4, 5});
    private final JTextField due = new JTextField(12);
    private final JComboBox<ProjectChoice> project = new JComboBox<>();
    /** The tags grid: the colored toggle chips, {@link #TAGS_PER_ROW} per row. */
    private final JPanel tagChecks = new JPanel(new GridLayout(0, TAGS_PER_ROW, 8, 6));
    private static final int TAGS_PER_ROW = 10;
    private final Map<Long, JToggleButton> tagBoxes = new LinkedHashMap<>();
    private final Map<Long, String> tagNames = new LinkedHashMap<>();
    private final Map<Long, Color> tagColors = new HashMap<>();
    private final JLabel problem = new JLabel();
    private Set<Long> carried = Set.of();

    TaskForm(final List<Project> projects, final List<Tag> tags) {
        // as wide as a name of a reasonable length: a longer one is cut, and the tip says it whole
        project.setPrototypeDisplayValue(new ProjectChoice("a rather long project name", null));
        project.addItem(new ProjectChoice("No project", null));
        for (final Project item : projects) {
            project.addItem(new ProjectChoice(item.getName(), item.getId()));
        }
        project.setToolTipText(String.valueOf(project.getSelectedItem()));
        project.addActionListener(event -> project.setToolTipText(String.valueOf(project.getSelectedItem())));
        for (final Tag tag : tags) {
            final Color color = parseColor(tag.getColor(), new Color(0x5B6470));
            final JToggleButton chip = new JToggleButton(tag.getName());
            chip.setFocusPainted(false);
            chip.setHorizontalAlignment(JToggleButton.LEFT);
            chip.setBorder(BorderFactory.createEmptyBorder(3, 9, 3, 9));
            chip.addActionListener(event -> styleChip(chip, color, chip.isSelected()));
            styleChip(chip, color, false);
            tagBoxes.put(tag.getId(), chip);
            tagNames.put(tag.getId(), tag.getName());
            tagColors.put(tag.getId(), color);
            tagChecks.add(chip);
        }
        build();
    }

    /** The tags grid, for the layout pin (the test sits in this package). */
    JPanel tagsPanelForPin() {
        return tagChecks;
    }

    private static Color parseColor(final String hex, final Color fallback) {
        if (hex == null || !hex.matches("#?[0-9a-fA-F]{6}")) {
            return fallback;
        }
        final String v = hex.startsWith("#") ? hex.substring(1) : hex;
        return new Color(Integer.parseInt(v, 16));
    }

    /** The chip look: the selected = the tag's own color fill with the readable text. */
    private static void styleChip(final JToggleButton chip, final Color color, final boolean selected) {
        if (selected) {
            chip.setBackground(color);
            chip.setForeground(luminance(color) < 150 ? Color.WHITE : new Color(0x111827));
            chip.setOpaque(true);
            chip.setBorder(new LineBorder(color.darker(), 1, true));
        } else {
            final Color pale = blend(color, Color.WHITE, 0.86f);
            chip.setBackground(pale);
            chip.setForeground(blend(color, Color.BLACK, 0.35f));
            chip.setOpaque(true);
            chip.setBorder(new LineBorder(blend(color, Color.WHITE, 0.55f), 1, true));
        }
    }

    private static double luminance(final Color c) {
        return 0.299 * c.getRed() + 0.587 * c.getGreen() + 0.114 * c.getBlue();
    }

    private static Color blend(final Color c, final Color onto, final float amount) {
        final int r = Math.round(c.getRed() * (1 - amount) + onto.getRed() * amount);
        final int g = Math.round(c.getGreen() * (1 - amount) + onto.getGreen() * amount);
        final int b = Math.round(c.getBlue() * (1 - amount) + onto.getBlue() * amount);
        return new Color(r, g, b);
    }

    private static Color statusColor(final TaskStatus status) {
        return switch (status) {
            case OPEN -> new Color(0x1D76DB);
            case WIP -> new Color(0xB7791F);
            case DONE -> new Color(0x22863A);
            case DRAFT -> new Color(0x6B7280);
        };
    }

    private static Color priorityColor(final int p) {
        return switch (p) {
            case 1 -> new Color(0xB60205);
            case 2 -> new Color(0xD93F0B);
            case 3 -> new Color(0x6B7280);
            case 4 -> new Color(0x8A9199);
            default -> new Color(0xA8AFB6);
        };
    }

    private static String priorityLabel(final int p) {
        return switch (p) {
            case 1 -> "P1 · critical";
            case 2 -> "P2 · high";
            case 3 -> "P3 · normal";
            case 4 -> "P4 · low";
            default -> "P5 · whenever";
        };
    }

    /** The colored chip renderer for the status/priority combos: the colored square + the label. */
    private static <T> void coloredCombo(final JComboBox<T> combo,
                                     final java.util.function.Function<T, Color> color,
                                     final java.util.function.Function<T, String> label) {
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(final JList<?> list, final Object value,
                    final int index, final boolean selected, final boolean focus) {
                super.getListCellRendererComponent(list, value, index, selected, focus);
                @SuppressWarnings("unchecked")
                final T typed = (T) value;
                if (typed instanceof Integer || typed instanceof TaskStatus) {
                    setText(label.apply(typed));
                    setIcon(new javax.swing.Icon() {
                        @Override public void paintIcon(final Component c, final java.awt.Graphics g,
                                                        final int x, final int y) {
                            g.setColor(color.apply(typed));
                            g.fillRoundRect(x, y + 2, 12, 12, 4, 4);
                        }
                        @Override public int getIconWidth() {
                            return 14;
                        }
                        @Override public int getIconHeight() {
                            return 16;
                        }
                    });
                }
                return this;
            }
        });
    }

    private static JLabel section(final String text, final String tooltip) {
        final JLabel l = new JLabel(text);
        l.setFont(SECTION);
        l.setForeground(SECTION_FG);
        l.setToolTipText(tooltip);
        return l;
    }

    private void build() {
        title.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 17));
        title.setForeground(TITLE_FG);
        title.setLineWrap(true);
        title.setWrapStyleWord(true);
        title.setEditable(true);
        title.setBackground(Color.WHITE);
        title.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(0xD1D5DB)),
                BorderFactory.createEmptyBorder(6, 8, 6, 8)));
        title.setToolTipText("the task's title — two lines; the rest goes to the description");
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        description.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        description.setToolTipText("the free-form notes, the links, the findings — the markdown is welcome");
        status.setToolTipText("DRAFT — not yet committed to; WIP — being worked on; DONE — finished");
        priority.setToolTipText("1 = the highest priority, 5 = whenever it fits");
        due.setToolTipText("YYYY-MM-DD, today, tomorrow, +N[d|w|m]; empty = none");
        coloredCombo(status, TaskForm::statusColor, Enum::name);
        coloredCombo(priority, TaskForm::priorityColor, TaskForm::priorityLabel);

        setLayout(new GridBagLayout());
        setBorder(BorderFactory.createEmptyBorder(10, 14, 8, 14));
        final GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(3, 3, 3, 3);
        at.anchor = GridBagConstraints.WEST;
        at.fill = GridBagConstraints.HORIZONTAL;

        at.gridy = 0;
        at.gridx = 0;
        at.gridwidth = 4;
        at.weightx = 1;
        add(title, at);

        at.gridy = 1;
        at.weightx = 0;
        at.gridwidth = 1;
        add(section("STATUS", null), at);
        at.gridx = 1;
        add(section("PRIORITY", null), at);
        at.gridx = 2;
        add(section("DUE", null), at);
        at.gridx = 3;
        add(section("PROJECT", null), at);

        at.gridy = 2;
        at.gridx = 0;
        at.weightx = 1;
        add(status, at);
        at.gridx = 1;
        at.weightx = 1;
        add(priority, at);
        at.gridx = 2;
        at.weightx = 1;
        add(due, at);
        at.gridx = 3;
        at.weightx = 1;
        add(project, at);

        at.gridy = 3;
        at.gridx = 0;
        at.gridwidth = 4;
        at.weightx = 0;
        at.insets = new Insets(10, 3, 3, 3);
        add(section("TAGS", "the click toggles the membership; the color = the tag's own"),
                at);
        at.insets = new Insets(3, 3, 3, 3);

        at.gridy = 4;
        at.gridwidth = 4;
        at.weightx = 1;
        add(tagChecks, at);

        at.gridy = 5;
        at.insets = new Insets(10, 3, 3, 3);
        add(section("DESCRIPTION", null), at);
        at.insets = new Insets(3, 3, 3, 3);

        at.gridy = 6;
        at.weighty = 1;
        at.fill = GridBagConstraints.BOTH;
        descriptionScroll.setVerticalScrollBarPolicy(javax.swing.JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        descriptionScroll.setHorizontalScrollBarPolicy(javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        add(descriptionScroll, at);
        at.fill = GridBagConstraints.HORIZONTAL;
        at.weighty = 0;

        at.gridy = 7;
        at.insets = new Insets(10, 3, 3, 3);
        final JLabel crit = section("ACCEPTANCE CRITERIA",
                "the \"[ ]\"/\"[x]\" lines of the description — the checkbox toggles the text");
        add(crit, at);
        at.insets = new Insets(3, 3, 3, 3);

        at.gridy = 8;
        criteria.setLayout(new javax.swing.BoxLayout(criteria, javax.swing.BoxLayout.Y_AXIS));
        criteria.setOpaque(false);
        add(criteria, at);

        at.gridy = 9;
        problem.setForeground(PROBLEM_FG);
        add(problem, at);
        description.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(final javax.swing.event.DocumentEvent e) { renderCriteria(); }
            @Override public void removeUpdate(final javax.swing.event.DocumentEvent e) { renderCriteria(); }
            @Override public void changedUpdate(final javax.swing.event.DocumentEvent e) { renderCriteria(); }
        });
        renderCriteria();
    }

    /** The acceptance-criteria line: " - [ ] the text" / " - [x] the text". */
    private static final java.util.regex.Pattern CRITERIA =
            java.util.regex.Pattern.compile("^\\s*[-*]\\s*\\[( |x|X)\\]\\s*(.*)$");

    /** Renders the "[ ]"/"[x]" lines of the description as the checkboxes; hides when none. */
    private void renderCriteria() {
        criteria.removeAll();
        final String[] lines = description.getText().split("\n", -1);
        int found = 0;
        for (int i = 0; i < lines.length; i++) {
            final java.util.regex.Matcher m = CRITERIA.matcher(lines[i]);
            if (!m.matches()) {
                continue;
            }
            final boolean done = !m.group(1).isBlank();
            final int lineIndex = i;
            final javax.swing.JCheckBox box = new javax.swing.JCheckBox(m.group(2), done);
            box.setOpaque(false);
            box.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 13));
            box.addActionListener(event -> toggleCriteria(lineIndex));
            criteria.add(box);
            found++;
        }
        final boolean any = found > 0;
        criteria.setVisible(any);
        for (final Component c : getComponents()) {
            if (c instanceof JLabel l && l.getText() != null && l.getText().equals("ACCEPTANCE CRITERIA")) {
                l.setVisible(any);
            }
        }
        criteria.revalidate();
        criteria.repaint();
    }

    /** The checkbox toggle flips the "[ ]"/"[x]" marker of its description line. */
    private void toggleCriteria(final int lineIndex) {
        final String[] lines = description.getText().split("\n", -1);
        if (lineIndex >= lines.length) {
            return;
        }
        final int mark = lines[lineIndex].indexOf("[ ]") >= 0 ? lines[lineIndex].indexOf("[ ]")
                : lines[lineIndex].indexOf("[x]") >= 0 ? lines[lineIndex].indexOf("[x]")
                : lines[lineIndex].indexOf("[X]");
        if (mark < 0) {
            return;
        }
        final int caret = description.getCaretPosition();
        lines[lineIndex] = lines[lineIndex].charAt(mark + 1) == ' '
                ? lines[lineIndex].substring(0, mark) + "[x]" + lines[lineIndex].substring(mark + 3)
                : lines[lineIndex].substring(0, mark) + "[ ]" + lines[lineIndex].substring(mark + 3);
        description.setText(String.join("\n", lines));
        description.setCaretPosition(Math.min(caret, description.getText().length()));
    }

    /** Fills the fields: from the task, or with the defaults of a new one. */
    void show(final Task task) {
        carried = Set.of();
        title.setText(task == null ? "" : task.getTitle());
        description.setText(task == null || task.getDescription() == null ? "" : task.getDescription());
        status.setSelectedItem(task == null ? TaskStatus.OPEN : task.getStatus());
        priority.setSelectedItem(task == null || task.getPriority() < Task.MIN_PRIORITY
                || task.getPriority() > Task.MAX_PRIORITY ? Task.DEFAULT_PRIORITY : task.getPriority());
        due.setText(task == null || task.getDueDate() == null ? "" : task.getDueDate().toString());
        project.setSelectedIndex(0);
        tagBoxes.values().forEach(box -> box.setSelected(false));
        if (task != null) {
            if (task.getParent() != null) {
                selectProject(task.getParent().getId());
            }
            final Set<Long> held = new HashSet<>();
            for (final Tag tag : task.getTags()) {
                held.add(tag.getId());
                final JToggleButton chip = tagBoxes.get(tag.getId());
                if (chip != null) {
                    chip.setSelected(true);
                }
            }
            carried = held;
        }
        restyleChips();
        problem.setText(null);
    }

    /** The chips' look follows their selection state. */
    private void restyleChips() {
        tagBoxes.forEach((id, chip) -> styleChip(chip, tagColors.get(id), chip.isSelected()));
    }

    private void selectProject(final Long id) {
        for (int index = 0; index < project.getItemCount(); index++) {
            if (id.equals(project.getItemAt(index).id())) {
                project.setSelectedIndex(index);
                return;
            }
        }
    }

    /**
     * What the fields say.
     *
     * @param creating whether the input creates a task (the defaults then stay unset)
     * @param today    the day a relative due date counts from
     * @return the input
     * @throws AppException.Validation when the title is empty or the due date is not a date
     */
    TaskInput input(final boolean creating, final LocalDate today) {
        final String text = title.getText().trim();
        if (text.isEmpty()) {
            throw new AppException.Validation("a task needs a title");
        }
        final TaskInput input = new TaskInput();
        input.setTitle(text);
        input.setStatus((TaskStatus) status.getSelectedItem());
        input.setPriority((Integer) priority.getSelectedItem());
        final String dueText = due.getText().trim();
        if (dueText.isEmpty()) {
            if (!creating) {
                input.setDueDate(null);
            }
        } else {
            try {
                input.setDueDate(TaskInput.parseDueDate(dueText, today));
            } catch (final IllegalArgumentException e) {
                throw new AppException.Validation("due date '" + dueText + "' — expected YYYY-MM-DD,"
                        + " today, tomorrow, +N[d|w|m], or empty for none");
            }
        }
        final Long projectId = ((ProjectChoice) project.getSelectedItem()).id();
        if (creating) {
            if (projectId != null) {
                input.setProject(String.valueOf(projectId));
            }
        } else {
            input.setProject(projectId == null ? null : String.valueOf(projectId));
        }
        if (!creating || !description.getText().isBlank()) {
            input.setDescription(description.getText());
        }
        for (final Map.Entry<Long, JToggleButton> entry : tagBoxes.entrySet()) {
            final boolean selected = entry.getValue().isSelected();
            if (selected && !carried.contains(entry.getKey())) {
                input.setAddTags(tagNames.get(entry.getKey()));
            } else if (!selected && carried.contains(entry.getKey())) {
                input.setRemoveTags(tagNames.get(entry.getKey()));
            }
        }
        return input;
    }

    /** Shows what was wrong with the last answer — the dialog stays open. */
    void problem(final String message) {
        problem.setText(message);
    }

    /** What the last answer was refused with, or {@code null} when nothing was. */
    String problem() {
        return problem.getText();
    }

    String titleText() {
        return title.getText();
    }

    void titleText(final String text) {
        title.setText(text);
    }

    String dueText() {
        return due.getText();
    }

    void dueText(final String text) {
        due.setText(text);
    }

    void status(final TaskStatus value) {
        status.setSelectedItem(value);
    }

    /** Checks the tag with this name, or none when the list does not have it. */
    void tag(final String name, final boolean selected) {
        tagBoxes.forEach((id, chip) -> {
            if (tagNames.get(id).equals(name)) {
                chip.setSelected(selected);
            }
        });
        restyleChips();
    }

    void project(final Long id) {
        if (id == null) {
            project.setSelectedIndex(0);
        } else {
            selectProject(id);
        }
    }
}
