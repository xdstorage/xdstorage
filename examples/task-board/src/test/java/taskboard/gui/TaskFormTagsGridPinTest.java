package taskboard.gui;

import org.junit.jupiter.api.Test;
import taskboard.model.Tag;

import javax.swing.JPanel;
import java.awt.GridLayout;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tags on the task form sit 10 per row — the grid, never one endless line. */
class TaskFormTagsGridPinTest {

    @Test
    void tagsWrapTenPerRow() {
        final List<Tag> tags = new java.util.ArrayList<>();
        for (int i = 1; i <= 25; i++) {
            tags.add(new Tag("tag-" + i));
        }
        final TaskForm form = new TaskForm(List.of(), tags);

        final JPanel tagChecks = form.tagsPanelForPin();
        final GridLayout layout = (GridLayout) tagChecks.getLayout();
        assertEquals(10, layout.getColumns(), "exactly 10 checkboxes per row (rows = 0 = computed at layout)");
        assertEquals(25, tagChecks.getComponentCount(), "every tag has its checkbox");
        assertTrue(tagChecks.getComponentCount() > layout.getColumns(),
                "more tags than columns — the grid wraps, the flow would not");
    }
}
