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
import taskboard.core.BoardLine;
import taskboard.core.TaskLinkView;
import taskboard.model.Tag;
import taskboard.model.Task;
import taskboard.model.TaskLinkKind;
import taskboard.model.TaskStatus;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.RoundRectangle2D;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Draws a board: every line as a rail the tasks stand on, the tasks as cards, every link as an
 * arrow from the task that holds it to the task it points at. The same code paints the window
 * and the image file, so what {@code board --image} writes is what the window shows.
 * <p>
 * The links are drawn under the cards — an arrow passes behind the tasks it does not concern.
 * The links of the selected task are thick, and they cross a card they pass behind as a light
 * band that keeps the card readable. They are named too — the name stands where it covers no
 * card, and is left out where there is no such place.
 */
final class BoardPainter {

    /**
     * A card being dragged: which one, where its corner stands now, and the line under the cursor
     * ({@code null} when the cursor is off the lines).
     */
    record Drag(Long taskId, int x, int y, Integer overLine) {
    }

    static final Color PAGE = new Color(0xF5F6F8);
    static final Color RAIL = new Color(0xC3C9D2);
    static final Color INK = new Color(0x1F2430);
    static final Color MUTED = new Color(0x667085);
    static final Color ACCENT = new Color(0x1F6FEB);
    static final Color BLOCKS = new Color(0xC0392B);
    static final Color RELATES = new Color(0x4F7A9E);
    static final Color OVERDUE = new Color(0xB42318);

    private static final Color DONE = new Color(0x2F855A);
    private static final Color FAINT = new Color(0x98A2B3);
    private static final Color NAME = new Color(0x334155);

    private static final int PAD = 12;
    private static final int PILL_WIDTH = 58;
    private static final int PILL_HEIGHT = 17;
    private static final int ARROW = 10;
    /** The height of the label that names a link. */
    private static final int NAME_HEIGHT = 18;
    /** Where on a link's curve its name is tried, from the middle outwards. */
    private static final float[] NAME_SPOTS = {0.5f, 0.35f, 0.65f, 0.25f, 0.75f, 0.15f, 0.85f};

    private final Font plain = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
    private final Font bold = plain.deriveFont(Font.BOLD);
    private final Font small = plain.deriveFont(11f);
    private final Font pillFont = plain.deriveFont(Font.BOLD, 10.5f);
    private final Font keyFont = plain.deriveFont(Font.BOLD, 18f);
    private final Font nameFont = plain.deriveFont(Font.BOLD, 14f);

    /**
     * Paints the board.
     *
     * @param g        where to paint — the origin is the board's top-left corner
     * @param layout   where the board's parts stand
     * @param selected the task whose links are drawn over the cards; {@code null} for none
     * @param drag     the card being dragged; {@code null} when none is
     */
    void paint(final Graphics2D g, final BoardLayout layout, final Long selected, final Drag drag) {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
        final Board board = layout.board();
        g.setColor(PAGE);
        g.fillRect(0, 0, layout.width(), layout.height());

        // the line a dragged card is over lights up — where the card would land
        if (drag != null && drag.overLine() != null) {
            final BoardLayout.Line over = layout.lines().get(drag.overLine());
            g.setColor(new Color(31, 111, 235, 30));
            g.fillRect(0, over.top(), layout.width(), over.height());
        }

        for (final BoardLayout.Line line : layout.lines()) {
            paintLine(g, layout, line);
        }
        paintLinks(g, layout, board.links(), Pass.UNDER);
        final List<TaskLinkView> mine = new ArrayList<>();
        if (selected != null) {
            mine.addAll(board.outgoing(selected));
            mine.addAll(board.incoming(selected));
            // the links of the selected task are thick already under the cards
            paintLinks(g, layout, mine, Pass.THICK);
        }
        for (final BoardLayout.Card card : layout.cards()) {
            if (drag != null && card.id().equals(drag.taskId())) {
                continue;
            }
            paintCard(g, board, card, card.x(), card.y(), card.id().equals(selected));
        }
        // once more, faintly, over the cards: an arrow that passes behind a card stays one arrow
        paintLinks(g, layout, board.links(), Pass.GHOST);
        if (selected != null) {
            paintLinks(g, layout, mine, Pass.NAMED);
        }
        if (drag != null) {
            final BoardLayout.Card card = layout.card(drag.taskId());
            if (card != null) {
                final Graphics2D over = (Graphics2D) g.create();
                over.setComposite(AlphaComposite.SrcOver.derive(0.86f));
                paintCard(over, board, card, drag.x(), drag.y(), true);
                over.dispose();
            }
        }
    }

