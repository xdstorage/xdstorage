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

import taskboard.core.AppException;
import taskboard.core.Board;

import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import javax.imageio.ImageIO;

/**
 * The board as a picture: what {@code board --image} writes. The window's own drawing code paints
 * it into an image, so the file shows what the window shows — and it needs no display.
 */
public final class BoardImage {

    /** How wide the picture is: five cards in a row, and the band that names the lines. */
    private static final int WIDTH = 1500;

    private BoardImage() {
    }

    /**
     * Draws a board into a PNG file.
     *
     * @param board the board
     * @param file  where to write; a relative path counts from the working directory, and a
     *              missing folder is created
     * @return the file, absolute
     * @throws AppException.Usage   when the name is not a path
     * @throws AppException.Storage when the file cannot be written
     */
    public static Path write(final Board board, final String file) {
        final Path target;
        try {
            target = Path.of(file).toAbsolutePath().normalize();
        } catch (final InvalidPathException e) {
            throw new AppException.Usage("--image '" + file + "' is not a path: " + e.getReason());
        }
        final BoardLayout layout = new BoardLayout(board, WIDTH);
        final BufferedImage image = new BufferedImage(layout.width(), layout.height(), BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = image.createGraphics();
        try {
            new BoardPainter().paint(graphics, layout, null, null);
        } finally {
            graphics.dispose();
        }
        try {
            if (target.getParent() != null) {
                Files.createDirectories(target.getParent());
            }
            ImageIO.write(image, "png", target.toFile());
        } catch (IOException | RuntimeException e) {
            throw new AppException.Storage("cannot write the image " + target + ": " + e, e);
        }
        return target;
    }
}
