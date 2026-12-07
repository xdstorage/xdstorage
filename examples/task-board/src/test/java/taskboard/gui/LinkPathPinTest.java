package taskboard.gui;

import org.junit.jupiter.api.Test;

import java.awt.Point;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The board's link arrows run with right angles: every segment axis-aligned, the ends on the cards. */
class LinkPathPinTest {

    @Test
    void linkPathIsOrthogonalWithRightAngles() {
        final Point start = new Point(300, 900); // a card in a lower row
        final Point end = new Point(80, 160);    // a card in the top row

        final Point[] path = BoardPainter.linkPath(start, end);

        assertEquals(4, path.length, "start, two bends, end");
        assertEquals(start, path[0], "the path starts on the source card");
        assertEquals(end, path[path.length - 1], "the path ends on the target card");
        for (int i = 1; i < path.length; i++) {
            final Point a = path[i - 1];
            final Point b = path[i];
            assertTrue(a.x == b.x || a.y == b.y,
                    "segment " + i + " (" + a + " -> " + b + ") must be axis-aligned — a right angle, not a diagonal");
        }
    }

    @Test
    void linkPathHandlesSameRowAndReversedDirection() {
        // the same row: the mid-Y equals the row — the degenerate middle segment collapses cleanly
        final Point[] same = BoardPainter.linkPath(new Point(100, 200), new Point(400, 200));
        for (int i = 1; i < same.length; i++) {
            assertTrue(same[i - 1].y == same[i].y, "the same-row path stays on the row");
        }
        // the reversed direction (a link drawn upward)
        final Point[] up = BoardPainter.linkPath(new Point(80, 160), new Point(300, 900));
        for (int i = 1; i < up.length; i++) {
            assertTrue(up[i - 1].x == up[i].x || up[i - 1].y == up[i].y, "upward too: axis-aligned");
        }
    }
}
