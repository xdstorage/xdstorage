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

import javafx.animation.AnimationTimer;
import javafx.scene.Group;
import javafx.scene.PerspectiveCamera;
import javafx.scene.PointLight;
import javafx.scene.SubScene;
import javafx.scene.SceneAntialiasing;
import javafx.scene.paint.Color;
import javafx.scene.paint.PhongMaterial;
import javafx.scene.shape.CullFace;
import javafx.scene.shape.MeshView;
import javafx.scene.shape.Sphere;
import javafx.scene.shape.TriangleMesh;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Translate;

import java.util.List;

/**
 * The 3D scene: a star system with the orbits advancing by radius + period + phase +
 * inclination (the data the base carries), the retrograde moons by the negative period
 * sign, the belts as the rotating point rings, the comets on their true ellipses (the
 * star at the focus, the mean angular motion). The galaxy mode draws the stars at their
 * galactic coordinates. The visual scale exaggerates the body radii and the moon orbits —
 * the honest "not to scale" contract with the viewer.
 */
public final class UniverseScene {

    static final double AU = 20.0;          // the FX units per AU
    static final int SEED = 0x53EF;         // the deterministic phases for the unknowns

    private final Group world = new Group();
    private final Group rig = new Group();          // the yaw (the mouse x)
    private final Group pitch = new Group();        // the pitch (the mouse y)
    private final PerspectiveCamera camera = new PerspectiveCamera(true);
    private final SubScene subScene;
    private final AnimationTimer timer;

    private volatile double tDays = 0;
    private volatile double speed = 1;              // the days per second
    private volatile double camDist = 120;

    // THE PICKING: the named spheres (the stars, the planets, the moons) + the click
    // handler that highlights the picked one and reports the name to the Swing host
    private final java.util.Map<javafx.scene.Node, String> named = new java.util.HashMap<>();
    private Sphere selected = null;
    private volatile java.util.function.Consumer<String> pickListener;

    public void setPickListener(final java.util.function.Consumer<String> listener) {
        this.pickListener = listener;
    }

    private Sphere namedSphere(final double r, final Color c, final String name) {
        final Sphere s = sphere(r, c);
        named.put(s, name);
        return s;
    }

    private void installPicking() {
        subScene.setOnMouseClicked(e -> {
            if (e.getPickResult() == null) {
                return;
            }
            javafx.scene.Node n = e.getPickResult().getIntersectedNode();
            while (n != null && !named.containsKey(n)) {
                n = n.getParent();
            }
            if (n == null) {
                return;                                  // the void click — keep the old pick
            }
            pick((Sphere) n);
        });
    }

    /** The shared pick path: the glow highlight + the name to the Swing host. */
    private void pick(final Sphere pickedSphere) {
        if (selected != null && selected.getMaterial() instanceof final PhongMaterial oldM) {
            oldM.setSelfIlluminationMap(null);           // the old highlight off
        }
        selected = pickedSphere;
        if (selected.getMaterial() instanceof final PhongMaterial m) {
            final javafx.scene.image.WritableImage glow = new javafx.scene.image.WritableImage(1, 1);
            glow.getPixelWriter().setColor(0, 0, Color.WHITE);
            m.setSelfIlluminationMap(glow);              // the picked one glows
        }
        if (pickListener != null) {
            pickListener.accept(named.get(pickedSphere));
        }
    }

    /** The programmatic pick (the verification hook): the same path as the mouse click. */
    public void pickByName(final String name) {
        for (final java.util.Map.Entry<javafx.scene.Node, String> en : named.entrySet()) {
            if (en.getValue().equals(name)) {
                pick((Sphere) en.getKey());
                return;
            }
        }
    }

