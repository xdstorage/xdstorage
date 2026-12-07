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
        assertTrue(path[0].y == path[1].y, "the arrow EXITS the source horizontally");
        assertTrue(path[1].x == path[2].x, "the middle run DESCENDS vertically");
        assertTrue(path[2].y == path[3].y, "the arrow ENTERS the target horizontally");
        for (int i = 1; i < path.length; i++) {
            final Point a = path[i - 1];
            final Point b = path[i];
            assertTrue(a.x == b.x || a.y == b.y,
                    "segment " + i + " (" + a + " -> " + b + ") must be axis-aligned — a right angle, not a diagonal");
        }
    }

    @Test
    void linkPathHandlesSameRowAndVerticalNeighbor() {
        // the same row: the mid-X between the cards — the straight horizontal run
        final Point[] same = BoardPainter.linkPath(new Point(100, 200), new Point(400, 200));
        for (int i = 1; i < same.length; i++) {
            assertTrue(same[i - 1].y == same[i].y, "the same-row path stays on the row");
        }
        // the vertical neighbour (the same column): the horizontal stubs collapse, the run is vertical
        final Point[] down = BoardPainter.linkPath(new Point(300, 100), new Point(300, 500));
        for (int i = 1; i < down.length; i++) {
            assertTrue(down[i - 1].x == down[i].x, "the vertical-neighbour path stays on the column");
        }
        // the upward direction — the same H-V-H shape mirrored
        final Point[] up = BoardPainter.linkPath(new Point(80, 160), new Point(300, 900));
        assertTrue(up[0].y == up[1].y && up[1].x == up[2].x && up[2].y == up[3].y, "upward too: H-V-H");
    }
}
