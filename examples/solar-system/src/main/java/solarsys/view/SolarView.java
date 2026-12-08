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

package solarsys.view;

import javafx.application.Platform;
import javafx.embed.swing.JFXPanel;
import javafx.scene.Scene;
import javafx.scene.paint.Color;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTree;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.DefaultTreeModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;

/**
 * The Swing host of the 3D viewer: the object tree on the left (the drill-down into any
 * of the star systems), the JavaFX scene in the center, the time controls at the bottom.
 * The base loads ONCE into an immutable snapshot (the loader thread's transaction), the
 * FX thread only renders plain data.
 */
public final class SolarView {

    private SolarView() {
    }

    /** The tree path whose node's label equals the name (the picking → the tree highlight). */
    private static javax.swing.tree.TreePath findPath(final JTree tree, final String name) {
        final javax.swing.tree.TreeModel model = tree.getModel();
        final DefaultMutableTreeNode root = (DefaultMutableTreeNode) model.getRoot();
        final Enumeration<?> en = root.depthFirstEnumeration();
        while (en.hasMoreElements()) {
            final DefaultMutableTreeNode n = (DefaultMutableTreeNode) en.nextElement();
            if (n.toString().equals(name)) {
                return new javax.swing.tree.TreePath(n.getPath());
            }
        }
        return null;
    }

    public static void main(final String[] args) throws Exception {
        final String data = System.getenv().getOrDefault("SOLAR_DATA", "storage");
        final Path folder = Path.of(data);
        if (!Files.exists(folder)) {
            System.err.println("solar-view: no storage at " + folder.toAbsolutePath()
                    + " — creating a new one");
        }
        System.out.println("loading " + folder.toAbsolutePath() + " ...");
        final SceneData snap = SceneData.load(folder);
        System.out.println("loaded: " + snap.systems().size() + " star systems, "
                + snap.galaxyStars().size() + " stars");
        SwingUtilities.invokeLater(() -> show(snap));
    }

