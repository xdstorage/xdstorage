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
import taskboard.core.BoardLine;
import taskboard.model.Task;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Where the parts of the board stand: the lines one under another, the cards on each line from
 * the left, wrapped to a next row when the width is used up. Pure geometry — nothing is drawn
 * here — so it can be asked what lies under a point, and tested without a display.
 */
final class BoardLayout {

    /** The band on the left that names a line. */
    static final int GUTTER = 136;
    static final int CARD_WIDTH = 240;
    static final int CARD_HEIGHT = 88;
    /** The room between two cards of one row — where a short link is seen whole. */
    static final int CARD_GAP_X = 30;
    static final int CARD_GAP_Y = 26;
    static final int LINE_PAD_TOP = 16;
    static final int LINE_PAD_BOTTOM = 26;
    static final int MARGIN = 14;

    /**
     * One line of the board as it is drawn.
     *
     * @param line   the line
     * @param index  its place from the top
     * @param top    where the line's band starts
     * @param height how tall the band is — one row of cards at least, so an empty line still shows
     * @param rows   how many rows of cards the line holds
     */
    record Line(BoardLine line, int index, int top, int height, int rows) {
        int bottom() {
            return top + height;
        }
    }

    /** One card as it is drawn. */
    record Card(Task task, int lineIndex, int row, int column, int x, int y) {
        Long id() {
            return task.getId();
        }

        Rectangle bounds() {
            return new Rectangle(x, y, CARD_WIDTH, CARD_HEIGHT);
        }

        int centerX() {
            return x + CARD_WIDTH / 2;
        }

        int centerY() {
            return y + CARD_HEIGHT / 2;
        }
    }

    private final Board board;
    private final int width;
    private final int height;
    private final int perRow;
    private final List<Line> lines = new ArrayList<>();
    private final List<Card> cards = new ArrayList<>();
    private final Map<Long, Card> byId = new LinkedHashMap<>();

    /**
     * Lays the board out for a width.
     *
     * @param board the board
     * @param width how wide the board is — a narrower one still holds one card per row
     */
    BoardLayout(final Board board, final int width) {
        this.board = board;
        this.perRow = Math.max(1, (width - GUTTER - MARGIN) / (CARD_WIDTH + CARD_GAP_X));
        this.width = Math.max(width, GUTTER + perRow * (CARD_WIDTH + CARD_GAP_X) - CARD_GAP_X + MARGIN);
        int top = MARGIN;
        for (final BoardLine line : board.lines()) {
            final int rows = Math.max(1, (line.tasks().size() + perRow - 1) / perRow);
            final int height = LINE_PAD_TOP + rows * CARD_HEIGHT + (rows - 1) * CARD_GAP_Y + LINE_PAD_BOTTOM;
            final int index = lines.size();
            lines.add(new Line(line, index, top, height, rows));
            for (int place = 0; place < line.tasks().size(); place++) {
                final int row = place / perRow;
                final int column = place % perRow;
                final Card card = new Card(line.tasks().get(place), index, row, column,
                        GUTTER + column * (CARD_WIDTH + CARD_GAP_X),
                        top + LINE_PAD_TOP + row * (CARD_HEIGHT + CARD_GAP_Y));
                cards.add(card);
                byId.put(card.id(), card);
            }
            top += height;
        }
        this.height = top + MARGIN;
    }

    Board board() {
        return board;
    }

    int width() {
        return width;
    }

    int height() {
        return height;
    }

    List<Line> lines() {
        return List.copyOf(lines);
    }

    List<Card> cards() {
        return List.copyOf(cards);
    }

    /** How many cards stand in one row. */
    int perRow() {
        return perRow;
    }

    /** The card of a task, or {@code null} when the task is not on the board. */
    Card card(final Long taskId) {
        return taskId == null ? null : byId.get(taskId);
    }

    /** The card that lies under a point, or {@code null}. */
    Card cardAt(final int x, final int y) {
        for (final Card card : cards) {
            if (card.bounds().contains(x, y)) {
                return card;
            }
        }
        return null;
    }

    /** The line whose band lies under a point, or {@code null} above and below the board. */
    Line lineAt(final int y) {
        for (final Line line : lines) {
            if (y >= line.top() && y < line.bottom()) {
                return line;
            }
        }
        return null;
    }

    /** The height of the line's rail — the middle of the cards of one of its rows. */
    static int railY(final Line line, final int row) {
        return line.top() + LINE_PAD_TOP + row * (CARD_HEIGHT + CARD_GAP_Y) + CARD_HEIGHT / 2;
    }

    /**
     * Where a link leaves a card towards another: the middle of the edge that faces the other
     * card — its right or left edge when the other card stands beside it, its bottom or top edge
     * when the other card stands above or below it.
     *
     * @param card  the card the link starts from or arrives at
     * @param other the card at the link's other end
     * @return the point on the card's edge
     */
    static Point anchor(final Card card, final Card other) {
        if (other.x() >= card.x() + CARD_WIDTH) {
            return new Point(card.x() + CARD_WIDTH, card.centerY());
        }
        if (other.x() + CARD_WIDTH <= card.x()) {
            return new Point(card.x(), card.centerY());
        }
        return other.y() >= card.y()
                ? new Point(card.centerX(), card.y() + CARD_HEIGHT)
                : new Point(card.centerX(), card.y());
    }
}
