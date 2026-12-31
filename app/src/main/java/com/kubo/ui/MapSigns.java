package com.kubo.ui;

import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Dress;
import com.kubo.ui.look.Style.Frame;

import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.util.List;
import java.util.Set;

/**
 * What the maps are drawn with: the signs that say where people come from, the frame of a server, the sockets lines
 * are plugged into. The map of a server's network and the map of the servers show the same thing the same way.
 */
public final class MapSigns {

    public static final Color DIM = Color.web("#c3c3d2");
    public static final Color MUTED = Color.web("#6b6b80");
    public static final Color ALERT = Color.web("#ff2d55");
    public static final Color AMBER = Color.web("#ffb347");
    public static final Color CYAN = Color.web("#35e8ff");
    public static final Color VIOLET = Color.web("#9a6bff");
    public static final Color SAPPHIRE = Color.web("#5b8cff");
    public static final Color GREEN = Color.web("#35e0a1");
    /** What stays in the house: neither an alarm nor a wall. */
    public static final Color HOUSE = Color.web("#dfe6ff");
    /** The internet. */
    public static final Color MAGENTA = Color.web("#ff3fd8");

    public static final double SOCKET = 46;
    public static final double ROUTER_WIDE = 62;
    public static final double ROUTER_TALL = 28;
    public static final double SIGN_WIDE = 58;
    public static final double SIGN_TALL = 26;
    /** One line of words under a sign. */
    public static final double WORDS = 14;
    /** What the two lines of words under the Earth take. */
    public static final double UNDER = 10 + 2 * WORDS + 4;
    /** What is left of the rest while one thing is looked at. */
    public static final double FAR = 0.34;

    private MapSigns() {
    }

    /**
     * How far along one of several things is, when they follow each other: the first starts at {@code from}, the last
     * is there at {@code to}, whatever their number, so nothing is left half drawn.
     */
    public static double share(double done, double from, double to, int index, int count, double length) {
        double start = from + (to - from - length) * (count <= 1 ? 0 : index / (count - 1.0));
        double k = Math.max(0, Math.min(1, (done - start) / length));
        return done >= to ? 1 : k * k * (3 - 2 * k);
    }

    // Lines

    public static void strand(Brush gc, Flow.Strand strand, Color colour, boolean lit, boolean goes, double t,
                              double offset) {
        Flow.fibre(gc, strand, colour, goes, t, offset);
        if (lit) {
            gc.setStroke(colour);
            gc.setLineWidth(1.3);
            strand.stroke(gc);
        }
    }

    /** A line nothing goes through. */
    public static void dashed(Brush gc, Flow.Strand strand, Color colour, boolean lit) {
        gc.setStroke(faded(colour, lit ? 0.9 : 0.42));
        gc.setLineWidth(1);
        gc.setLineDashes(3, 5);
        strand.stroke(gc);
        gc.setLineDashes();
    }

    // Where people come from

    /** A name and what is said under it, all in the middle. */
    public static void words(Brush gc, double x, double y, String name, Color colour, List<String> under,
                             double shown) {
        gc.setGlobalAlpha(shown);
        ClickMap.write(gc, name, x - Flow.width(name, ClickMap.HEADING) / 2, y, colour, ClickMap.HEADING);
        for (int i = 0; i < under.size(); i++) {
            ClickMap.write(gc, under.get(i), x - Flow.width(under.get(i), Flow.SMALL) / 2, y + (i + 1) * WORDS + 1,
                    Flow.MUTED, Flow.SMALL);
        }
        gc.setGlobalAlpha(1);
    }

    /** The box a house goes through. */
    public static void router(Brush gc, double x, double y, boolean on, boolean hot) {
        double wide = ROUTER_WIDE;
        double tall = ROUTER_TALL;
        gc.setStroke(HOUSE);
        gc.setLineWidth(1.2);
        for (int side : new int[]{-1, 1}) {
            gc.strokeLine(x + side * wide * 0.3, y - tall / 2, x + side * wide * 0.42, y - tall / 2 - 13);
        }
        frame(gc, x - wide / 2, y - tall / 2, wide, tall, 7, HOUSE, on, hot);
        for (int i = 0; i < 4; i++) {
            gc.setFill(i == 0 ? GREEN : faded(HOUSE, 0.45));
            gc.fillOval(x - wide / 2 + 10 + i * 8, y - 1.75, 3.5, 3.5);
        }
        gc.setStroke(faded(HOUSE, 0.45));
        gc.strokeLine(x + wide / 2 - 16, y + 0.5, x + wide / 2 - 8, y + 0.5);
    }

