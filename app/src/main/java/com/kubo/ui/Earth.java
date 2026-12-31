package com.kubo.ui;

import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Globe;

import javafx.scene.paint.Color;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The Earth, seen from far away and turning: its lands, its coasts, the lines of a globe. It stands for the internet
 * in the drawings that say where people come from.
 */
public final class Earth {

    /** Seen a little from above: the lands people live on are there. */
    private static final double TILT = Math.toRadians(20);
    /** Degrees a second: once round in seventy seconds. */
    private static final double SPEED = 360.0 / 70;
    /** What faces us when the clock starts. */
    private static final double FIRST = 12;
    private static final double RIM_STEP = Math.toRadians(6);

    /** Each land as points on a ball of size one, three numbers a point, its inside on the left. */
    private static final List<double[]> LANDS = read();

    private Earth() {
    }

    /**
     * What is seen of one land.
     *
     * @param faces  what to fill, closed, along the edge of the ball where the land goes on behind it
     * @param coasts what to draw a line along: only its real coast
     */
    record Seen(List<double[][]> faces, List<double[][]> coasts) {
    }

    /** The lands in sight as they are to be filled, on a ball of size one with the north up. */
    public static List<double[][]> faces(double t) {
        double longitude = FIRST - t * SPEED % 360;
        return LANDS.stream().flatMap(ring -> seen(ring, longitude).faces().stream()).toList();
    }

    /** The same for something else that lies on it, such as the ice around a pole: its edge, its inside on the left. */
    public static List<double[][]> faces(double t, double[] ring) {
        return seen(ring, FIRST - t * SPEED % 360).faces();
    }

