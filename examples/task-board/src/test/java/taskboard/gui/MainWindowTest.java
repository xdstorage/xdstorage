/*
 * Copyright 2026 Evgeny Korolev
 *
 * Licensed under the Apache License, Version 2.0 (the "License"); you may not use
 * this file except in compliance with the License. You may obtain a copy of the
 * License at http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software distributed
 * under the License is distributed on an "AS IS" BASIS, WITHOUT WARRANTIES OR
 * CONDITIONS OF ANY KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations under the License.
 */

package taskboard.gui;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.TaskInput;
import taskboard.core.TaskManager;
import taskboard.model.Task;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The window without a display: the rule that sizes it, and what it gives the board. The content
 * of the window — {@link MainWindow#body} — is laid out by hand, the parents first, the way a
 * window lays it out when it is validated; nothing here is shown.
 */
class MainWindowTest {

    @TempDir
    Path temp;

    @Test
    @DisplayName("size: half of the screen's width — from four to six cards in a row — and as high as"
            + " the five lines need, or as high as the screen is")
    void theSizeFollowsTheScreen() {
        assertEquals(new Dimension(1280, 860), MainWindow.contentSize(1920, 1040),
                "a full HD screen: four cards in a row");
        assertEquals(new Dimension(1280, 860), MainWindow.contentSize(2560, 1400),
                "half of it is still the least");
        assertEquals(new Dimension(1720, 860), MainWindow.contentSize(3440, 1400),
                "an ultrawide screen: five cards in a row");
        assertEquals(new Dimension(1920, 860), MainWindow.contentSize(3840, 2100),
                "the most: six cards in a row");
        assertEquals(new Dimension(1280, 725), MainWindow.contentSize(1366, 725),
                "a small screen: as high as it has");
        assertEquals(new Dimension(1024, 600), MainWindow.contentSize(1024, 600), "a tiny one: all of it");
    }

    @Test
    @DisplayName("the board: the five lines of one row of cards each fit the content of the window;"
            + " a second row on a line scrolls")
    void theFiveLinesOfOneRowFitTheWindow() {
        try (TaskManager manager = TaskManager.open(temp.resolve("data"))) {
            for (int priority = Task.MIN_PRIORITY; priority <= Task.MAX_PRIORITY; priority++) {
                manager.createTask(new TaskInput().setTitle("a task of P" + priority).setPriority(priority));
            }
            final Screens screens = new Screens(manager, new RecordingHost());
            final JPanel body = MainWindow.body(screens, new JLabel());
            final Dimension content = MainWindow.contentSize(1280, 1400);
            body.setPreferredSize(content);
            body.setSize(content);
            screens.changed();
            layOut(body);

            final BoardCanvas canvas = screens.board().canvas();
            final JScrollPane scroll = scrollPaneOf(canvas);
            assertEquals(4, canvas.geometry().perRow(), "four cards in a row at 1280");
            assertFalse(scroll.getVerticalScrollBar().isVisible(), "the five lines fit: the board is "
                    + canvas.getHeight() + " high in a viewport " + scroll.getViewport().getHeight() + " high");
            assertFalse(scroll.getHorizontalScrollBar().isVisible(), "the board is as wide as its viewport");
            assertEquals(scroll.getViewport().getWidth(), canvas.getWidth());

            for (int i = 1; i <= 4; i++) {
                manager.createTask(new TaskInput().setTitle("one more of P1, " + i).setPriority(1));
            }
            screens.changed();
            layOut(body);
            assertEquals(2, canvas.geometry().lines().get(0).rows(), "five cards on the first line: four, then one");
            assertTrue(scroll.getVerticalScrollBar().isVisible(), "a second row on a line does not fit: the board scrolls");
        }
    }

    /** Lays every container of the hierarchy out, the parents first. */
    private static void layOut(final Container container) {
        if (container.getLayout() != null) {
            container.doLayout();
        }
        for (final Component component : container.getComponents()) {
            if (component instanceof Container) {
                layOut((Container) component);
            }
        }
    }

    private static JScrollPane scrollPaneOf(final Component component) {
        for (Component at = component; at != null; at = at.getParent()) {
            if (at instanceof JScrollPane) {
                return (JScrollPane) at;
            }
        }
        throw new IllegalStateException("the canvas is in no scroll pane");
    }
}