    public UniverseScene(final SceneData data) {
        camera.setFarClip(60000);
        camera.setNearClip(0.05);
        pitch.getChildren().add(camera);
        camera.setTranslateZ(-camDist);               // the empirical JavaFX convention: the camera
        // looks toward +Z of its parent frame — the content at the origin needs the NEGATIVE z
        rig.getChildren().add(pitch);
        world.getChildren().add(rig);
        rig.setTranslateY(0);                      // the camera a bit above the plane
        
        buildGalaxy(data);                           // the first view = the galaxy
        subScene = new SubScene(world, 800, 600, true, SceneAntialiasing.BALANCED);
        subScene.setFill(Color.BLACK);
        subScene.setCamera(camera);
        installCameraControls();
        installPicking();
        timer = new AnimationTimer() {
            private long last = 0;
            @Override public void handle(final long now) {
                if (last != 0) {
                    tDays += speed * (now - last) / 1e9;
                }
                last = now;
                advance(tDays);
            }
        };
    }

    /** Loads a system view (the drill-down) and resets the clock. The TILT = on the
     * content, not the camera: the rotated-camera path blackened the render on this
     * box (the empirical JavaFX camera behavior), the tilted content = the same picture. */
    public void showSystem(final SceneData.SystemSnap s) {
        tDays = 0;
        advanceables.clear();
        named.clear();                               // the old view's spheres leave the graph
        final Group g = buildSystem(s);
        g.setRotationAxis(Rotate.X_AXIS);
        g.setRotate(-55);                            // the classic tilted view, on the content
        g.setTranslateX(0);
        world.getChildren().setAll(rig, g);
        camDist = Math.max(110, Math.sqrt(s.planets().stream()
                .mapToDouble(p -> Math.min(Math.max(p.au(), 0.05), 50)).max().orElse(5)) * AU * 1.8 + 24);
        camera.setTranslateZ(-camDist);
        rig.setTranslateX(0);                        // the system view centers on its star
        speed = 30;
    }

    /** Loads the galaxy view: the stars at their galactic coordinates, Sgr A* in the center. */
    public void showGalaxy(final SceneData data) {
        tDays = 0;
        advanceables.clear();
        named.clear();                               // the old view's spheres leave the graph
        final Group g = buildGalaxy(data);
        g.setRotationAxis(Rotate.X_AXIS);
        g.setRotate(-55);                            // the schematic disk, tilted for the depth
        g.setTranslateX(-133.5);                     // the disk center lands on the camera axis
        world.getChildren().setAll(rig, g);
        camDist = 1050;                              // outside the 250-unit disk radius
        camera.setTranslateZ(-camDist);
        rig.setTranslateX(0);
        speed = 30;                                  // the disk turns once per ~2 minutes at this pace
    }

    public SubScene subScene() {
        return subScene;
    }


    public void setSpeed(final double daysPerSecond) {
        this.speed = daysPerSecond;
    }

    public void start() {
        timer.start();
    }

    // ── the system view ─────────────────────────────────────────────────────────

