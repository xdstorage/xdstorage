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
import taskboard.model.Task;
import taskboard.model.TaskStatus;

import java.awt.Dimension;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.util.function.BiConsumer;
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
 * moves the task to that priority; while it lines them up by status (the kanban), that moves the
 * task to that status; the service is asked only when the card is let go.
 */
final class BoardCanvas extends JComponent {

    private static final long serialVersionUID = 1L;

    /**
     * A card let go over another line: which task moves, and to what — a priority or a status.
     * Which one it is follows from what the board's lines are made of.
     */
    sealed interface Drop {

        /** The task whose card was let go. */
        Long taskId();

        /** A move to another priority line (the board's lines are made of priorities). */
        record ToPriority(Long taskId, int priority) implements Drop {
        }

        /** A move to another status line — the kanban move (the board's lines are made of statuses). */
        record ToStatus(Long taskId, TaskStatus status) implements Drop {
        }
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
    private BiConsumer<Task, Point> onPopup = (task, point) -> {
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
                popup(event);
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                if (popup(event)) {
                    return;
                }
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

            @Override
            public void mouseExited(final MouseEvent event) {
                setToolTipText(null);
            }
        });
        addMouseMotionListener(new MouseMotionAdapter() {
            @Override
            public void mouseMoved(final MouseEvent event) {
                setToolTipText(tooltipAt(event.getX(), event.getY()));
            }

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

    /** What happens when a card is popup-triggered: the task under the cursor, and the point. */
    void onPopup(final BiConsumer<Task, Point> action) {
        onPopup = action;
    }

    /**
     * The tooltip a card at the point carries — its id, title, status, priority, due and project;
     * {@code null} on the empty page.
     */
    String tooltipAt(final int x, final int y) {
        final BoardLayout.Card card = layout.cardAt(x, y);
        if (card == null) {
            return null;
        }
        final Task task = card.task();
        final StringBuilder tip = new StringBuilder("#").append(task.getId()).append(' ')
                .append(task.getTitle());
        if (task.getStatus() != null) {
            tip.append(" — ").append(task.getStatus().name());
        }
        tip.append(", P").append(task.getPriority());
        if (task.getDueDate() != null) {
            tip.append(", ").append(BoardPainter.dueText(task.getDueDate(), layout.board().today()));
        }
        if (task.getParent() != null) {
            tip.append(", project ").append(task.getParent().getName());
        }
        return tip.toString();
    }

    /**
     * The platform's popup trigger — on which button press or release differs by platform. A
     * trigger over a card selects it and hands the task and the point to {@link #onPopup};
     * whether it was one is answered, so the release knows whether a drop follows.
     */
    private boolean popup(final MouseEvent event) {
        if (!event.isPopupTrigger()) {
            return false;
        }
        final BoardLayout.Card card = layout.cardAt(event.getX(), event.getY());
        if (card != null) {
            select(card.id());
            onPopup.accept(card.task(), event.getPoint());
        }
        return true;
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

    /**
     * The move a card's release asks for: onto another line, and only where a line is a priority
     * (the move is to that priority) or a status (the kanban move is to that status). Where a
     * line is neither — projects — a drop is no move.
     */
    private Drop drop(final BoardLayout.Line over) {
        if (over == null || over.index() == layout.card(pressed.id()).lineIndex()) {
            return null;
        }
        switch (layout.board().by()) {
            case PRIORITY -> {
                final int priority = over.index() + 1;
                if (priority < Task.MIN_PRIORITY || priority > Task.MAX_PRIORITY) {
                    return null;
                }
                return new Drop.ToPriority(pressed.id(), priority);
            }
            case STATUS -> {
                final TaskStatus[] statuses = TaskStatus.values();
                return over.index() < statuses.length
                        ? new Drop.ToStatus(pressed.id(), statuses[over.index()])
                        : null;
            }
            default -> {
                return null;
            }
        }
    }
}