    /** @param t seconds, for how far it has turned */
    public static void draw(Brush gc, double x, double y, double r, double t, Color colour) {
        if (gc.dressed() && Globe.draw(gc, x, y, r, t, gc.its(colour))) {
            return;
        }
        gc.setLineDashes();
        gc.setFill(Flow.WELL);
        gc.fillOval(x - r, y - r, r * 2, r * 2);
        gc.setFill(colour.deriveColor(0, 1, 1, 0.06));
        gc.fillOval(x - r, y - r, r * 2, r * 2);
        // The Earth turns towards the east: what faces us comes from further and further west.
        double longitude = FIRST - t * SPEED % 360;
        gc.setLineWidth(1);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.16));
        for (double[][] line : lines(longitude)) {
            stroke(gc, line, x, y, r);
        }
        Color land = colour.deriveColor(0, 1, 1, 0.34);
        Color coast = colour.interpolate(Color.WHITE, 0.25);
        for (double[] ring : LANDS) {
            Seen seen = seen(ring, longitude);
            gc.setFill(land);
            for (double[][] face : seen.faces()) {
                double[][] at = placed(face, x, y, r);
                gc.fillPolygon(at[0], at[1], at[0].length);
            }
            gc.setStroke(coast);
            gc.setLineWidth(0.9);
            for (double[][] line : seen.coasts()) {
                stroke(gc, line, x, y, r);
            }
        }
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeOval(x - r, y - r, r * 2, r * 2);
    }

    private static void stroke(Brush gc, double[][] line, double x, double y, double r) {
        double[][] at = placed(line, x, y, r);
        gc.strokePolyline(at[0], at[1], at[0].length);
    }

    /** From a ball of size one with the north up, to where it is drawn. */
    private static double[][] placed(double[][] line, double x, double y, double r) {
        int n = line[0].length;
        double[][] at = new double[2][n];
        for (int i = 0; i < n; i++) {
            at[0][i] = x + line[0][i] * r;
            at[1][i] = y - line[1][i] * r;
        }
        return at;
    }

    static List<double[]> lands() {
        return LANDS;
    }

    /** One land as seen with this longitude in front. */
    static Seen seen(double[] ring, double longitude) {
        double[] p = turned(ring, longitude);
        int n = p.length / 3;
        int start = -1;
        boolean any = false;
        for (int i = 0; i < n; i++) {
            any |= p[i * 3 + 2] >= 0;
            if (p[i * 3 + 2] < 0 && p[(i + 1) % n * 3 + 2] >= 0) {
                start = i;
            }
        }
        if (!any) {
            return new Seen(List.of(), List.of());
        }
        if (start < 0) {
            double[][] whole = new double[2][n + 1];
            for (int i = 0; i <= n; i++) {
                whole[0][i] = p[i % n * 3];
                whole[1][i] = p[i % n * 3 + 1];
            }
            return new Seen(List.<double[][]>of(whole), List.<double[][]>of(whole));
        }
        // Each stretch of coast in sight, from where it comes over the edge to where it goes behind it.
        List<double[][]> coasts = new ArrayList<>();
        List<double[]> run = new ArrayList<>();
        for (int k = 0; k < n; k++) {
            int i = (start + k) % n;
            int j = (i + 1) % n;
            boolean from = p[i * 3 + 2] >= 0;
            boolean to = p[j * 3 + 2] >= 0;
            if (from != to) {
                run.add(edge(p, i, j));
            }
            if (to) {
                run.add(new double[]{p[j * 3], p[j * 3 + 1]});
            } else if (from) {
                coasts.add(columns(run));
                run.clear();
            }
        }
        return new Seen(faces(coasts), coasts);
    }

    /**
     * Closes what is in sight along the edge of the ball. The inside is on the left of the coast, so from where a
     * coast goes behind, the edge is followed leftwards to the next place where one comes back.
     */
    private static List<double[][]> faces(List<double[][]> coasts) {
        List<double[][]> faces = new ArrayList<>();
        boolean[] used = new boolean[coasts.size()];
        for (int first = 0; first < used.length; first++) {
            if (used[first]) {
                continue;
            }
            List<double[]> face = new ArrayList<>();
            int at = first;
            do {
                used[at] = true;
                double[][] coast = coasts.get(at);
                int last = coast[0].length - 1;
                for (int i = 0; i <= last; i++) {
                    face.add(new double[]{coast[0][i], coast[1][i]});
                }
                double out = Math.atan2(coast[1][last], coast[0][last]);
                int next = first;
                double least = Double.MAX_VALUE;
                for (int i = 0; i < used.length; i++) {
                    if (used[i] && i != first) {
                        continue;
                    }
                    double way = Math.atan2(coasts.get(i)[1][0], coasts.get(i)[0][0]) - out;
                    way = way < 0 ? way + Math.PI * 2 : way;
                    // A thin island on the very edge can leave a hair before it came: that is no way round.
                    way = way > Math.PI * 2 - 0.05 ? 0 : way;
                    if (way < least) {
                        least = way;
                        next = i;
                    }
                }
                for (double angle = RIM_STEP; angle < least; angle += RIM_STEP) {
                    face.add(new double[]{Math.cos(out + angle), Math.sin(out + angle)});
                }
                at = next;
            } while (at != first);
            faces.add(columns(face));
        }
        return faces;
    }

    /** Where the way from one point to the next crosses the edge of the ball. */
    private static double[] edge(double[] p, int i, int j) {
        double a = p[i * 3 + 2];
        double b = p[j * 3 + 2];
        double k = a / (a - b);
        double x = p[i * 3] + (p[j * 3] - p[i * 3]) * k;
        double y = p[i * 3 + 1] + (p[j * 3 + 1] - p[i * 3 + 1]) * k;
        double far = Math.max(1e-9, Math.hypot(x, y));
        return new double[]{x / far, y / far};
    }

    private static double[][] columns(List<double[]> points) {
        double[][] line = new double[2][points.size()];
        for (int i = 0; i < points.size(); i++) {
            line[0][i] = points.get(i)[0];
            line[1][i] = points.get(i)[1];
        }
        return line;
    }

    /** The points with this longitude brought in front, then the ball leaned towards us. */
    private static double[] turned(double[] ring, double longitude) {
        double cos = Math.cos(Math.toRadians(longitude));
        double sin = Math.sin(Math.toRadians(longitude));
        double up = Math.cos(TILT);
        double lean = Math.sin(TILT);
        double[] p = new double[ring.length];
        for (int i = 0; i < ring.length; i += 3) {
            double east = ring[i + 1] * cos - ring[i] * sin;
            double near = ring[i] * cos + ring[i + 1] * sin;
            p[i] = east;
            p[i + 1] = ring[i + 2] * up - near * lean;
            p[i + 2] = ring[i + 2] * lean + near * up;
        }
        return p;
    }

    /** The lines of a globe, one every thirty degrees both ways, the part of each in sight. */
    private static List<double[][]> lines(double longitude) {
        List<double[][]> lines = new ArrayList<>();
        for (int of = 0; of < 180; of += 30) {
            double[] ring = new double[61 * 3];
            for (int i = 0; i <= 60; i++) {
                double[] at = point(i <= 30 ? of : of + 180, i <= 30 ? 90 - i * 6 : i * 6 - 270);
                System.arraycopy(at, 0, ring, i * 3, 3);
            }
            sight(turned(ring, longitude), lines);
        }
        for (int of = -60; of <= 60; of += 30) {
            double[] ring = new double[61 * 3];
            for (int i = 0; i <= 60; i++) {
                System.arraycopy(point(i * 6, of), 0, ring, i * 3, 3);
            }
            sight(turned(ring, longitude), lines);
        }
        return lines;
    }

    private static void sight(double[] p, List<double[][]> into) {
        List<double[]> run = new ArrayList<>();
        for (int i = 0; i < p.length / 3; i++) {
            if (p[i * 3 + 2] >= 0) {
                run.add(new double[]{p[i * 3], p[i * 3 + 1]});
            } else {
                if (run.size() > 1) {
                    into.add(columns(run));
                }
                run.clear();
            }
        }
        if (run.size() > 1) {
            into.add(columns(run));
        }
    }

    private static double[] point(double longitude, double latitude) {
        double flat = Math.cos(Math.toRadians(latitude));
        return new double[]{flat * Math.cos(Math.toRadians(longitude)), flat * Math.sin(Math.toRadians(longitude)),
                Math.sin(Math.toRadians(latitude))};
    }

    private static List<double[]> read() {
        List<double[]> lands = new ArrayList<>();
        try (InputStream in = Earth.class.getResourceAsStream("earth.txt");
             BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.US_ASCII))) {
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (line.startsWith("#") || line.isBlank()) {
                    continue;
                }
                String[] points = line.split(" ");
                double[] ring = new double[points.length * 3];
                for (int i = 0; i < points.length; i++) {
                    int comma = points[i].indexOf(',');
                    System.arraycopy(point(Integer.parseInt(points[i].substring(0, comma)),
                            Integer.parseInt(points[i].substring(comma + 1))), 0, ring, i * 3, 3);
                }
                lands.add(ring);
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        return List.copyOf(lands);
    }
}