    private static void show(final SceneData snap) {
        // the JFXPanel FIRST: it starts the FX toolkit; the scene is then BUILT on the
        // FX thread (the FX nodes are not thread-safe) and the EDT waits for the handle
        final JFXPanel fxPanel = new JFXPanel();
        final java.util.concurrent.CountDownLatch ready = new java.util.concurrent.CountDownLatch(1);
        final UniverseScene[] ref = new UniverseScene[1];
        Platform.runLater(() -> {
            ref[0] = new UniverseScene(snap);
            final javafx.scene.Group holder = new javafx.scene.Group(ref[0].subScene());
            final Scene fx = new Scene(holder, Color.BLACK);
            fxPanel.setScene(fx);
            ref[0].subScene().widthProperty().bind(fx.widthProperty());
            ref[0].subScene().heightProperty().bind(fx.heightProperty());
            ref[0].showGalaxy(snap);
            ref[0].start();
            ready.countDown();
        });
        try {
            ready.await();
        } catch (final InterruptedException e) {
            Thread.currentThread().interrupt();
            return;
        }
        final UniverseScene scene = ref[0];
        final JLabel picked = new JLabel(" ");            // the name of the picked sphere

        final DefaultMutableTreeNode root = new DefaultMutableTreeNode("The Universe");
        final DefaultMutableTreeNode galaxy = new DefaultMutableTreeNode(
                "Milky Way — the galaxy (" + snap.galaxyStars().size() + " stars)");
        root.add(galaxy);
        for (final SceneData.SystemSnap s : snap.systems()) {
            galaxy.add(new DefaultMutableTreeNode(s.name()));
        }
        final JTree tree = new JTree(new DefaultTreeModel(root));
        for (int i = 0; i < tree.getRowCount(); i++) {
            tree.expandRow(i);
        }
        // the planets marker: the system rows read "Name  ·  N planets" (the user's ask —
        // just the label, not the planet nodes)
        final java.util.Map<String, Integer> planetCounts = new java.util.HashMap<>();
        for (final SceneData.SystemSnap s : snap.systems()) {
            planetCounts.put(s.name(), s.planets().size());
        }
        tree.setCellRenderer(new javax.swing.tree.DefaultTreeCellRenderer() {
            @Override
            public java.awt.Component getTreeCellRendererComponent(final JTree t, final Object value,
                    final boolean sel, final boolean exp, final boolean leaf,
                    final int row, final boolean focus) {
                super.getTreeCellRendererComponent(t, value, sel, exp, leaf, row, focus);
                final Integer count = planetCounts.get(value.toString());
                if (count != null && count > 0) {
                    setText(value.toString() + "  ·  " + count + (count == 1 ? " planet" : " planets"));
                }
                return this;
            }
        });
        tree.addTreeSelectionListener(e -> {
            final Object node = tree.getLastSelectedPathComponent();
            if (node == null) {
                return;
            }
            final String name = node.toString();
            Platform.runLater(() -> {
                if (name.startsWith("Milky Way")) {
                    scene.showGalaxy(snap);
                } else {
                    snap.systems().stream()
                            .filter(s -> s.name().equals(name))
                            .findFirst()
                            .ifPresent(scene::showSystem);
                }
            });
        });

        final JPanel timeBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 4));
        timeBar.add(new JLabel("time:"));
        final String[][] speeds = {{"⏸", "0"}, {"1 day/s", "1"}, {"1 month/s", "30"},
                {"1 year/s", "365"}, {"10 years/s", "3650"}};
        for (final String[] b : speeds) {
            final JButton btn = new JButton(b[0]);
            btn.addActionListener(e -> scene.setSpeed(Double.parseDouble(b[1])));
            timeBar.add(btn);
        }
        final JLabel note = new JLabel("    not to scale: the body radii and the moon orbits are exaggerated");
        note.setBorder(BorderFactory.createEmptyBorder(0, 12, 0, 0));
        timeBar.add(note);
        final JLabel spacer = new JLabel("        ");
        timeBar.add(spacer);
        timeBar.add(picked);
        // the 3D picking: the click on a star/planet sphere highlights its tree row (when
        // the tree carries it) and prints the name into the status bar
        scene.setPickListener(name -> SwingUtilities.invokeLater(() -> {
            picked.setText("selected: " + name);
            final javax.swing.tree.TreePath path = findPath(tree, name);
            if (path != null) {
                tree.setSelectionPath(path);
                tree.scrollPathToVisible(path);
            }
        }));

        final JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,
                new JScrollPane(tree), fxPanel);
        split.setDividerLocation(280);

        final JFrame frame = new JFrame("SolarView — the rotating model of the Milky Way");
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        frame.setLayout(new BorderLayout());
        frame.add(split, BorderLayout.CENTER);
        frame.add(timeBar, BorderLayout.SOUTH);
        frame.setSize(1440, 920);
        frame.setVisible(true);

        // the self-screenshot for the headless verification: SOLAR_VIEW_SHOT=/path.png
        // captures the frame after 9 s (the first orbits drawn) and exits
        // THE CINE MODE: SOLAR_VIEW_CINE=dir — the automatic film: the galaxy drifts
        // 9.5 s, the dive into Sol's system at 1 year/s, the Robot captures 8 fps
        final String cine = System.getenv("SOLAR_VIEW_CINE");
        if (cine != null) {
            final Thread cineThread = new Thread(() -> {
                try {
                    final java.io.File dir = new java.io.File(cine);
                    dir.mkdirs();
                    final java.awt.Rectangle rect = new java.awt.Rectangle(
                            frame.getLocationOnScreen(), frame.getSize());
                    final long t0 = System.currentTimeMillis();
                    boolean dove = false;
                    int n = 0;
                    while (n < 120) {                        // 15 s: 5 the galaxy + 10 the system
                        final long el = System.currentTimeMillis() - t0;
                        if (!dove && el > 5200) {
                            dove = true;
                            Platform.runLater(() -> {
                                snap.systems().stream()
                                        .filter(x -> x.name().equals("Sol")).findFirst()
                                        .ifPresent(x -> {
                                            scene.showSystem(x);
                                            scene.setSpeed(365);   // 1 year/s — the orbits whirl
                                        });
                            });
                        }
                        Thread.sleep(40);                    // let the FX pulse paint
                        final java.awt.image.BufferedImage img = new java.awt.Robot()
                                .createScreenCapture(rect);
                        javax.imageio.ImageIO.write(img, "png",
                                new java.io.File(dir, String.format("frame-%04d.png", n++)));
                        Thread.sleep(85);                    // ~8 fps total
                    }
                } catch (final Exception e) {
                    e.printStackTrace();
                }
                System.exit(0);
            }, "cine");
            cineThread.start();
        }
        final String pick = System.getenv("SOLAR_VIEW_PICK");
        if (pick != null) {
            Platform.runLater(() -> ref[0].pickByName(pick));
        }
        final String system = System.getenv("SOLAR_VIEW_SYSTEM");
        if (system != null) {
            Platform.runLater(() -> snap.systems().stream()
                    .filter(x -> x.name().equals(system)).findFirst()
                    .ifPresent(scene::showSystem));
        }
        final String shot = System.getenv("SOLAR_VIEW_SHOT");
        if (shot != null) {
            new javax.swing.Timer(9000, e -> {
                try {
                    final java.awt.image.BufferedImage img = new java.awt.Robot()
                            .createScreenCapture(new java.awt.Rectangle(frame.getLocationOnScreen(),
                                    frame.getSize()));
                    javax.imageio.ImageIO.write(img, "png", new java.io.File(shot));
                    System.out.println("screenshot written: " + shot);
                } catch (final Exception ex) {
                    System.err.println("screenshot failed: " + ex);
                }
                if (System.getenv("SOLAR_VIEW_SHOT2") == null) {
                    System.exit(0);                      // the single-shot mode exits; the two-shot run continues
                }
            }).start();
        }
        // the SECOND shot later in the same run: SOLAR_VIEW_SHOT2 — proves the rotation
        final String shot2 = System.getenv("SOLAR_VIEW_SHOT2");
        if (shot2 != null) {
            new javax.swing.Timer(24000, e -> {
                try {
                    final java.awt.image.BufferedImage img = new java.awt.Robot()
                            .createScreenCapture(new java.awt.Rectangle(frame.getLocationOnScreen(),
                                    frame.getSize()));
                    javax.imageio.ImageIO.write(img, "png", new java.io.File(shot2));
                    System.out.println("second screenshot written: " + shot2);
                } catch (final Exception ex) {
                    System.err.println("screenshot2 failed: " + ex);
                }
                System.exit(0);
            }).start();
        }
    }
}