    private Group buildSystem(final SceneData.SystemSnap s) {
        final Group g = new Group();
        g.getChildren().add(new javafx.scene.AmbientLight(new Color(0.18, 0.18, 0.24, 1)));
        final PointLight sun = new PointLight(new Color(1, 0.97, 0.9, 1));
        g.getChildren().add(sun);

        // the star: SELF-LUMINOUS — its own PointLight cannot light its surface
        final Sphere star = namedSphere(4.2, new Color(1, 0.93, 0.6, 1), s.name());
        final PhongMaterial sm = (PhongMaterial) star.getMaterial();
        sm.setSpecularColor(Color.BLACK);
        final javafx.scene.image.WritableImage glow = new javafx.scene.image.WritableImage(1, 1);
        glow.getPixelWriter().setColor(0, 0, new Color(0.95, 0.85, 0.5, 1));
        sm.setSelfIlluminationMap(glow);           // the true emissive: the 1x1 self-illum map
        g.getChildren().add(star);

        for (final SceneData.PlanetSnap p : s.planets()) {
            // the visual compression + the cap at 50 AU (Sedna's 506 would blow the frame)
            final double a = Math.sqrt(Math.min(Math.max(p.au(), 0.05), 50)) * AU;
            final Group orbitPlane = new Group();                    // the tilt lives here
            orbitPlane.getTransforms().add(new Rotate(p.incDeg() <= 0 ? 0.001 : p.incDeg(), Rotate.X_AXIS));
            orbitPlane.getChildren().add(ringMesh(a, 0.09, new Color(0.45, 0.62, 0.82, 0.6)));
            final Sphere body = namedSphere(visualRadius(p.radiusKm(), 0.8), typeColor(p.type()), p.name());
            final Phase phase = new Phase(p.name(), p.phaseDeg());
            final double period = p.periodDays() <= 0 ? 365 : p.periodDays();
            advanceables.add(dt -> {
                final double ang = Math.toRadians(phase.deg() + 360.0 * dt / period);
                body.setTranslateX(a * Math.cos(ang));
                body.setTranslateZ(-a * Math.sin(ang));
            });
            orbitPlane.getChildren().add(body);
            g.getChildren().add(orbitPlane);

            // the moons: the exaggerated orbits around the body (the true km scale is invisible)
            final Group bodyRig = new Group();
            bodyRig.getTransforms().add(new Translate(0, 0, 0));
            int mi = 0;
            for (final SceneData.MoonSnap m : s.moons()) {
                if (!m.planetName().equals(p.name())) {
                    continue;
                }
                final double mR = Math.max(1.6, body.getRadius() + 0.7 + mi * 0.9) + 0.6;
                final double mPeriod = m.periodDays();               // the sign = the direction!
                final Sphere moon = namedSphere(Math.max(0.22, visualRadius(m.radiusKm(), 0.22)),
                        new Color(0.75, 0.75, 0.78, 1), m.name());
                final Phase mph = new Phase(m.name(), -1);
                advanceables.add(dt -> {
                    final double ang = Math.toRadians(mph.deg() + 360.0 * dt / mPeriod);
                    moon.setTranslateX(mR * Math.cos(ang));
                    moon.setTranslateZ(-mR * Math.sin(ang));
                });
                final Group moonRig = new Group();
                moonRig.getChildren().add(moon);
                moonRig.getTransforms().add(new Rotate(15 + mi * 9, Rotate.X_AXIS));
                bodyRig.getChildren().add(moonRig);
                mi++;
            }
            advanceables.add(dt -> bodyRig.setTranslateX(body.getTranslateX()));
            advanceables.add(dt -> bodyRig.setTranslateZ(body.getTranslateZ()));
            g.getChildren().add(bodyRig);
        }

        // the belts: the rotating tilted point rings of the real asteroids
        for (final SceneData.BeltSnap b : s.belts()) {
            final Group beltPlane = new Group();
            beltPlane.getTransforms().add(new Rotate(Math.max(0.001, b.incDeg()), Rotate.X_AXIS));
            final Group beltSpin = new Group();
            for (final SceneData.AsteroidSnap a : b.asteroids()) {
                final double au = a.orbitAu() > 0 ? a.orbitAu()
                    : (b.innerAu() + b.outerAu()) / 2
                      + ((seed(a.name()) % 1000) / 1000.0 - 0.5) * (b.outerAu() - b.innerAu());
            final double r = Math.sqrt(Math.min(Math.max(au, 0.05), 50)) * AU;
                final double ang = Math.toRadians(seed(a.name()) % 360);
                final Sphere dot = sphere(0.07, new Color(0.62, 0.58, 0.52, 1));
                dot.setTranslateX(r * Math.cos(ang));
                dot.setTranslateZ(-r * Math.sin(ang));
                dot.setTranslateY(((seed(a.name()) % 97) / 97.0 - 0.5) * 0.9);
                beltSpin.getChildren().add(dot);
            }
            final double midAu = (b.innerAu() + b.outerAu()) / 2;
            final double beltPeriod = Math.pow(midAu, 1.5) * 365.25; // Kepler
            advanceables.add(dt -> beltSpin.setRotate(360.0 * dt / beltPeriod));
            beltPlane.getChildren().add(beltSpin);
            beltPlane.getChildren().add(ringMesh(Math.sqrt(b.innerAu()) * AU, 0.02, new Color(0.4, 0.4, 0.45, 0.18)));
            beltPlane.getChildren().add(ringMesh(Math.sqrt(b.outerAu()) * AU, 0.02, new Color(0.4, 0.4, 0.45, 0.18)));
            g.getChildren().add(beltPlane);
        }

        // the comets: the true ellipses, the star at the focus, the mean angular motion
        for (final SceneData.CometSnap k : s.comets()) {
            if (!k.bound()) {
                continue;                                        // the unbound pass through — skip in the MVP
            }
            final double peri = Math.sqrt(Math.max(k.periAu(), 0.05)) * AU;
            final double aph = Math.sqrt(Math.max(k.aphAu(), peri)) * AU;
            final double e = (aph - peri) / (aph + peri);
            final double a = (aph + peri) / 2;
            final Group plane = new Group();
            plane.getTransforms().add(new Rotate(Math.max(0.001, k.incDeg()), Rotate.X_AXIS));
            plane.getChildren().add(ellipseMesh(a, e, 0.045, new Color(0.55, 0.75, 0.9, 0.4)));
            final Sphere dot = sphere(0.16, new Color(0.8, 0.9, 1, 1));
            final Phase ph = new Phase(k.name(), -1);
            final double period = k.periodYears() > 0 ? k.periodYears() * 365.25 : 36525;
            advanceables.add(dt -> {
                final double ang = Math.toRadians(ph.deg() + 360.0 * dt / period);
                final double r = a * (1 - e * e) / (1 + e * Math.cos(ang));
                dot.setTranslateX(r * Math.cos(ang));
                dot.setTranslateZ(-r * Math.sin(ang));
            });
            plane.getChildren().add(dot);
            g.getChildren().add(plane);
        }
        return g;
    }