    /** A line: its rail under every row of cards, and its name in the band on the left. */
    private void paintLine(final Graphics2D g, final BoardLayout layout, final BoardLayout.Line line) {
        final Board board = layout.board();
        final BoardLine model = line.line();
        final int rails = model.tasks().isEmpty() ? 1 : line.rows();
        g.setColor(RAIL);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int row = 0; row < rails; row++) {
            final int y = BoardLayout.railY(line, row);
            g.drawLine(BoardLayout.GUTTER - 20, y, layout.width() - BoardLayout.MARGIN, y);
            g.fillOval(BoardLayout.GUTTER - 27, y - 4, 8, 8);
        }

        final int first = BoardLayout.railY(line, 0);
        final boolean priorities = board.by() == BoardGrouping.PRIORITY;
        final String name = priorities ? model.key() : model.title();
        g.setFont(priorities ? keyFont : nameFont);
        g.setColor(priorities ? priorityColor(model.key()) : NAME);
        g.drawString(clip(name, g.getFontMetrics(), BoardLayout.GUTTER - 44), 16, first - 8);
        final int count = model.tasks().size();
        g.setFont(small);
        g.setColor(MUTED);
        g.drawString(count + (count == 1 ? " task" : " tasks"), 16, first + 11);

        final FontMetrics smallMetrics = g.getFontMetrics(small);
        if (count == 0) {
            g.setFont(plain);
            g.setColor(FAINT);
            g.drawString("(no tasks)", BoardLayout.GUTTER + 6, first + 5);
        }
        if (priorities) {
            // the key says P3; what that means stands at the far end of the rail
            g.setFont(small);
            g.setColor(FAINT);
            g.drawString(model.title(), layout.width() - BoardLayout.MARGIN
                    - smallMetrics.stringWidth(model.title()), first - 7);
        }
    }

    /** A card: its id and title, a status pill and the due date, the project and the tags. */
    private void paintCard(final Graphics2D g, final Board board, final BoardLayout.Card card, final int x,
                           final int y, final boolean selected) {
        final Task task = card.task();
        final TaskStatus status = task.getStatus();
        final boolean done = status != null && status.isFinished();
        final boolean blocked = board.isBlocked(task.getId());

        g.setColor(new Color(16, 24, 40, selected ? 46 : 20));
        g.fill(new RoundRectangle2D.Float(x + 1, y + 2, BoardLayout.CARD_WIDTH, BoardLayout.CARD_HEIGHT, 12, 12));
        g.setColor(Color.WHITE);
        g.fill(new RoundRectangle2D.Float(x, y, BoardLayout.CARD_WIDTH, BoardLayout.CARD_HEIGHT, 12, 12));
        if (blocked) {
            g.setColor(BLOCKS);
            g.fillRect(x + 1, y + 10, 4, BoardLayout.CARD_HEIGHT - 20);
        }
        final Color statusColor = statusColor(status);
        g.setColor(selected ? ACCENT : statusColor);
        g.setStroke(new BasicStroke(selected ? 2f : 1.2f));
        g.draw(new RoundRectangle2D.Float(x, y, BoardLayout.CARD_WIDTH, BoardLayout.CARD_HEIGHT, 12, 12));

        final Graphics2D copy = (Graphics2D) g.create();
        if (done) {
            // a finished task steps back: it is read, not picked
            copy.setComposite(AlphaComposite.SrcOver.derive(0.6f));
        }
        final int textX = x + PAD + (blocked ? 5 : 0);
        final int right = x + BoardLayout.CARD_WIDTH - PAD;

        // the row of the id and the title
        copy.setFont(bold);
        copy.setColor(MUTED);
        final String id = "#" + task.getId();
        copy.drawString(id, textX, y + 24);
        final FontMetrics boldMetrics = copy.getFontMetrics();
        final int afterId = textX + boldMetrics.stringWidth(id) + 6;
        copy.setColor(INK);
        copy.drawString(clip(task.getTitle(), boldMetrics, right - afterId), afterId, y + 24);

        // the row of the status pill, the due date and the link marks
        pill(copy, textX, y + 36, status == null ? "?" : status.name(), statusColor);
        copy.setFont(plain);
        final String marks = marks(board, task.getId());
        final FontMetrics plainMetrics = copy.getFontMetrics();
        final int marksWidth = marks.isEmpty() ? 0 : plainMetrics.stringWidth(marks) + 10;
        copy.setFont(task.getDueDate() != null && !task.getDueDate().isAfter(board.today()) && !done ? bold : plain);
        final FontMetrics dueMetrics = copy.getFontMetrics();
        final int dueX = textX + PILL_WIDTH + 8;
        copy.setColor(task.getDueDate() != null && !task.getDueDate().isAfter(board.today())
                && !done ? OVERDUE : MUTED);
        copy.drawString(clip(dueText(task.getDueDate(), board.today()), dueMetrics, right - marksWidth - dueX),
                dueX, y + 49);
        if (!marks.isEmpty()) {
            copy.setFont(bold);
            copy.setColor(MUTED);
            copy.drawString(marks, right - plainMetrics.stringWidth(marks), y + 49);
        }

        // the row of the priority, the project and the tags — the priority first as a tick
        // in its own colour, the same colour the P-lines stand in
        final int tickX = textX;
        copy.setColor(priorityColor("P" + task.getPriority()));
        copy.fillRect(tickX, y + 63, 5, 9);
        copy.setFont(small);
        copy.setColor(MUTED);
        String detail = "P" + task.getPriority();
        if (task.getParent() != null) {
            detail += " · " + task.getParent().getName();
        }
        final List<String> tags = new ArrayList<>();
        for (final Tag tag : task.getTags()) {
            tags.add(tag.getName());
        }
        if (!tags.isEmpty()) {
            detail += " · " + String.join(", ", tags);
        }
        final String waiting = blocked ? "blocked" : "";
        final FontMetrics smallMetrics = copy.getFontMetrics();
        final int detailRight = waiting.isEmpty() ? right : right - smallMetrics.stringWidth(waiting) - 8;
        final int textLeft = tickX + 11;
        copy.drawString(clip(detail, smallMetrics, detailRight - textLeft), textLeft, y + 73);
        if (blocked) {
            copy.setFont(small);
            copy.setColor(BLOCKS);
            copy.drawString(waiting, detailRight + 8, y + 73);
        }
        copy.dispose();
    }

    private void pill(final Graphics2D g, final int x, final int y, final String text, final Color color) {
        g.setColor(color);
        g.fill(new RoundRectangle2D.Float(x, y, PILL_WIDTH, PILL_HEIGHT, 8, 8));
        g.setFont(pillFont);
        g.setColor(Color.WHITE);
        g.drawString(text, x + (PILL_WIDTH - g.getFontMetrics().stringWidth(text)) / 2, y + PILL_HEIGHT - 4);
    }

    /** {@code due Dec 9}, {@code 4d overdue}, {@code due today} — or that there is none. */
    static String dueText(final LocalDate due, final LocalDate today) {
        if (due == null) {
            return "no due";
        }
        if (due.isEqual(today)) {
            return "due today";
        }
        if (due.isBefore(today)) {
            final long days = ChronoUnit.DAYS.between(due, today);
            return days + "d overdue";
        }
        return "due " + (due.getYear() == today.getYear()
                ? DateTimeFormatter.ofPattern("MMM d", Locale.ROOT).format(due)
                : DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ROOT).format(due));
    }

    /** {@code → 2  ← 1}: how many links the task holds, how many point at it — or nothing. */
    private static String marks(final Board board, final Long taskId) {
        String marks = "";
        final int outgoing = board.outgoing(taskId).size();
        final int incoming = board.incoming(taskId).size();
        if (outgoing > 0) {
            marks += "→ " + outgoing;
        }
        if (incoming > 0) {
            marks += (marks.isEmpty() ? "" : "   ") + "← " + incoming;
        }
        return marks;
    }

    /** How a pass of links is drawn: how thick, how opaque. */
    private enum Pass {
        /** Under the cards — the links as such. */
        UNDER(1.7f, 190),
        /** Thick under the cards: the links of the selected task, solid wherever no card is. */
        THICK(3f, 255),
        /** Faintly over the cards: a link that passes behind a card stays one line. */
        GHOST(1.7f, 46),
        /**
         * Over the cards as a wide light band: the links of the selected task cross a card they
         * pass behind without hiding its text; their heads and names are solid.
         */
        NAMED(5f, 96);

        final float width;
        final int alpha;

        Pass(final float width, final int alpha) {
            this.width = width;
            this.alpha = alpha;
        }
    }

    /**
     * The orthogonal path of a link: OUT of the source horizontally, DESCEND vertically at the
     * middle column, INTO the target horizontally — every segment axis-aligned, every turn a
     * right angle. The degenerate shapes (the same row, the same column) collapse cleanly.
     */
    static Point[] linkPath(final Point start, final Point end) {
        final int midX = (start.x + end.x) / 2;
        return new Point[] {new Point(start.x, start.y), new Point(midX, start.y),
                new Point(midX, end.y), new Point(end.x, end.y)};
    }

    private void paintLinks(final Graphics2D g, final BoardLayout layout, final List<TaskLinkView> links,
                            final Pass pass) {
        // the names of one pass: a name does not cover a name placed before it
        final List<Rectangle> names = new ArrayList<>();
        for (final TaskLinkView link : links) {
            final BoardLayout.Card from = layout.card(link.from());
            final BoardLayout.Card to = layout.card(link.to());
            if (from == null || to == null) {
                continue;
            }
            final Color color = linkColor(link.kind());
            final Point start = BoardLayout.anchor(from, to);
            final Point end = BoardLayout.anchor(to, from);
            final boolean named = pass == Pass.NAMED;
            final Point[] path = linkPath(start, end);
            final Color ink = new Color(color.getRed(), color.getGreen(), color.getBlue(), pass.alpha);
            final Graphics2D copy = (Graphics2D) g.create();
            copy.setColor(ink);
            copy.setStroke(new BasicStroke(pass.width, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 1; i < path.length; i++) {
                copy.drawLine(path[i - 1].x, path[i - 1].y, path[i].x, path[i].y);
            }
            if (pass != Pass.GHOST) {
                arrowHead(copy, path[path.length - 2], end, named ? color : ink);
            }
            if (named) {
                final String word = link.kind() == null ? "?" : link.kind().word();
                copy.setFont(small);
                final int wordWidth = copy.getFontMetrics().stringWidth(word);
                final Rectangle spot = nameSpot(layout, new Dimension(wordWidth + 10, NAME_HEIGHT), from, to, names);
                if (spot != null) {
                    names.add(spot);
                    copy.setColor(Color.WHITE);
                    copy.fill(new RoundRectangle2D.Float(spot.x, spot.y, spot.width, spot.height, 8, 8));
                    copy.setColor(color);
                    copy.draw(new RoundRectangle2D.Float(spot.x, spot.y, spot.width, spot.height, 8, 8));
                    copy.drawString(word, spot.x + 5, spot.y + 14);
                }
            }
            copy.dispose();
        }
    }

    /** The control points that bend the curve of a link: it leaves and arrives head-on. */
    private static Point[] bend(final Point start, final Point end) {
        final int dx = end.x - start.x;
        final int dy = end.y - start.y;
        if (Math.abs(dx) >= Math.abs(dy)) {
            final int bend = Integer.signum(dx) * Math.max(28, Math.min(90, Math.abs(dx) / 2));
            return new Point[] {new Point(start.x + bend, start.y), new Point(end.x - bend, end.y)};
        }
        final int bend = Integer.signum(dy) * Math.max(24, Math.min(70, Math.abs(dy) / 2));
        return new Point[] {new Point(start.x, start.y + bend), new Point(end.x, end.y - bend)};
    }

    /**
     * Where the name of a link stands on its curve: a label of the given size that covers no card
     * — with two pixels to spare — and no name placed before. The middle of the curve is tried
     * first, then points away from it. {@code null} when the name fits nowhere: a link between two
     * neighbours goes without one, its color and the line under the board say what it is.
     */
    static Rectangle nameSpot(final BoardLayout layout, final Dimension label, final BoardLayout.Card from,
                              final BoardLayout.Card to, final List<Rectangle> names) {
        final Point start = BoardLayout.anchor(from, to);
        final Point end = BoardLayout.anchor(to, from);
        final Point[] bend = bend(start, end);
        for (final float t : NAME_SPOTS) {
            final Point at = curve(start, bend[0], bend[1], end, t);
            final Rectangle box = new Rectangle(at.x - label.width / 2, at.y - label.height / 2, label.width,
                    label.height);
            if (isFree(box, layout, names)) {
                return box;
            }
        }
        return null;
    }

    private static boolean isFree(final Rectangle box, final BoardLayout layout, final List<Rectangle> names) {
        for (final BoardLayout.Card card : layout.cards()) {
            if (box.intersects(new Rectangle(card.x() - 2, card.y() - 2, BoardLayout.CARD_WIDTH + 4,
                    BoardLayout.CARD_HEIGHT + 4))) {
                return false;
            }
        }
        for (final Rectangle other : names) {
            if (box.intersects(other)) {
                return false;
            }
        }
        return true;
    }

    private static void arrowHead(final Graphics2D g, final Point from, final Point tip, final Color color) {
        final double length = Math.hypot(tip.x - from.x, tip.y - from.y);
        if (length < 1) {
            return;
        }
        final double ux = (tip.x - from.x) / length;
        final double uy = (tip.y - from.y) / length;
        final double px = -uy;
        final double py = ux;
        final double baseX = tip.x - ux * ARROW;
        final double baseY = tip.y - uy * ARROW;
        final int[] x = {tip.x, (int) Math.round(baseX + px * ARROW / 2.2), (int) Math.round(baseX - px * ARROW / 2.2)};
        final int[] y = {tip.y, (int) Math.round(baseY + py * ARROW / 2.2), (int) Math.round(baseY - py * ARROW / 2.2)};
        g.setColor(color);
        g.fillPolygon(x, y, 3);
    }

    /** A point on a cubic Bezier curve. */
    private static Point curve(final Point start, final Point control1, final Point control2, final Point end,
                               final float t) {
        final float u = 1 - t;
        final double x = u * u * u * start.x + 3 * u * u * t * control1.x + 3 * u * t * t * control2.x
                + t * t * t * end.x;
        final double y = u * u * u * start.y + 3 * u * u * t * control1.y + 3 * u * t * t * control2.y
                + t * t * t * end.y;
        return new Point((int) Math.round(x), (int) Math.round(y));
    }

    /** The text cut to the width, with an ellipsis where it was cut. */
    static String clip(final String text, final FontMetrics metrics, final int width) {
        if (text == null) {
            return "";
        }
        if (metrics.stringWidth(text) <= width) {
            return text;
        }
        String cut = text;
        while (!cut.isEmpty() && metrics.stringWidth(cut + "…") > width) {
            cut = cut.substring(0, cut.length() - 1);
        }
        return cut + "…";
    }

    static Color statusColor(final TaskStatus status) {
        if (status == null) {
            return FAINT;
        }
        return switch (status) {
            case DRAFT -> new Color(0x667085);
            case OPEN -> new Color(0x2E6FDB);
            case WIP -> new Color(0xB7791F);
            case DONE -> DONE;
        };
    }

    /** The color of a priority: the higher the line, the warmer. */
    static Color priorityColor(final String key) {
        return switch (key) {
            case "P1" -> new Color(0xC0392B);
            case "P2" -> new Color(0xD97706);
            case "P3" -> new Color(0x2563EB);
            case "P4" -> new Color(0x0E7490);
            default -> new Color(0x64748B);
        };
    }

    static Color linkColor(final TaskLinkKind kind) {
        return kind == TaskLinkKind.RELATES ? RELATES : BLOCKS;
    }
}
