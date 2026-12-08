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
import javafx.scene.AmbientLight;
import javafx.scene.Group;
import javafx.scene.PerspectiveCamera;
import javafx.scene.Scene;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.Sphere;
import javafx.stage.Stage;

/** The minimal 3D pipeline smoke: one lit sphere, one camera. SOLAR_VIEW_SHOT captures. */
public class FxSmoke {

    private FxSmoke() {
    }

    public static void main(final String[] args) throws Exception {
        final JFXPanel boot = new JFXPanel();        // starts the FX toolkit
        Platform.runLater(() -> build(boot));
    }

    private static void build(final JFXPanel boot) {
        final Sphere snear = new Sphere(60);          // at z=-300
        final PhongMaterial mn = new PhongMaterial();
        mn.setDiffuseColor(new Color(0, 1, 1, 1));
        snear.setMaterial(mn);
        snear.setTranslateZ(-300);
        final Sphere sfar = new Sphere(60);           // at z=+300
        final PhongMaterial mf = new PhongMaterial();
        mf.setDiffuseColor(Color.MAGENTA);
        sfar.setMaterial(mf);
        sfar.setTranslateZ(300);
        final Group root = new Group(snear, sfar, new AmbientLight(Color.WHITE));
        final PerspectiveCamera cam = new PerspectiveCamera();
        cam.setTranslateZ(-500);
        root.getChildren().add(cam);
        final Scene scene = new Scene(root, 800, 600, Color.BLACK);
        scene.setCamera(cam);
        boot.setScene(scene);
        final javax.swing.JFrame f = new javax.swing.JFrame("fx-smoke");
        f.add(boot);
        f.setSize(800, 600);
        f.setVisible(true);
        final String shot = System.getenv("SOLAR_VIEW_SHOT");
        new java.util.Timer(true).schedule(new java.util.TimerTask() {
            @Override public void run() {
                try {
                    final java.awt.image.BufferedImage img = new java.awt.Robot()
                            .createScreenCapture(new java.awt.Rectangle(100, 100, 700, 500));
                    javax.imageio.ImageIO.write(img, "png", new java.io.File(shot));
                    System.out.println("smoke shot written");
                } catch (final Exception e) {
                    e.printStackTrace();
                }
                System.exit(0);
            }
        }, 5000);
    }

}
