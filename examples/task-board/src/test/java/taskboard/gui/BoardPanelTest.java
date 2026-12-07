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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import taskboard.core.Board;
import taskboard.core.BoardGrouping;
import taskboard.core.BoardLine;
import taskboard.core.TaskFilter;
import taskboard.core.TaskInput;
import taskboard.core.TaskManager;
import taskboard.model.Task;
import taskboard.model.TaskLinkKind;

import java.awt.Color;
import java.awt.Dimension;
import java.awt.Rectangle;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The board screen over a real storage, built and painted without a display: where the cards
 * stand, what is drawn, what a click and a drag do. The dialogs are scripted through
 * {@link RecordingHost}.
 */
class BoardPanelTest {

    @TempDir
    Path temp;

    private TaskManager manager;
    private RecordingHost host;
    private BoardPanel panel;

    @BeforeEach
    void open() {
        manager = TaskManager.open(temp.resolve("data"));
        host = new RecordingHost();
        panel = new BoardPanel(manager, host);
    }

    @AfterEach
    void close() {
        manager.close();
    }

    private long task(final String title, final int priority) {
        return manager.createTask(new TaskInput().setTitle(title).setPriority(priority)).getId();
    }

    private static List<String> titles(final BoardLine line) {
        return line.tasks().stream().map(Task::getTitle).toList();
    }

    private static int rgb(final Color color) {
        return color.getRGB() & 0xFFFFFF;
    }

    private static void mouse(final BoardCanvas canvas, final int what, final int x, final int y) {
        final int button = what == MouseEvent.MOUSE_DRAGGED ? 0 : InputEvent.BUTTON1_MASK;
        canvas.dispatchEvent(new MouseEvent(canvas, what, System.currentTimeMillis(), button, x, y,
                what == MouseEvent.MOUSE_PRESSED || what == MouseEvent.MOUSE_RELEASED ? 1 : 0, false));
    }

    @Test
    @DisplayName("layout: the cards stand on their lines from the left and wrap when the width is used up")
    void theLayoutPutsTheCardsOnTheirLines() {
        final List<Long> ids = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            ids.add(task("task " + i, 1));
        }
        final long below = task("below", 3);
        final Board board = manager.board(TaskFilter.ALL, null);

        final BoardLayout layout = new BoardLayout(board, 1500);
        assertEquals(5, layout.perRow());
        assertEquals(2, layout.lines().get(0).rows(), "seven cards: five, then two");
        assertEquals(1, layout.lines().get(2).rows(), "an empty line keeps one row of room");
        final BoardLayout.Card first = layout.card(ids.get(0));
        final BoardLayout.Card sixth = layout.card(ids.get(5));
        assertEquals(BoardLayout.GUTTER, first.x());
        assertEquals(0, first.row());
        assertEquals(1, sixth.row(), "the sixth card is the first of the second row");
        assertEquals(BoardLayout.GUTTER, sixth.x());
        assertTrue(sixth.y() > first.y() + BoardLayout.CARD_HEIGHT);
        assertTrue(layout.lines().get(2).top() >= layout.lines().get(0).bottom());
        assertTrue(layout.lines().get(0).height() > layout.lines().get(1).height(), "two rows are taller than one");

        assertEquals(below, layout.cardAt(layout.card(below).centerX(), layout.card(below).centerY()).id());
        assertNull(layout.cardAt(0, 0), "the margin holds no card");
        assertEquals(0, layout.lineAt(first.centerY()).index());
        assertEquals(2, layout.lineAt(belowCenter(layout)).index());
        assertNull(layout.lineAt(layout.height() - 1));