    // ── the galaxy view ─────────────────────────────────────────────────────────

    private Group buildGalaxy(final SceneData data) {
        final Group g = new Group();
        g.getChildren().add(new javafx.scene.AmbientLight(new Color(0.8, 0.8, 0.9, 1)));
        // Sgr A* — the center, invariant
        g.getChildren().add(sphere(1.6, new Color(0.05, 0.03, 0.06, 1)));
        g.getChildren().add(sphere(0.35, new Color(1, 0.85, 0.4, 1)));

        // THE SPINNING DISK: everything below rotates rigidly (the schematic rotation —
        // the arms stay coherent; the differential winding is the future polish)
        final Group spin = new Group();
        g.getChildren().add(spin);
        final double s = 5.0;                            // the units per kly
        // the disk rings (the opaque ones: the transparent blend sawtoothed here)
        spin.getChildren().add(ringMesh(50 * s, 5, new Color(0.16, 0.2, 0.3, 1)));
        spin.getChildren().add(ringMesh(25 * s, 4, new Color(0.18, 0.22, 0.33, 1)));
        spin.getChildren().add(ringMesh(8 * s, 3, new Color(0.2, 0.25, 0.36, 1)));

        // THE SCHEMATIC SPIRAL SCATTER (not-to-scale — the header says so): the true
        // galactic offsets of the catalog = the 16-ly neighborhood = a subpixel dot at
        // the disk scale, so the stars ride a two-armed logarithmic spiral (the MW's
        // two major arms) with a central bulge; Sol keeps its TRUE galactocentric
        // radius (26.7 kly) on the green marker
        int scattered = 0;
        for (final SceneData.StarSnap star : data.galaxyStars()) {
            final Sphere dot = sphere(2.2, starColor(star.spec()));
            final double h = seed(star.name());
            final double r1 = (h % 997) / 997.0;         // the stable 0..1 stream
            final double r2 = ((h / 7) % 997) / 997.0;
            final double r3 = ((h / 61) % 997) / 997.0;
            final double rr;
            final double aa;
            if (star.name().equals("Sol")) {
                rr = 26.7;                               // the TRUE galactocentric radius
                aa = 0;
            } else if (r1 < 0.18) {
                rr = 1.5 + r2 * 6.5;                     // the central bulge, the random angles
                aa = Math.toRadians(h % 360);
            } else {
                rr = 9 + r2 * 41;                        // 9..50 kly along the arms
                final double arm = (h / 13) % 2;         // the two major arms
                final double twist = Math.log(rr / 9.0) / 0.25; // the logarithmic sweep
                aa = arm * Math.PI + twist + (r3 - 0.5) * 0.9;  // the arm + the spread
            }
            dot.setTranslateX(rr * s * Math.cos(aa));
            dot.setTranslateZ(-rr * s * Math.sin(aa));
            dot.setTranslateY((r3 - 0.5) * 4);           // the disk thickness hint
            named.put(dot, star.name());
            spin.getChildren().add(dot);
            scattered++;
        }
        // the Sol marker rides the spin at its true radius
        final Sphere sol = namedSphere(3.2, new Color(0.3, 1, 0.5, 1), "Sol");
        sol.setTranslateX(26.7 * s);
        spin.getChildren().add(sol);
        // the schematic rotation: a full turn per 3600 catalog days
        advanceables.add(dt -> spin.setRotate(360.0 * dt / 3600.0));
        System.err.println("[galaxy] scattered=" + scattered + " of " + data.galaxyStars().size());
        return g;
    }

