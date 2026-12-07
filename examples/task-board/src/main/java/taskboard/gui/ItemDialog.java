package taskboard.gui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.WindowConstants;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;

/**
 * A small modal dialog with a few text fields — the name and the description of a project, the
 * name and the color of a tag. It shows what was wrong with the previous answer; the caller
 * validates through the storage and asks again.
 */
final class ItemDialog extends JDialog {

    private static final long serialVersionUID = 1L;

    private final JTextField[] fields;
    private String[] answer;

    private ItemDialog(final Window owner, final String title, final String[] labels, final String[] initial,
                       final String problem) {
        super(owner, title, ModalityType.APPLICATION_MODAL);
        this.fields = new JTextField[labels.length];
        final JPanel form = new JPanel(new GridBagLayout());
        final GridBagConstraints at = new GridBagConstraints();
        at.insets = new Insets(4, 4, 4, 4);
        at.anchor = GridBagConstraints.WEST;
        for (int i = 0; i < labels.length; i++) {
            at.gridy = i;
            at.gridx = 0;
            form.add(new JLabel(labels[i] + ":"), at);
            at.gridx = 1;
            at.weightx = 1;
            at.fill = GridBagConstraints.HORIZONTAL;
            fields[i] = new JTextField(initial[i], 32);
            form.add(fields[i], at);
        }

        final JButton ok = new JButton("OK");
        ok.addActionListener(event -> accept());
        final JButton cancel = new JButton("Cancel");
        cancel.addActionListener(event -> dispose());
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancel);
        buttons.add(ok);

        final JPanel content = new JPanel(new BorderLayout(0, 8));
        if (problem != null) {
            final JLabel warning = new JLabel("<html><b>" + plain(problem) + "</b></html>");
            warning.setForeground(new Color(0xB00020));
            content.add(warning, BorderLayout.NORTH);
        }
        content.add(form, BorderLayout.CENTER);
        content.add(buttons, BorderLayout.SOUTH);
        content.setBorder(BorderFactory.createEmptyBorder(10, 10, 10, 10));
        setContentPane(content);
        getRootPane().setDefaultButton(ok);
        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        pack();
        setLocationRelativeTo(owner);
    }

    /** The text as HTML shows it — the angle brackets of a message must not become markup. */
    static String plain(final String text) {
        return text.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void accept() {
        answer = new String[fields.length];
        for (int i = 0; i < fields.length; i++) {
            answer[i] = fields[i].getText().trim();
        }
        dispose();
    }

    /**
     * Asks for the fields.
     *
     * @param owner   the window
     * @param title   the title
     * @param labels  the field names
     * @param initial what the fields start with
     * @param problem what was wrong with the last answer, or {@code null}
     * @return the trimmed answers, or {@code null} when cancelled
     */
    static String[] show(final Window owner, final String title, final String[] labels, final String[] initial,
                         final String problem) {
        final ItemDialog dialog = new ItemDialog(owner, title, labels, initial, problem);
        dialog.setVisible(true);
        return dialog.answer;
    }
}
