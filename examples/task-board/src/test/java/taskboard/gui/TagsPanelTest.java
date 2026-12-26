package taskboard.gui;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.TaskManager;
import taskboard.model.Tag;

import javax.swing.Icon;
import javax.swing.JLabel;
import java.awt.Color;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The tags tab without a display: the name cell carries the tag's colour as a chip — the coloured
 * tag burns its own, the colourless one stands neutral.
 */
class TagsPanelTest {

    @TempDir
    Path temp;

    private TaskManager manager;
    private RecordingHost host;
    private TagsPanel panel;

    @BeforeEach
    void open() {
        manager = TaskManager.open(temp.resolve("data"));
        host = new RecordingHost();
        panel = new TagsPanel(manager, host);
    }

    @AfterEach
    void close() {
        manager.close();
    }

    @Test
    @DisplayName("the name cell carries the tag's colour as a chip — and a colourless tag a neutral one")
    void nameCellsCarryColourChips() {
        manager.createTag("bug", "#C0392B");
        manager.createTag("docs", null);
        panel.refresh();

        final JLabel bug = (JLabel) panel.nameCell(rowOf("bug"));
        assertEquals("bug", bug.getText(), "the cell still names the tag");
        assertEquals(new Color(0xC0392B), chip(bug).color(), "the chip burns the tag's colour");

        final JLabel docs = (JLabel) panel.nameCell(rowOf("docs"));
        assertEquals("docs", docs.getText());
        assertNotNull(docs.getIcon(), "a colourless tag still carries a chip");
        assertEquals(new Color(0x98A2B3), chip(docs).color(), "the colourless chip stands neutral");
        assertTrue(host.failures.isEmpty(), host.failures.toString());
    }

    /** The row of a tag by name — the table's order is the storage's, not the test's guess. */
    private int rowOf(final String name) {
        final List<Tag> rows = panel.rows();
        for (int i = 0; i < rows.size(); i++) {
            if (name.equals(rows.get(i).getName())) {
                return i;
            }
        }
        throw new AssertionError("no tag named " + name + " among " + rows);
    }

    private static TagsPanel.ColorChipIcon chip(final JLabel cell) {
        final Icon icon = cell.getIcon();
        assertTrue(icon instanceof TagsPanel.ColorChipIcon, "the chip is a colour chip: " + icon);
        return (TagsPanel.ColorChipIcon) icon;
    }
}