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

import taskboard.core.Board;
import taskboard.core.BoardGrouping;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionAdapter;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import javax.swing.JComponent;

/**
 * The board itself, in the window: painted by {@link BoardPainter} over the geometry of
 * {@link BoardLayout}, as wide as the window and as tall as the lines need.
 * <p>
 * A click selects a task — its links are drawn over the cards. A double-click opens the editor.
 * A card can be dragged onto another line: while the board lines the tasks up by priority, that
 * moves the task to that priority; the service is asked only when the card is let go.
 */
final class BoardCanvas extends JComponent {

    private static final long serialVersionUID = 1L;

    /** A card let go over another line: the task, and the priority of that line. */
    record Drop(Long taskId, int priority) {
    }

    /** How far a pressed card must travel before it counts as dragged. */
    private static final int DRAG_SLOP_SQUARED = 36;
    private static final int DEFAULT_WIDTH = 1200;

    private final BoardPainter painter = new BoardPainter();
    private BoardLayout layout = new BoardLayout(
            new Board(BoardGrouping.PRIORITY, List.of(), List.of(), Set.of(), LocalDate.now()), DEFAULT_WIDTH);
    /** The width the layout was made for. */
    private int laidOutFor = DEFAULT_WIDTH;
    private Long selected;
    private BoardPainter.Drag drag;
    private Point press;
    private BoardLayout.Card pressed;
    private Consumer<Long> onSelect = id -> {
    };
    private Runnable onEdit = () -> {
    };
    private Consumer<Drop> onDrop = drop -> {
    };

    BoardCanvas() {
        setOpaque(true);
        setBackground(BoardPainter.PAGE);
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(final MouseEvent event) {
                pressed = layout.cardAt(event.getX(), event.getY());
                press = event.getPoint();
                drag = null;
                select(pressed == null ? null : pressed.id());
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                final Drop drop = drag == null || pressed == null ? null : drop(layout.lineAt(event.getY()));
                drag = null;
                pressed = null;
                repaint();
                if (drop != null) {
                    onDrop.accept(drop);
                }
            }

            @Override
            public void mouseClicked(final MouseEvent event) {
                if (event.getClickCount() == 2 && layout.cardAt(event.getX(), event.getY()) != null) {
                    onEdit.run();
                }
            }
        });
        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseDragged(final MouseEvent event) {
                if (pressed == null) {
                    return;
                }
                final int dx = event.getX() - press.x;
                final int dy = event.getY() - press.y;
                if (drag == null && dx * dx + dy * dy < DRAG_SLOP_SQUARED) {
                    return;
                }
                final BoardLayout.Line over = layout.lineAt(event.getY());
                drag = new BoardPainter.Drag(pressed.id(), pressed.x() + dx, pressed.y() + dy,
                        over == null ? null : over.index());
                repaint();
            }
        });
    }

    /** What happens when a task is selected — {@code null} when the selection is cleared. */
    void onSelect(final Consumer<Long> action) {
        onSelect = action;
    }

    /** What happens when a card is double-clicked. */
    void onEdit(final Runnable action) {
        onEdit = action;
    }

    /** What happens when a card is let go over another line. */
    void onDrop(final Consumer<Drop> action) {
        onDrop = action;
    }

    /** Shows a board: laid out afresh; a selected task that left the board is no longer selected. */
    void show(final Board board) {
        laidOutFor = layoutWidth();
        layout = new BoardLayout(board, laidOutFor);
        drag = null;
        pressed = null;
        if (selected != null && layout.card(selected) == null) {
            selected = null;
        }
        revalidate();
        repaint();
    }

    /** Selects a task on the board — {@code null} selects none. */
    void select(final Long taskId) {
        final Long chosen = taskId != null && layout.card(taskId) != null ? taskId : null;
        if (!Objects.equals(chosen, selected)) {
            selected = chosen;
            onSelect.accept(selected);
            repaint();
        }
    }

    /** The selected task, or {@code null}. */
    Long selected() {
        return selected;
    }

    /** The layout the board is drawn by — what the tests ask what lies where. */
    BoardLayout geometry() {
        return layout;
    }

    @Override
    public Dimension getPreferredSize() {
        // the board follows the width of the window it is shown in
        final int width = layoutWidth();
        if (width != laidOutFor) {
            laidOutFor = width;
            layout = new BoardLayout(layout.board(), width);
        }
        return new Dimension(layout.width(), layout.height());
    }

    @Override
    protected void paintComponent(final Graphics graphics) {
        super.paintComponent(graphics);
        painter.paint((Graphics2D) graphics, layout, selected, drag);
    }

    private int layoutWidth() {
        return getParent() != null && getParent().getWidth() > 0 ? getParent().getWidth() : DEFAULT_WIDTH;
    }

    /** The move a card's release asks for: onto another line, and only where a line is a priority. */
    private Drop drop(final BoardLayout.Line over) {
        final boolean priorities = layout.board().by() == BoardGrouping.PRIORITY;
        if (over == null || !priorities || over.index() == layout.card(pressed.id()).lineIndex()) {
            return null;
        }
        final int priority = over.index() + 1;
        if (priority < taskboard.model.Task.MIN_PRIORITY || priority > taskboard.model.Task.MAX_PRIORITY) {
            return null;
        }
        return new Drop(pressed.id(), priority);
    }
}
