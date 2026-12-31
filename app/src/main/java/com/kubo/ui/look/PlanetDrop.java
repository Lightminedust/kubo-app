package com.kubo.ui.look;

import javafx.scene.paint.Color;

/** A planet with its ring, which turns, and its moon; the logo floats in front of it. */
final class PlanetDrop extends Dotted {

    private static final double TILT = -0.34;
    private static final double FLAT = 0.25;
    private static final int STARS = 230;

    private float[] base = new float[0];
    private double px;
    private double py;
    private double r;
    private int white;
    private int night;

    @Override
    Color[] colours(Color ink) {
        Color night = Color.web("#07070d").interpolate(ink, 0.03);
        return new Color[]{night, night.interpolate(ink, 0.30), night.interpolate(ink, 0.64), ink.interpolate(Color.WHITE, 0.10), ink.interpolate(Color.WHITE, 0.62), Color.web("#fdfdff")};
    }

    @Override
    double pale() {
        return 0.45;
    }

    /** Under the ring. */
    @Override
    public Voice voice(Ground ground) {
        return Voice.of(Voice.Kind.CENTRED, ground.x() + 8, ground.y() + ground.tall() * 0.86, ground.wide() - 16, ground.tall() * 0.14);
    }

    @Override
    void prepare(Ground ground) {
        base = new float[wide * tall];
        px = cx();
        py = y + h * 0.48;
        r = Math.min(w * 0.235, h * 0.29);
        white = argb(Color.web("#fdfdff"));
        night = argb(colours(ground.ink())[0]);
        for (int j = 0; j < tall; j++) {
            for (int i = 0; i < wide; i++) {
                double cloud = Light.clouds(i * 0.011 + 3, j * 0.017 + 5);
                double band = Math.exp(-Math.pow((j - tall * 0.5 + (i - wide * 0.5) * 0.36) / (tall * 0.42), 2));
                base[j * wide + i] = (float) Math.max(0, (cloud - 0.42) * 3.1 * band);
            }
        }
    }

    @Override
    public double pace() {
        return 8;
    }

    @Override
    void paint(double time) {
        System.arraycopy(base, 0, tones, 0, base.length);
        java.util.Arrays.fill(over, 0);
        for (int i = 0; i < STARS; i++) {
            int sx = (int) (Light.any(i * 7 + 1) * wide);
            int sy = (int) (Light.any(i * 7 + 2) * tall);
            double much = 1.2 + 3.6 * Math.pow(Light.any(i * 7 + 3), 2.4);
            double twinkle = i % 5 == 0 ? 0.55 + 0.45 * Math.sin(time * (0.7 + Light.any(i)) + i) : 1;
            tone(sx, sy, Math.max(tones[sy * wide + sx], Math.round(much * twinkle)));
            if (much > 4.2 && twinkle > 0.7) {
                tone(sx + 1, sy, 2);
                tone(sx - 1, sy, 2);
                tone(sx, sy + 1, 2);
                tone(sx, sy - 1, 2);
            }
        }
        if (far) {
            light();
            return;
        }
        double turn = time * 0.10;
        double moonAt = time * 0.11 + 0.6;
        double mx = px + r * 2.5 * Math.cos(moonAt);
        double my = py + r * 0.62 * Math.sin(moonAt) + r * 0.86 * Math.cos(moonAt) * Math.sin(TILT);
        if (Math.sin(moonAt) < 0) {
            moon(mx, my);
        }
        ring(false);
        globe(turn);
        ring(true);
        if (Math.sin(moonAt) >= 0) {
            moon(mx, my);
        }
        double size = r * 0.78;
        double left = Math.round(px - size * Mark.WIDE / Mark.TALL / 2);
        double foot = Math.round(py + size / 2);
        rim(left, foot, size, night);
        mark(left, foot, size, white, Light.blink(time) > 0.5 ? cursor : 0);
    }

    /** What is seen of all of it from far behind: a piece of the ring between two panes would look like a stain. */
    private void light() {
        for (int j = 0; j < tall; j++) {
            for (int i = 0; i < wide; i++) {
                double away = Math.hypot(i - px, (j - py) * 1.7) / r;
                tone(i, j, tones[j * wide + i] + 2.3 * Math.exp(-away * away * 0.42));
            }
        }
    }

    private void globe(double turn) {
        double sin = Math.sin(TILT);
        double cos = Math.cos(TILT);
        for (int j = (int) (py - r); j <= py + r; j++) {
            for (int i = (int) (px - r); i <= px + r; i++) {
                double nx = (i + 0.5 - px) / r;
                double ny = (j + 0.5 - py) / r;
                double flat = nx * nx + ny * ny;
                if (flat > 1) {
                    continue;
                }
                double nz = Math.sqrt(1 - flat);
                double ux = nx * cos + ny * sin;
                double uy = -nx * sin + ny * cos;
                double lat = Math.asin(Math.max(-1, Math.min(1, uy)));
                double lon = Math.atan2(ux, nz) + turn;
                double storm = Light.clouds(lon * 1.6 + 20, lat * 7 + 9);
                double bands = 0.5 + 0.5 * Math.sin(lat * 10 + (storm - 0.5) * 5);
                double lit = Math.max(0, nx * -0.52 + ny * -0.46 + nz * 0.72);
                // The shadow the ring throws on it.
                double across = uy / FLAT;
                double far = Math.sqrt(ux * ux + across * across * 0.6);
                double shade = uy < -0.02 && far > 1.08 && far < 1.5 ? 0.62 : 1;
                tone(i, j, 0.15 + Math.pow(lit, 0.85) * (2.05 + 1.25 * bands) * shade);
            }
        }
    }

    /** @param front the half that passes in front of the planet */
    private void ring(boolean front) {
        double sin = Math.sin(TILT);
        double cos = Math.cos(TILT);
        int reach = (int) (r * 2.25);
        for (int j = (int) py - reach; j <= py + reach; j++) {
            for (int i = (int) px - reach; i <= px + reach; i++) {
                double dx = (i + 0.5 - px) / r;
                double dy = (j + 0.5 - py) / r;
                double ux = dx * cos + dy * sin;
                double uy = -dx * sin + dy * cos;
                if (uy >= 0 != front) {
                    continue;
                }
                double far = Math.hypot(ux, uy / FLAT);
                if (far < 1.34 || far > 2.16 || far > 1.80 && far < 1.87) {
                    continue;
                }
                double grooves = 0.5 + 0.5 * Math.sin(far * 41) * Math.sin(far * 17 + 1);
                double tone = far > 1.87 ? 1.7 + 0.9 * grooves : 2.6 + 1.5 * grooves;
                // Behind the planet, away from the light, it is in its shadow.
                if (!front && ux > -0.15 && ux < 1.25 && Math.hypot(dx - 0.35, dy - 0.3) < 1.02) {
                    tone = 0.5;
                }
                tone(i, j, tone);
            }
        }
    }

    private void moon(double x, double y) {
        double size = Math.max(3, r * 0.15);
        for (int j = (int) (y - size); j <= y + size; j++) {
            for (int i = (int) (x - size); i <= x + size; i++) {
                double nx = (i + 0.5 - x) / size;
                double ny = (j + 0.5 - y) / size;
                double flat = nx * nx + ny * ny;
                if (flat <= 1) {
                    tone(i, j, 0.4 + 4.4 * Math.max(0, nx * -0.52 + ny * -0.46 + Math.sqrt(1 - flat) * 0.72));
                }
            }
        }
    }
}