    // ── the per-frame advance ───────────────────────────────────────────────────

    private final List<java.util.function.DoubleConsumer> advanceables = new java.util.ArrayList<>();

    private void advance(final double t) {
        for (final java.util.function.DoubleConsumer a : advanceables) {
            a.accept(t);
        }
    }

    // ── the camera controls ─────────────────────────────────────────────────────

    private void installCameraControls() {
        final double[] last = new double[2];
        subScene.setOnMousePressed(e -> {
            last[0] = e.getSceneX();
            last[1] = e.getSceneY();
        });
        rig.setRotationAxis(Rotate.Y_AXIS);
        pitch.setRotationAxis(Rotate.X_AXIS);
        subScene.setOnMouseDragged(e -> {
            rig.setRotate(rig.getRotate() + (e.getSceneX() - last[0]) * 0.4);
            pitch.setRotate(clamp(pitch.getRotate() - (e.getSceneY() - last[1]) * 0.3, -85, 85));
            last[0] = e.getSceneX();
            last[1] = e.getSceneY();
        });
        subScene.setOnScroll(e -> {
            camDist = clamp(camDist * (e.getDeltaY() > 0 ? 0.88 : 1.14), 8, 4000);
            camera.setTranslateZ(-camDist);
        });
    }

    private static double clamp(final double v, final double lo, final double hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    // ── the mesh helpers ────────────────────────────────────────────────────────

    /** The orbital phase: the real one if known, else the deterministic seed from the name. */
    private static final class Phase {
        private final String name;
        private final double declared;

        Phase(final String name, final double declared) {
            this.name = name;
            this.declared = declared;
        }

        double deg() {
            return declared >= 0 ? declared : seed(name) % 360;
        }
    }

    private static double seed(final String s) {
        return Math.abs((SEED * 31 + s.hashCode()) % 100000);
    }

    private static double visualRadius(final double radiusKm, final double base) {
        if (radiusKm <= 0) {
            return base;
        }
        return clamp(base * Math.pow(radiusKm / 6371.0, 0.35), base * 0.6, base * 3.0);
    }

    private static Color typeColor(final String type) {
        return switch (type) {
            case "GAS_GIANT" -> new Color(0.85, 0.72, 0.5, 1);
            case "ICE_GIANT" -> new Color(0.5, 0.68, 0.9, 1);
            case "DWARF" -> new Color(0.62, 0.6, 0.58, 1);
            default -> new Color(0.45, 0.6, 0.72, 1);            // the terrestrials
        };
    }

    private static Color starColor(final String spec) {
        if (spec == null) {
            return Color.WHITE;
        }
        final char cls = Character.toUpperCase(spec.charAt(0));
        return switch (cls) {
            case 'O', 'B' -> new Color(0.7, 0.8, 1, 1);
            case 'A' -> new Color(0.9, 0.93, 1, 1);
            case 'F' -> new Color(1, 0.98, 0.9, 1);
            case 'G' -> new Color(1, 0.95, 0.75, 1);
            case 'K' -> new Color(1, 0.85, 0.6, 1);
            case 'M' -> new Color(1, 0.7, 0.5, 1);
            default -> new Color(0.9, 0.75, 0.7, 1);             // D/T/white dwarfs
        };
    }

    private static Sphere sphere(final double r, final Color c) {
        final Sphere s = new Sphere(r, 48);
        final PhongMaterial m = new PhongMaterial();
        m.setDiffuseColor(c);
        m.setSpecularColor(new Color(0.2, 0.2, 0.2, 1));
        s.setMaterial(m);
        return s;
    }

    /** The flat ribbon ring in the XZ plane — the honest orbit line. */
    private static MeshView ringMesh(final double radius, final double width, final Color c) {
        return ribbon(radius, 0, width, 0, c);       // e = 0: the uniform circle
    }

    /** The ellipse ribbon with the focus at the origin: a, e, offset -a·e toward the periapsis. */
    private static MeshView ellipseMesh(final double a, final double e, final double width, final Color c) {
        return ribbon(a, e, width, -a * e, c);
    }

    private static MeshView ribbon(final double a, final double e, final double width,
                                   final double centerShift, final Color c) {
        final int seg = 180;
        final float[] pts = new float[seg * 4 * 3];          // 4 corners per segment, no sharing
        for (int i = 0; i < seg; i++) {
            final double t0 = 2 * Math.PI * i / seg;
            final double t1 = 2 * Math.PI * (i + 1) / seg;
            final double r0 = a * (1 - e * e) / (1 + e * Math.cos(t0));
            final double r1 = a * (1 - e * e) / (1 + e * Math.cos(t1));
            final int b = i * 12;
            pts[b + 0] = (float) ((r0 - width / 2) * Math.cos(t0) + centerShift);
            pts[b + 1] = 0;
            pts[b + 2] = (float) (-(r0 - width / 2) * Math.sin(t0));
            pts[b + 3] = (float) ((r0 + width / 2) * Math.cos(t0) + centerShift);
            pts[b + 4] = 0;
            pts[b + 5] = (float) (-(r0 + width / 2) * Math.sin(t0));
            pts[b + 6] = (float) ((r1 - width / 2) * Math.cos(t1) + centerShift);
            pts[b + 7] = 0;
            pts[b + 8] = (float) (-(r1 - width / 2) * Math.sin(t1));
            pts[b + 9] = (float) ((r1 + width / 2) * Math.cos(t1) + centerShift);
            pts[b + 10] = 0;
            pts[b + 11] = (float) (-(r1 + width / 2) * Math.sin(t1));
        }
        final float[] tex = new float[seg * 4 * 2];
        // the faces interleave the POINT and the TEXCOORD indices: [p0,t,p1,t,p2,t]
        final int[] idx = new int[seg * 6];
        for (int i = 0; i < seg; i++) {
            final int b = i * 4;
            final int b2 = ((i + 1) % seg) * 4;
            idx[i * 6 + 0] = b;
            idx[i * 6 + 1] = b;
            idx[i * 6 + 2] = b + 2;
            idx[i * 6 + 3] = b + 2;
            idx[i * 6 + 4] = b + 1;
            idx[i * 6 + 5] = b + 1;
        }
        final TriangleMesh mesh = new TriangleMesh();
        mesh.getPoints().addAll(pts);
        mesh.getTexCoords().addAll(tex);
        mesh.getFaces().addAll(idx);
        final MeshView mv = new MeshView(mesh);
        final PhongMaterial m = new PhongMaterial();
        m.setDiffuseColor(c);
        m.setSpecularColor(Color.TRANSPARENT);
        m.setDiffuseMap(null);
        mv.setMaterial(m);
        mv.setCullFace(CullFace.NONE);
        return mv;
    }
}