    /** A network laid over the internet for its members only: they are joined to each other. */
    public static void members(Brush gc, double x, double y, boolean on, boolean hot) {
        double wide = SIGN_WIDE;
        double tall = SIGN_TALL;
        frame(gc, x - wide / 2, y - tall / 2, wide, tall, tall, SAPPHIRE, on, hot);
        double[][] points = {{x - wide * 0.24, y}, {x, y - tall * 0.24}, {x, y + tall * 0.24}, {x + wide * 0.24, y}};
        gc.setStroke(faded(SAPPHIRE, 0.7));
        gc.setLineWidth(0.9);
        for (int a = 0; a < points.length; a++) {
            for (int b = a + 1; b < points.length; b++) {
                gc.strokeLine(points[a][0], points[a][1], points[b][0], points[b][1]);
            }
        }
        for (double[] point : points) {
            gc.setFill(Flow.WELL);
            gc.fillOval(point[0] - 2.5, point[1] - 2.5, 5, 5);
            gc.setStroke(SAPPHIRE);
            gc.strokeOval(point[0] - 2.5, point[1] - 2.5, 5, 5);
        }
    }

    /** The same sign, small enough for a line of words: those of a private network are joined to each other. */
    public static void mesh(Brush gc, double x, double y, double wide, boolean on, boolean hot) {
        double tall = wide * 0.6;
        frame(gc, x - wide / 2, y - tall / 2, wide, tall, tall, SAPPHIRE, on, hot);
        double[] xs = {x - wide * 0.24, x, x + wide * 0.24};
        double[] ys = {y + tall * 0.16, y - tall * 0.2, y + tall * 0.16};
        gc.setStroke(faded(SAPPHIRE, 0.7));
        gc.setLineWidth(0.9);
        gc.strokePolygon(xs, ys, 3);
        gc.setFill(SAPPHIRE);
        for (int i = 0; i < xs.length; i++) {
            gc.fillOval(xs[i] - 1.8, ys[i] - 1.8, 3.6, 3.6);
        }
    }