        assertEquals(1, new BoardLayout(board, 400).perRow(), "a narrow board holds one card per row");
    }

    private static int belowCenter(final BoardLayout layout) {
        return layout.lines().get(2).top() + BoardLayout.LINE_PAD_TOP + BoardLayout.CARD_HEIGHT / 2;
    }

    @Test
    @DisplayName("anchors: a link leaves a card by the edge that faces the other card")
    void anchors() {
        final long a = task("A", 3);
        final long b = task("B", 3);
        final long up = task("up", 1);
        final BoardLayout layout = new BoardLayout(manager.board(TaskFilter.ALL, null), 1500);
        final BoardLayout.Card left = layout.card(a);
        final BoardLayout.Card right = layout.card(b);
        final BoardLayout.Card above = layout.card(up);

        assertEquals(new java.awt.Point(left.x() + BoardLayout.CARD_WIDTH, left.centerY()),
                BoardLayout.anchor(left, right), "towards a card on the right: the right edge");
        assertEquals(new java.awt.Point(right.x(), right.centerY()),
                BoardLayout.anchor(right, left), "towards a card on the left: the left edge");
        assertEquals(new java.awt.Point(left.centerX(), left.y()), BoardLayout.anchor(left, above),
                "towards a card above: the top edge");
        assertEquals(new java.awt.Point(above.centerX(), above.y() + BoardLayout.CARD_HEIGHT),
                BoardLayout.anchor(above, left), "towards a card below: the bottom edge");
    }

    @Test
    @DisplayName("painting: the page, white cards on their lines, a red link between two linked neighbours")
    void painting() {
        final long a = task("A", 3);
        final long b = task("B", 3);
        manager.linkTasks(a, b, TaskLinkKind.BLOCKS);
        panel.refresh();
        assertTrue(host.failures.isEmpty(), host.failures.toString());

        final BoardCanvas canvas = panel.canvas();
        canvas.setSize(1500, 700);
        final BufferedImage image = new BufferedImage(1500, 700, BufferedImage.TYPE_INT_RGB);
        canvas.paint(image.getGraphics());

        final BoardLayout layout = canvas.geometry();
        final BoardLayout.Card left = layout.card(a);
        final BoardLayout.Card right = layout.card(b);
        assertEquals(rgb(BoardPainter.PAGE), image.getRGB(4, 4) & 0xFFFFFF, "the margin is the page, not a card");
        assertEquals(0xFFFFFF, image.getRGB(left.x() + BoardLayout.CARD_WIDTH - 20, left.y() + 6) & 0xFFFFFF,
                "a card is white inside");
        assertEquals(0xFFFFFF, image.getRGB(right.x() + BoardLayout.CARD_WIDTH - 20, right.y() + 6) & 0xFFFFFF);

        final Color between = new Color(image.getRGB(
                (left.x() + BoardLayout.CARD_WIDTH + right.x()) / 2, left.centerY()));
        assertNotEquals(rgb(BoardPainter.PAGE), between.getRGB(), "a link is drawn between the cards");
        assertTrue(between.getRed() > between.getGreen() + 40, "a blocking link is red: " + between);
        assertTrue(between.getBlue() < 200, between.toString());
    }

    @Test
    @DisplayName("names: a link's name stands where it covers no card, and is left out where there is no such place")
    void aNameCoversNoCard() {
        final long left = task("left", 3);
        final long right = task("right", 3);
        final long top = task("top", 1);
        final long through = task("through", 2);
        final BoardLayout layout = new BoardLayout(manager.board(TaskFilter.ALL, null), 1500);
        final BoardLayout.Card leftCard = layout.card(left);
        final BoardLayout.Card rightCard = layout.card(right);
        final BoardLayout.Card topCard = layout.card(top);
        final BoardLayout.Card throughCard = layout.card(through);
        final Dimension label = new Dimension(48, 18);
        final Rectangle leftBox = box(leftCard);
        final Rectangle topBox = box(topCard);
        final Rectangle throughBox = box(throughCard);

        assertNull(BoardPainter.nameSpot(layout, label, leftCard, rightCard, List.of()),
                "the gap between two neighbours is too narrow for a name");

        // a link from the first card of P3 up to the first card of P1 passes behind the first card of P2
        final Rectangle below = BoardPainter.nameSpot(layout, label, leftCard, topCard, List.of());
        assertNotNull(below, "the gaps around the card in between have room");
        assertFalse(below.intersects(throughBox), "not over the card in between: " + below);
        assertFalse(below.intersects(leftBox) || below.intersects(topBox), "not over the linked cards: " + below);
        assertTrue(below.y >= topBox.y + topBox.height && below.y + below.height <= leftBox.y,
                "between the two cards: " + below);

        final Rectangle above = BoardPainter.nameSpot(layout, label, leftCard, topCard, List.of(below));
        assertNotNull(above, "the other gap has room too");
        assertFalse(above.intersects(below), "a name does not cover a name placed before it: " + above);
        assertFalse(above.intersects(throughBox), "not over the card in between: " + above);
    }

    private static Rectangle box(final BoardLayout.Card card) {
        return new Rectangle(card.x(), card.y(), BoardLayout.CARD_WIDTH, BoardLayout.CARD_HEIGHT);
    }

    @Test
    @DisplayName("the selected task's links: solid where no card is, and a light band over a card they pass behind")
    void aSelectedLinksCrossesACardAsALightBand() {
        final long top = task("top", 1);
        final long through = task("through", 2);
        final long bottom = task("bottom", 3);
        manager.linkTasks(bottom, top, TaskLinkKind.BLOCKS);
        panel.refresh();
        assertTrue(host.failures.isEmpty(), host.failures.toString());

        final BoardCanvas canvas = panel.canvas();
        canvas.setSize(1500, 700);
        canvas.select(bottom);
        final BufferedImage image = new BufferedImage(1500, 700, BufferedImage.TYPE_INT_RGB);
        canvas.paint(image.getGraphics());

        final BoardLayout layout = canvas.geometry();
        final BoardLayout.Card behind = layout.card(through);
        final int x = behind.centerX();
        final Color inside = new Color(image.getRGB(x, behind.y() + 31));
        assertTrue(inside.getRed() >= 215, "over the card the link is a light band — the card stays readable: "
                + inside);
        final int between = (behind.y() + BoardLayout.CARD_HEIGHT + layout.card(bottom).y()) / 2;
        final Color outside = new Color(image.getRGB(x, between));
        assertTrue(outside.getRed() < 215 && outside.getRed() > outside.getGreen() + 40,
                "between the cards the link is solid: " + outside);
    }

    @Test
    @DisplayName("selection: a click selects a task and tells the panel; an unknown id selects none")
    void selection() {
        final long a = task("A", 3);
        final long b = task("B", 3);
        panel.refresh();
        final BoardCanvas canvas = panel.canvas();
        final List<Object> selections = new ArrayList<>();
        canvas.onSelect(selections::add);

        canvas.select(a);
        assertEquals(a, canvas.selected());
        canvas.select(b);
        assertEquals(b, canvas.selected());
        canvas.select(null);
        assertNull(canvas.selected());
        canvas.select(999L);
        assertNull(canvas.selected(), "a task that is not on the board cannot be selected");
        assertEquals(java.util.Arrays.asList(a, b, null), selections);

        // the mouse: a press on a card selects it, a press on the empty page clears the selection
        final BoardLayout.Card card = canvas.geometry().card(a);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, card.centerX(), card.centerY());
        assertEquals(a, canvas.selected());
        mouse(canvas, MouseEvent.MOUSE_RELEASED, card.centerX(), card.centerY());
        mouse(canvas, MouseEvent.MOUSE_PRESSED, 4, 4);
        assertNull(canvas.selected());
        assertEquals(0, host.changes, "a click changes nothing in the storage");
    }

    @Test
    @DisplayName("drag: a card let go over another line moves its task to that priority — only there and then")
    void dragOntoAnotherLine() {
        final long a = task("A", 3);
        final long b = task("B", 3);
        panel.refresh();
        final BoardCanvas canvas = panel.canvas();
        canvas.setSize(1500, 900);

        move(canvas, a, 0);
        assertEquals(1, manager.task(a).getPriority(), "dropped on P1: the task is P1 now");
        assertEquals(3, manager.task(b).getPriority(), "the other task stays");
        assertEquals(1, host.changes);
        assertTrue(host.failures.isEmpty(), host.failures.toString());

        // let go over the line the card stands on: no move
        panel.refresh();
        move(canvas, a, 0);
        assertEquals(1, manager.task(a).getPriority());
        assertEquals(1, host.changes, "nothing changed, nothing is announced");

        // let go above the lines: nothing
        panel.refresh();
        final BoardLayout.Card card = canvas.geometry().card(a);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, card.centerX(), card.centerY());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, card.centerX(), 2);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, card.centerX(), 2);
        assertEquals(1, manager.task(a).getPriority());
        assertEquals(1, host.changes);

        // a click without a move: no move either
        mouse(canvas, MouseEvent.MOUSE_PRESSED, card.centerX(), card.centerY());
        mouse(canvas, MouseEvent.MOUSE_RELEASED, card.centerX(), card.centerY());
        assertEquals(1, host.changes);

        // lines by project: a card dropped on another line is no move
        panel.group(BoardGrouping.PROJECT);
        assertEquals(BoardGrouping.PROJECT, panel.board().by());
        manager.createProject("Engine", null);
        manager.updateTask(b, new TaskInput().setProject("Engine"));
        panel.refresh();
        assertEquals(List.of("Engine", "No project"), linesWithTasks(panel.board()));
        move(canvas, b, 1);
        assertEquals(3, manager.task(b).getPriority(), "by project, a drop changes no priority");
        assertEquals(1, host.changes);
    }

    /** Lines with tasks, by title. */
    private static List<String> linesWithTasks(final Board board) {
        final List<String> titles = new ArrayList<>();
        for (final BoardLine line : board.lines()) {
            if (!line.isEmpty()) {
                titles.add(line.title());
            }
        }
        return titles;
    }

    /** Drags the card of a task onto another line and lets it go there. */
    private void move(final BoardCanvas canvas, final long id, final int lineIndex) {
        final BoardLayout geometry = canvas.geometry();
        final BoardLayout.Card card = geometry.card(id);
        final int y = BoardLayout.railY(geometry.lines().get(lineIndex), 0);
        mouse(canvas, MouseEvent.MOUSE_PRESSED, card.centerX(), card.centerY());
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, card.centerX(), card.centerY() - 8);
        mouse(canvas, MouseEvent.MOUSE_DRAGGED, card.centerX(), y);
        mouse(canvas, MouseEvent.MOUSE_RELEASED, card.centerX(), y);
    }

    @Test
    @DisplayName("the panel: reads the board with the filters, follows the search and the grouping")
    void thePanelReadsTheBoard() {
        manager.createProject("Engine", null);
        manager.createTask(new TaskInput().setTitle("Late").setProject("Engine").setPriority(1));
        manager.createTask(new TaskInput().setTitle("Today").setDueDate(LocalDate.now()));
        panel.refresh();

        assertEquals(2, panel.board().shown().size());
        assertEquals(BoardGrouping.PRIORITY, panel.grouping());

        panel.search("late");
        assertEquals(1, panel.board().shown().size(), "the search narrows the board");
        panel.search("");
        panel.group(BoardGrouping.STATUS);
        assertEquals(BoardGrouping.STATUS, panel.grouping());
        assertEquals(BoardGrouping.STATUS, panel.board().by());
        assertEquals(List.of("Open"), linesWithTasks(panel.board()));
        panel.clearFilters();
        panel.group(BoardGrouping.PROJECT);
        assertEquals(List.of("Engine", "No project"), linesWithTasks(panel.board()));
        assertTrue(host.failures.isEmpty(), host.failures.toString());
    }

    @Test
    @DisplayName("the board is the screen the window opens on")
    void theBoardIsTheFirstScreen() {
        assertEquals(Screens.Screen.BOARD, Screens.Screen.values()[0]);
        final Screens screens = new Screens(manager, host);
        assertNotNull(screens.board());
        screens.changed();
        assertTrue(host.failures.isEmpty(), host.failures.toString());
    }
}
