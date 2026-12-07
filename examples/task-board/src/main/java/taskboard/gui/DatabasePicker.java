package taskboard.gui;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The startup folder chooser: the known databases from the recents, an entry to open one, and
 * a field to create a new database at any location. Shown when the data folder was NOT given
 * explicitly (an explicit {@code --data}/environment answer opens directly — the scripts and
 * the agents never see this dialog).
 */
public final class DatabasePicker {

    private DatabasePicker() {
    }

    /**
     * The modal pick. Returns the chosen folder, or {@code null} when the user cancelled —
     * the caller exits without opening anything.
     */
    public static Path pick(final Path home, final Path defaultFolder) {
        final List<Path> known = new ArrayList<>(Databases.load(home));
        if (!known.contains(defaultFolder)) {
            known.add(0, defaultFolder);
        }

        final JDialog dialog = new JDialog((java.awt.Frame) null, "Choose a database", true);
        dialog.setLayout(new BorderLayout(8, 8));

        final JLabel hint = new JLabel("The databases this application has opened — pick one, or create a new one below:");
        hint.setBorder(BorderFactory.createEmptyBorder(4, 8, 0, 8));
        dialog.add(hint, BorderLayout.NORTH);

        final JList<Path> list = new JList<>(known.toArray(new Path[0]));
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setSelectedIndex(0);
        list.setPrototypeCellValue(home.resolve("storage"));
        dialog.add(new JScrollPane(list), BorderLayout.CENTER);

        final JPanel south = new JPanel();
        south.setLayout(new BoxLayout(south, BoxLayout.Y_AXIS));
        final JPanel newRow = new JPanel(new BorderLayout(6, 0));
        newRow.setBorder(BorderFactory.createEmptyBorder(4, 0, 4, 0));
        newRow.add(new JLabel("New database at:"), BorderLayout.WEST);
        final JTextField newPath = new JTextField();
        newRow.add(newPath, BorderLayout.CENTER);
        south.add(newRow);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        final JButton open = new JButton("Open selected");
        final JButton create = new JButton("Create new");
        final JButton cancel = new JButton("Cancel");
        buttons.add(cancel);
        buttons.add(create);
        buttons.add(open);
        south.add(buttons);
        south.setBorder(BorderFactory.createEmptyBorder(0, 8, 8, 8));
        dialog.add(south, BorderLayout.SOUTH);

        final Path[] answer = {null};
        open.addActionListener(event -> {
            final Path selected = list.getSelectedValue();
            if (selected != null) {
                answer[0] = selected;
                dialog.dispose();
            }
        });
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(final java.awt.event.MouseEvent event) {
                if (event.getClickCount() == 2) {
                    open.doClick();
                }
            }
        });
        create.addActionListener(event -> {
            final String text = newPath.getText().trim();
            if (text.isEmpty()) {
                return;
            }
            try {
                final Path folder = Path.of(text).toAbsolutePath().normalize();
                Files.createDirectories(folder);
                answer[0] = folder;
                dialog.dispose();
            } catch (final Exception e) {
                JOptionPane.showMessageDialog(dialog, "Cannot create " + text + ": " + e.getMessage(),
                        "Create failed", JOptionPane.ERROR_MESSAGE);
            }
        });
        cancel.addActionListener(event -> dialog.dispose());
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        dialog.setSize(new Dimension(620, 340));
        dialog.setLocationRelativeTo(null);
        dialog.setVisible(true);

        return answer[0];
    }
}