    public static void frame(Brush gc, double x, double y, double wide, double tall, double round,
                             Color colour, boolean on, boolean hot) {
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x, y, wide, tall, round, round);
        gc.setFill(faded(colour, on ? 0.24 : hot ? 0.16 : 0.07));
        gc.fillRoundRect(x, y, wide, tall, round, round);
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeRoundRect(x + 0.5, y + 0.5, wide - 1, tall - 1, round, round);
    }

    // The firewall

    /** The firewall: ticked while it holds, crossed when it is off, with a question when nobody could tell. */
    public static void shield(Brush gc, double x, double y, double wide, double tall, Color colour,
                              boolean enforcing, boolean known) {
        if (gc.dressed() && gc.style().frame() == Frame.LETTERS) {
            String said = enforcing ? "ok" : known ? "xx" : "??";
            List<String> lines = List.of(".-''-.", "| " + said + " |", "\\    /", " '..' ");
            Font font = FineSigns.bold(Math.max(9, (wide + 4) / 6 / 0.55));
            // The lines that go through it stop behind it here too.
            outline(gc, x, y - tall / 2, wide + 2, tall);
            gc.setFill(Flow.WELL);
            gc.fill();
            for (int i = 0; i < lines.size(); i++) {
                String line = lines.get(i);
                ClickMap.write(gc, line, x - Flow.width(line, font) / 2, y - tall / 2 + (i + 0.5) * tall / lines.size(), colour, font);
            }
            return;
        }
        outline(gc, x, y - tall / 2, wide, tall);
        gc.setFill(Flow.WELL);
        gc.fill();
        gc.setFill(faded(colour, 0.1));
        gc.fill();
        gc.setStroke(colour);
        gc.setLineWidth(1.5);
        if (!enforcing) {
            gc.setLineDashes(known ? new double[]{5, 4} : new double[]{2, 4});
        }
        gc.stroke();
        gc.setLineDashes();
        gc.setLineWidth(2);
        gc.setLineCap(StrokeLineCap.ROUND);
        if (enforcing) {
            gc.strokePolyline(new double[]{x - wide * 0.17, x - wide * 0.04, x + wide * 0.19},
                    new double[]{y, y + tall * 0.11, y - tall * 0.13}, 3);
        } else if (known) {
            gc.strokeLine(x - wide * 0.15, y - tall * 0.13, x + wide * 0.15, y + tall * 0.12);
            gc.strokeLine(x - wide * 0.15, y + tall * 0.12, x + wide * 0.15, y - tall * 0.13);
        } else {
            ClickMap.write(gc, "?", x - Flow.width("?", ClickMap.BIG) / 2, y - 1, colour, ClickMap.BIG);
        }
        gc.setLineCap(StrokeLineCap.BUTT);
        Dress.liesOnShield(gc, x, y - tall / 2, wide, tall);
    }

    /** The outline of a shield: a flat top with rounded shoulders, coming to a point. */
    private static void outline(Brush gc, double x, double top, double w, double h) {
        gc.beginPath();
        gc.moveTo(x, top);
        gc.quadraticCurveTo(x + w * 0.26, top + h * 0.09, x + w / 2, top + h * 0.12);
        gc.lineTo(x + w / 2, top + h * 0.48);
        gc.bezierCurveTo(x + w / 2, top + h * 0.78, x + w * 0.22, top + h * 0.92, x, top + h);
        gc.bezierCurveTo(x - w * 0.22, top + h * 0.92, x - w / 2, top + h * 0.78, x - w / 2, top + h * 0.48);
        gc.lineTo(x - w / 2, top + h * 0.12);
        gc.quadraticCurveTo(x - w * 0.26, top + h * 0.09, x, top);
        gc.closePath();
    }

    // A server

    /** The cabinet a server is: its frame, and the well it is cut in. */
    public static void cabinet(Brush gc, double x, double y, double wide, double tall, Color colour,
                               double fill, double edge) {
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x, y, wide, tall, 8, 8);
        gc.setFill(faded(colour, fill));
        gc.fillRoundRect(x, y, wide, tall, 8, 8);
        gc.setStroke(faded(colour, edge));
        gc.setLineWidth(1.2);
        gc.strokeRoundRect(x + 0.5, y + 0.5, wide - 1, tall - 1, 8, 8);
    }

    /** Words on the edge of a frame, which stops for them. */
    public static void onEdge(Brush gc, String words, double x, double y, Color colour, Font font) {
        gc.setFill(Flow.WELL);
        gc.fillRect(x - 6, y - 7, Flow.width(words, font) + 12, 14);
        ClickMap.write(gc, words, x, y, colour, font);
    }

    /** The same in a card, where the ground is not the well of a map: only the edge itself goes under the words. */
    public static void titled(Brush gc, String words, double x, double y, Color colour, Font font) {
        gap(gc, x - 6, y, Flow.width(words, font) + 12);
        ClickMap.write(gc, words, x, y, colour, font);
    }

    /** Where the edge of a frame stops, for something to stand on it. */
    public static void gap(Brush gc, double x, double y, double wide) {
        gc.setFill(Flow.WELL);
        gc.fillRect(x, y - 1, wide, 3);
    }

    /**
     * What a house has between the internet and its router: the port somebody came by, or that nobody can tell.
     *
     * @param seen the ports the router was seen letting people through to
     */
    public static void down(Brush gc, double x, double from, double to, Set<Integer> seen, double done,
                            double t) {
        boolean came = !seen.isEmpty();
        Flow.Strand down = Flow.Strand.line(x, from, x, to);
        if (came) {
            Flow.fibre(gc, down.upTo(done), MAGENTA, done >= 1, t, 0);
        } else {
            dashed(gc, down.upTo(done), Flow.MUTED, true);
        }
        gc.setGlobalAlpha(done);
        double middle = Math.round((from + to) / 2);
        if (came) {
            List<String> ports = seen.stream().map(port -> ":" + port).toList();
            List<String> said = ports.size() < 3 ? ports : List.of(ports.get(0), "+" + (ports.size() - 1));
            // Over the aerials of the router.
            double first = said.size() == 1 ? middle : middle - 6 - WORDS / 2;
            for (int i = 0; i < said.size(); i++) {
                ClickMap.write(gc, said.get(i), x + 9, first + i * WORDS, MAGENTA.interpolate(Flow.TEXT, 0.4),
                        ClickMap.HEADING);
            }
        } else {
            gc.setFill(Flow.WELL);
            gc.fillOval(x - 9.5, middle - 9.5, 19, 19);
            gc.setStroke(Flow.MUTED);
            gc.setLineWidth(1);
            gc.strokeOval(x - 9.5, middle - 9.5, 19, 19);
            ClickMap.write(gc, "?", x - Flow.width("?", ClickMap.HEADING) / 2, middle, Flow.MUTED, ClickMap.HEADING);
        }
        gc.setGlobalAlpha(1);
    }

    /** A port: half outside the wall, where its line is plugged in, half inside. */
    public static void socket(Brush gc, String number, double x, double y, Color colour, boolean on,
                              boolean hot) {
        double wide = SOCKET;
        gc.setFill(faded(colour, on ? 0.36 : hot ? 0.22 : 0.1));
        gc.fillRoundRect(x - wide / 2, y - 9.5, wide, 19, 6, 6);
        gc.setStroke(colour);
        gc.setLineWidth(on ? 1.6 : 1.1);
        gc.strokeRoundRect(x - wide / 2 + 0.5, y - 9, wide - 1, 18, 6, 6);
        ClickMap.write(gc, number, x - Flow.width(number, ClickMap.HEADING) / 2, y + 0.5, on ? Flow.TEXT : colour,
                ClickMap.HEADING);
    }

    /**
     * A port with a lock on it: the port is the lock's body.
     *
     * @param known false when what the lock takes was not read
     */
    public static void lock(Brush gc, String number, double x, double y, Color colour, boolean known) {
        double shackle = 10;
        double low = y - 9;
        double high = low - 5;
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x - shackle, high - shackle, 2 * shackle, shackle + 12, 2 * shackle, 2 * shackle);
        gc.setStroke(colour);
        gc.setLineWidth(2.4);
        gc.beginPath();
        gc.moveTo(x - shackle, low);
        gc.lineTo(x - shackle, high);
        gc.arc(x, high, shackle, shackle, 180, -180);
        gc.lineTo(x + shackle, low);
        gc.stroke();
        socketWell(gc, x, y);
        gc.setFill(faded(colour, 0.14));
        gc.fillRoundRect(x - SOCKET / 2, y - 9.5, SOCKET, 19, 6, 6);
        gc.setStroke(colour);
        gc.setLineWidth(1.4);
        if (!known) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(x - SOCKET / 2 + 0.5, y - 9, SOCKET - 1, 18, 6, 6);
        gc.setLineDashes();
        ClickMap.write(gc, number, x - Flow.width(number, ClickMap.HEADING) / 2, y + 0.5, colour, ClickMap.HEADING);
    }

    /** What a socket stands on, for the wall and the line behind it not to show through. */
    public static void socketWell(Brush gc, double x, double y) {
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x - SOCKET / 2, y - 9.5, SOCKET, 19, 6, 6);
    }

    /** Where a tunnel or a private network opens into the server: a pipe, not a port. */
    public static void mouth(Brush gc, double x, double y, Color colour, boolean lit) {
        gc.setFill(Flow.WELL);
        gc.fillOval(x - 6.5, y - 6.5, 13, 13);
        gc.setFill(faded(colour, lit ? 0.4 : 0.14));
        gc.fillOval(x - 6.5, y - 6.5, 13, 13);
        gc.setStroke(colour);
        gc.setLineWidth(1.3);
        gc.strokeOval(x - 6.5, y - 6.5, 13, 13);
        gc.setFill(colour);
        gc.fillOval(x - 2, y - 2, 4, 4);
    }

    /** What comes out of a pipe, or through a port, hangs from it. */
    public static void branch(Brush gc, double x, double from, double y, Color colour) {
        ClickMap.line(gc, x, from, x, y, faded(colour, 0.45));
        ClickMap.line(gc, x, y, x + 10, y, faded(colour, 0.45));
    }

    /** How wide the chip of a port is. */
    public static double chip(int port) {
        return chip(String.valueOf(port));
    }

    public static double chip(String port) {
        return Math.max(26, Flow.width(port, Flow.SMALL) + 12);
    }

    /** A port inside the server, beside the program that answers on it: nothing comes to it from outside. */
    public static void chip(Brush gc, String port, double left, double y, double wide, Color colour,
                            boolean on, boolean hot) {
        gc.setFill(faded(colour, on ? 0.34 : hot ? 0.2 : 0.07));
        gc.fillRoundRect(left, y - 8, wide, 16, 5, 5);
        gc.setStroke(faded(colour, on || hot ? 1 : 0.55));
        gc.setLineWidth(1);
        gc.strokeRoundRect(left + 0.5, y - 7.5, wide - 1, 15, 5, 5);
        ClickMap.write(gc, port, left + (wide - Flow.width(port, Flow.SMALL)) / 2, y, on ? Flow.TEXT : colour,
                Flow.SMALL);
    }

    /** How tall a port of the network map is. */
    public static final double PORT = 19;

    /** How wide it is. */
    public static double port(String number) {
        return Math.max(36, Flow.width(number, ClickMap.HEADING) + 13);
    }

    /**
     * A port of the network map, or many that follow each other: nothing behind it shows through.
     *
     * @param quiet whether it is on nobody's way
     */
    public static void port(Brush gc, String number, double left, double y, double wide, Color colour,
                            boolean quiet, boolean on, boolean hot) {
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(left, y - PORT / 2, wide, PORT, 6, 6);
        Color ink = Dress.picked(gc, left, y - PORT / 2, wide, PORT, on, hot);
        if (ink != null) {
            gc.write(number, left + (wide - Flow.width(number, ClickMap.HEADING)) / 2, y + 0.5, ink, ClickMap.HEADING);
            return;
        }
        gc.setFill(faded(colour, on ? 0.36 : hot ? 0.22 : quiet ? 0.05 : 0.11));
        gc.fillRoundRect(left, y - PORT / 2, wide, PORT, 6, 6);
        gc.setStroke(faded(colour, on || hot || !quiet ? 1 : 0.6));
        gc.setLineWidth(on ? 1.6 : 1.1);
        gc.strokeRoundRect(left + 0.5, y - PORT / 2 + 0.5, wide - 1, PORT - 1, 6, 6);
        ClickMap.write(gc, number, left + (wide - Flow.width(number, ClickMap.HEADING)) / 2, y + 0.5, on ? Flow.TEXT
                : quiet && !hot ? colour.interpolate(Flow.WELL, 0.2) : colour, ClickMap.HEADING);
        if (!quiet || on || hot) {
            Dress.lies(gc, left, y - PORT / 2, wide);
        }
    }

    // Who calls whom

    /** Where a call arrives: its tip is on what answers, {@code way} is 1 to the right and -1 to the left. */
    public static void arrow(Brush gc, double x, double y, int way, Color colour) {
        gc.setFill(colour);
        gc.fillPolygon(new double[]{x, x - way * 6.5, x - way * 6.5}, new double[]{y, y - 3.6, y + 3.6}, 3);
    }

    /** Where the calls of a program start. */
    public static void start(Brush gc, double x, double y, Color colour) {
        gc.setFill(Flow.WELL);
        gc.fillOval(x - 3.5, y - 3.5, 7, 7);
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokeOval(x - 3, y - 3, 6, 6);
    }

    // Where this computer is

    /** A server: units in a frame, one light on each. */
    public static void rack(Brush gc, double x, double y, double wide, double tall, Color colour, boolean lit, boolean dashed) {
        double top = Math.round(y - tall / 2);
        if (dashed) {
            gc.setLineDashes(3, 3);
        }
        FineSigns.box(gc, x, top, wide, tall, colour, lit ? 0.2 : 0.07, faded(colour, dashed ? 0.7 : 1), 1.2);
        int units = Math.max(2, (int) Math.floor((tall - 6) / 7));
        double pitch = (tall - 6) / units;
        for (int i = 0; i < units; i++) {
            double middle = top + 3 + (i + 0.5) * pitch;
            gc.setFill(faded(colour, 0.95));
            gc.fillRect(x + 6, middle - 1.25, 2.5, 2.5);
            gc.setFill(faded(colour, 0.4));
            gc.fillRect(x + 12, middle - 0.75, wide - 18, 1.5);
        }
        gc.setLineDashes();
    }

    /** How tall the computer is for its width. */
    public static double laptopTall(double wide) {
        return wide * 0.62;
    }

    /** This computer, in lines: its screen, where Kubo runs, and its keyboard seen from the side. */
    public static void laptop(Brush gc, double x, double y, double wide, boolean on, boolean hot) {
        double tall = laptopTall(wide);
        double screen = wide * 0.76;
        double top = y - tall / 2;
        double base = top + tall - 6;
        frame(gc, x - screen / 2, top, screen, base - top + 2, 7, HOUSE, on, hot);
        gc.setStroke(faded(HOUSE, 0.28));
        gc.setLineWidth(1);
        gc.strokeRoundRect(x - screen / 2 + 4.5, top + 4.5, screen - 9, base - top - 7, 3, 3);
        gc.setFill(Flow.WELL);
        gc.fillRoundRect(x - wide / 2, base, wide, 6, 6, 6);
        gc.setFill(faded(HOUSE, 0.16));
        gc.fillRoundRect(x - wide / 2, base, wide, 6, 6, 6);
        gc.setStroke(HOUSE);
        gc.setLineWidth(1.2);
        gc.strokeRoundRect(x - wide / 2 + 0.5, base + 0.5, wide - 1, 5, 5, 5);
        gc.setLineWidth(1);
        gc.strokeLine(x - wide * 0.09, base + 2.5, x + wide * 0.09, base + 2.5);
        double font = Math.max(10, wide * 0.17);
        Font prompt = Font.font("Consolas", FontWeight.BOLD, font);
        double left = x - screen / 2 + screen * 0.17;
        double line = top + (base - top) * 0.44;
        double k = ClickMap.write(gc, "k", left, line, MAGENTA, prompt);
        ClickMap.write(gc, "_", left + k, line, Flow.TEXT, prompt);
    }

    /** The network of the machines inside this computer: a switch nobody can touch. */
    public static void inside(Brush gc, double x, double y, boolean on, boolean hot) {
        double wide = SIGN_WIDE;
        double tall = 24;
        frame(gc, x - wide / 2, y - tall / 2, wide, tall, 5, VIOLET, on, hot);
        for (int i = 0; i < 4; i++) {
            double left = x - wide / 2 + 9 + i * 10.6;
            gc.setStroke(faded(VIOLET, 0.8));
            gc.setLineWidth(1);
            gc.strokePolyline(new double[]{left + 0.5, left + 0.5, left + 2.5, left + 2.5, left + 5.5, left + 5.5,
                    left + 7.5, left + 7.5, left + 0.5}, new double[]{y + 4.5, y - 1.5, y - 1.5, y - 4.5, y - 4.5,
                    y - 1.5, y - 1.5, y + 4.5, y + 4.5}, 9);
        }
    }

    /** A private network this computer is not on, or an address nobody could tell. */
    public static void apart(Brush gc, double x, double y, boolean known, boolean on, boolean hot) {
        double round = 13;
        gc.setFill(Flow.WELL);
        gc.fillOval(x - round, y - round, round * 2, round * 2);
        gc.setFill(faded(Flow.MUTED, on ? 0.24 : hot ? 0.16 : 0.05));
        gc.fillOval(x - round, y - round, round * 2, round * 2);
        gc.setStroke(Flow.MUTED);
        gc.setLineWidth(1.2);
        gc.setLineDashes(3, 3);
        gc.strokeOval(x - round + 0.5, y - round + 0.5, round * 2 - 1, round * 2 - 1);
        gc.setLineDashes();
        if (known) {
            gc.setLineCap(StrokeLineCap.ROUND);
            gc.strokePolyline(new double[]{x - 5, x + 5, x + 1}, new double[]{y, y, y - 4}, 3);
            gc.strokeLine(x + 5, y, x + 1, y + 4);
            gc.setLineCap(StrokeLineCap.BUTT);
        } else {
            ClickMap.write(gc, "?", x - Flow.width("?", ClickMap.HEADING) / 2, y + 0.5, Flow.MUTED, ClickMap.HEADING);
        }
    }

    public static Color faded(Color colour, double opacity) {
        return colour.deriveColor(0, 1, 1, opacity);
    }
}
