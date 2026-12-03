package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.ConnectionSketch;
import com.kubo.model.network.Conversation;
import com.kubo.model.network.Naming;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The connections, drawn: who called this server on the left, the server in the middle with each program holding a
 * connection, the ports they answer on along its left edge and the ports they call along its right edge, and who
 * they called on the right. A call between two programs of the server stays inside it, from one to the other.
 *
 * <p>The dots on a line are its connections, up to four, travelling the way the call was made: into the server for
 * a caller, out of it for a call. Clicking an address, a program or a port filters the list under the drawing to it.
 */
final class ConnectionsMap extends Flow {

    private static final double ROW = 24;
    private static final double PORT_ROW = 22;
    private static final double TOP = 30;
    /** More ends than this on one side of one program, and the rest are counted. */
    private static final int MOST = 6;
    /** More programs than this and the quietest are counted rather than drawn. */
    private static final int MOST_PROGRAMS = 7;
    private static final double SPEED = 40;
    private static final Color EDGE = Color.web("#35e8ff");

    private record Hit(double x, double y, double w, double h, String value) {
        boolean contains(double px, double py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }
    }

    private ConnectionSketch sketch = ConnectionSketch.of(List.of());
    private int hiddenPrograms;
    private Set<String> banned = Set.of();
    private Consumer<String> onPick = value -> { };
    private final List<Hit> hits = new ArrayList<>();
    private double pointerX = -1;
    private double pointerY = -1;

    ConnectionsMap() {
        super(80);
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            setCursor(Cursor.DEFAULT);
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                onPick.accept(hit.value());
            }
        });
    }

    /** What a click on an address, a program or a port does: the list is filtered to it. */
    void setOnPick(Consumer<String> onPick) {
        this.onPick = onPick == null ? value -> { } : onPick;
    }

    void show(List<Conversation> conversations, Set<String> banned) {
        ConnectionSketch whole = ConnectionSketch.of(conversations);
        hiddenPrograms = Math.max(0, whole.programs().size() - MOST_PROGRAMS);
        if (hiddenPrograms > 0) {
            List<String> kept = whole.programs().subList(0, MOST_PROGRAMS);
            whole = new ConnectionSketch(kept,
                    whole.callers().stream().filter(party -> kept.contains(party.program())).toList(),
                    whole.called().stream().filter(party -> kept.contains(party.program())).toList(),
                    whole.locals().stream().filter(local -> kept.contains(local.from()) && kept.contains(local.to()))
                            .toList());
        }
        this.sketch = whole;
        this.banned = banned == null ? Set.of() : Set.copyOf(banned);
        double height = Math.ceil(lay(null, 720, 0));
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
        paint();
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.contains(x, y)) {
                return hit;
            }
        }
        return null;
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        lay(gc, w, t);
        Hit pointed = pointerX < 0 ? null : hitAt(pointerX, pointerY);
        if (pointed != null) {
            gc.setFill(Color.web("#d8d8e2", 0.05));
            gc.fillRoundRect(pointed.x(), pointed.y(), pointed.w(), pointed.h(), 6, 6);
        }
    }

    /**
     * Lays the drawing out and, with a pen, draws it; without one it only measures, and the height does not
     * depend on the width.
     *
     * @return where it ends
     */
    private double lay(GraphicsContext gc, double w, double t) {
        if (sketch.empty()) {
            if (gc != null) {
                text(gc, "—", 14, 20, QUIET);
            }
            return 40;
        }
        double side = Math.min(176, w * 0.24);
        double frameX = side + 84;
        double frameRight = w - side - 84;
        double boxX = frameX + 34;
        double boxRight = frameRight - 50;

        // One band per program, tall enough for its ports and for the ends on either side of it, which sit
        // centred on it: every line is short, and none crosses another program's.
        Map<String, Double> programY = new HashMap<>();
        Map<String, Double> inY = new HashMap<>();
        Map<String, Double> outY = new HashMap<>();
        List<Placed> placed = new ArrayList<>();
        double y = TOP;
        for (String program : sketch.programs()) {
            List<ConnectionSketch.Party> in = sketch.callers().stream()
                    .filter(party -> party.program().equals(program)).toList();
            List<ConnectionSketch.Party> out = sketch.called().stream()
                    .filter(party -> party.program().equals(program)).toList();
            List<ConnectionSketch.Party> inShown = in.size() > MOST ? in.subList(0, MOST) : in;
            List<ConnectionSketch.Party> outShown = out.size() > MOST ? out.subList(0, MOST) : out;
            List<Integer> inPorts = inShown.stream().map(ConnectionSketch.Party::port).distinct().toList();
            List<Integer> outPorts = outShown.stream().map(ConnectionSketch.Party::port).distinct().toList();
            int inRows = inShown.size() + (in.size() > inShown.size() ? 1 : 0);
            int outRows = outShown.size() + (out.size() > outShown.size() ? 1 : 0);
            double band = Math.max(Math.max(1, Math.max(inPorts.size(), outPorts.size())) * PORT_ROW,
                    Math.max(inRows, outRows) * ROW);
            double centre = y + band / 2;
            programY.put(program, centre);
            for (int k = 0; k < inPorts.size(); k++) {
                inY.put(program + "|" + inPorts.get(k), centre + (k - (inPorts.size() - 1) / 2.0) * PORT_ROW);
            }
            for (int k = 0; k < outPorts.size(); k++) {
                outY.put(program + "|" + outPorts.get(k), centre + (k - (outPorts.size() - 1) / 2.0) * PORT_ROW);
            }
            for (int k = 0; k < inRows; k++) {
                double rowY = centre + (k - (inRows - 1) / 2.0) * ROW;
                placed.add(k < inShown.size() ? new Placed(inShown.get(k), rowY, true, 0)
                        : new Placed(null, rowY, true, in.size() - inShown.size()));
            }
            for (int k = 0; k < outRows; k++) {
                double rowY = centre + (k - (outRows - 1) / 2.0) * ROW;
                placed.add(k < outShown.size() ? new Placed(outShown.get(k), rowY, false, 0)
                        : new Placed(null, rowY, false, out.size() - outShown.size()));
            }
            y += band + 12;
        }
        double bottom = y - 12;
        if (hiddenPrograms > 0) {
            bottom += ROW;
        }
        double frameTop = TOP - 16;
        double frameBottom = bottom + 8;
        if (gc == null) {
            return frameBottom + 10;
        }

        // The server.
        gc.setStroke(EDGE.deriveColor(0, 1, 1, 0.3));
        gc.setLineWidth(1);
        gc.strokeRoundRect(frameX + 0.5, frameTop + 0.5, frameRight - frameX, frameBottom - frameTop, 12, 12);
        String server = t("server");
        double serverW = server.length() * 6.4;
        gc.setFill(WELL);
        gc.fillRect(frameRight - 20 - serverW - 4, frameTop - 6, serverW + 8, 12);
        text(gc, server, frameRight - 20 - serverW, frameTop, EDGE.deriveColor(0, 1, 1, 0.7));
        text(gc, t("calls in"), 14, frameTop, QUIET);
        aligned(gc, t("calls out"), w - 14, frameTop, QUIET, TextAlignment.RIGHT);

        // The other ends, and their lines to the port they are on.
        int line = 0;
        for (Placed row : placed) {
            if (row.party() == null) {
                text(gc, t("+{0}", row.hidden()), row.in() ? 32 : w - side + 24, row.y(), QUIET);
                continue;
            }
            ConnectionSketch.Party party = row.party();
            line++;
            if (row.in()) {
                double tagY = inY.getOrDefault(party.program() + "|" + party.port(), row.y());
                boolean stopped = banned.contains(party.address());
                Color colour = stopped ? QUIET : callerColour(party);
                if (stopped) {
                    // Banned: its line stops where it starts.
                    gc.setStroke(QUIET.deriveColor(0, 1, 1, 0.5));
                    gc.setLineWidth(1);
                    gc.strokeLine(side + 4, row.y(), side + 22, row.y());
                    stop(gc, side + 28, row.y(), KuboCard.RED);
                } else {
                    curve(gc, side + 4, row.y(), frameX - 22, tagY, colour);
                    dots(gc, side + 4, row.y(), frameX - 22, tagY, party.count(), colour, t, line * 0.37);
                }
                party(gc, party, 14, row.y(), side - 10, colour, stopped);
            } else {
                double tagY = outY.getOrDefault(party.program() + "|" + party.port(), row.y());
                Color colour = calledColour(party);
                curve(gc, frameRight + 22, tagY, w - side - 4, row.y(), colour);
                dots(gc, frameRight + 22, tagY, w - side - 4, row.y(), party.count(), colour, t, line * 0.41);
                party(gc, party, w - side + 6, row.y(), side - 20, colour, false);
            }
        }

        // Inside: each program, joined to its ports, and the programs that call each other.
        for (String program : sketch.programs()) {
            double py = programY.get(program);
            for (Map.Entry<String, Double> port : inY.entrySet()) {
                if (port.getKey().startsWith(program + "|")) {
                    int number = Integer.parseInt(port.getKey().substring(program.length() + 1));
                    Color colour = portColour(sketch.callers(), program, number, true);
                    curve(gc, frameX + 22, port.getValue(), boxX, py, colour);
                    tag(gc, frameX, port.getValue(), number, colour);
                }
            }
            for (Map.Entry<String, Double> port : outY.entrySet()) {
                if (port.getKey().startsWith(program + "|")) {
                    int number = Integer.parseInt(port.getKey().substring(program.length() + 1));
                    Color colour = portColour(sketch.called(), program, number, false);
                    curve(gc, boxRight, py, frameRight - 22, port.getValue(), colour);
                    tag(gc, frameRight, port.getValue(), number, colour);
                }
            }
        }
        int arc = 0;
        for (ConnectionSketch.Local local : sketch.locals()) {
            Double from = programY.get(local.from());
            Double to = programY.get(local.to());
            if (from == null || to == null) {
                continue;
            }
            local(gc, boxRight, from, to, local, arc++, t);
        }
        for (String program : sketch.programs()) {
            double py = programY.get(program);
            String name = program.isEmpty() ? t("needs root") : program;
            gc.setFill(WELL);
            gc.fillRoundRect(boxX, py - 11, boxRight - boxX, 22, 8, 8);
            gc.setStroke(program.isEmpty() ? QUIET : KuboCard.LIGHT.deriveColor(0, 1, 1, 0.6));
            gc.setLineWidth(1);
            gc.strokeRoundRect(boxX + 0.5, py - 10.5, boxRight - boxX - 1, 21, 8, 8);
            String written = fit(name, boxRight - boxX - 16, 6.4);
            aligned(gc, written, (boxX + boxRight) / 2, py, program.isEmpty() ? QUIET : TEXT,
                    TextAlignment.CENTER);
            if (!program.isEmpty()) {
                hits.add(new Hit(boxX, py - 11, boxRight - boxX, 22, program));
            }
        }
        if (hiddenPrograms > 0) {
            aligned(gc, t("+{0} programs", hiddenPrograms), (boxX + boxRight) / 2, bottom - ROW / 2, QUIET,
                    TextAlignment.CENTER);
        }
        return frameBottom + 10;
    }

    /** One row on a side: an end and where it sits, or the count of the ends left out. */
    private record Placed(ConnectionSketch.Party party, double y, boolean in, int hidden) {
    }

    /** One other end: where it is, as a sign and its address, and how many connections. */
    private void party(GraphicsContext gc, ConnectionSketch.Party party, double x, double y, double room,
                       Color colour, boolean stopped) {
        Glyph.Kind sign = switch (party.where()) {
            case INTERNET -> Glyph.Kind.GLOBE;
            case DOCKER -> Glyph.Kind.BOX;
            case LOOPBACK, THIS_SERVER -> Glyph.Kind.SERVER;
            case PRIVATE -> Glyph.Kind.LINK;
        };
        sign(gc, sign, x, y - 6, 12, colour);
        // A container is best known by its network; anything else by its address.
        String name = party.where() == Naming.Place.DOCKER && !party.place().isEmpty()
                ? party.place().replaceFirst("^Docker ", "") : party.address();
        String count = "×" + party.count();
        String mark = stopped ? "  " + t("banned") : "";
        String written = fit(name, room - 18 - (count.length() + mark.length() + 1) * 6.4, 6.4);
        text(gc, written, x + 18, y, stopped ? QUIET : party.fromTheInternet() ? TEXT : MUTED);
        text(gc, count, x + 18 + (written.length() + 1) * 6.4, y, QUIET);
        if (stopped) {
            text(gc, t("banned"), x + 18 + (written.length() + count.length() + 3) * 6.4, y, KuboCard.RED);
        }
        hits.add(new Hit(x - 3, y - ROW / 2 + 2, room + 6, ROW - 4, party.address()));
    }

    /** A port on the server's edge, where the calls cross it. */
    private void tag(GraphicsContext gc, double x, double y, int port, Color colour) {
        String words = ":" + port;
        double width = words.length() * 6.4 + 10;
        gc.setFill(WELL);
        gc.fillRoundRect(x - width / 2, y - 8, width, 16, 8, 8);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.7));
        gc.setLineWidth(1);
        gc.strokeRoundRect(x - width / 2 + 0.5, y - 7.5, width - 1, 15, 8, 8);
        aligned(gc, words, x, y, colour, TextAlignment.CENTER);
        hits.add(new Hit(x - width / 2, y - 8, width, 16, String.valueOf(port)));
    }

    /** One program calling another on this server: a loop on the right of their boxes, the port on it. */
    private static void local(GraphicsContext gc, double x, double fromY, double toY, ConnectionSketch.Local local,
                              int index, double t) {
        double bulge = x + 18 + (index % 2) * 8;
        double startY = fromY + (toY > fromY ? 5 : -5);
        double endY = toY + (toY > fromY ? -5 : 5);
        Color colour = KuboCard.GREEN;
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.45));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x, startY);
        gc.bezierCurveTo(bulge, startY, bulge, endY, x, endY);
        gc.stroke();
        // An arrow head where it arrives, so which one called is never a guess.
        double head = toY > fromY ? -1 : 1;
        gc.strokeLine(x, endY, x + 5, endY - 2 + head * 2);
        gc.strokeLine(x, endY, x + 5, endY + 2 + head * 2);
        int count = Math.min(4, Math.max(1, local.count()));
        for (int i = 0; i < count; i++) {
            double k = ((t * 0.4 + i / (double) count + index * 0.3) % 1 + 1) % 1;
            double u = 1 - k;
            double px = u * u * u * x + 3 * u * u * k * bulge + 3 * u * k * k * bulge + k * k * k * x;
            double py = u * u * u * startY + 3 * u * u * k * startY + 3 * u * k * k * endY + k * k * k * endY;
            traveller(gc, px, py, colour);
        }
        String words = ":" + local.port();
        double middle = (startY + endY) / 2;
        gc.setFill(WELL);
        gc.fillRoundRect(bulge - words.length() * 3.2 - 4, middle - 7, words.length() * 6.4 + 8, 14, 7, 7);
        aligned(gc, words, bulge, middle, colour, TextAlignment.CENTER);
    }

    private static void curve(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour) {
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.35));
        gc.setLineWidth(1);
        double cx = (x1 + x2) / 2;
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(cx, y1, cx, y2, x2, y2);
        gc.stroke();
    }

    /** The connections on a line, up to four, at one speed, the way the call went. */
    private static void dots(GraphicsContext gc, double x1, double y1, double x2, double y2, int count, Color colour,
                             double t, double offset) {
        int shown = Math.min(4, Math.max(1, count));
        double length = Math.hypot(x2 - x1, y2 - y1) + 1;
        double cx = (x1 + x2) / 2;
        for (int i = 0; i < shown; i++) {
            double k = ((t * SPEED / length + offset + i / (double) shown) % 1 + 1) % 1;
            double u = 1 - k;
            double x = u * u * u * x1 + 3 * u * u * k * cx + 3 * u * k * k * cx + k * k * k * x2;
            double y = u * u * u * y1 + 3 * u * u * k * y1 + 3 * u * k * k * y2 + k * k * k * y2;
            gc.setGlobalAlpha(Math.min(1, Math.min(k, 1 - k) * 8));
            traveller(gc, x, y, colour);
        }
        gc.setGlobalAlpha(1);
    }

    /** Red off the internet, cyan from this server, violet from a container. */
    private static Color callerColour(ConnectionSketch.Party party) {
        if (party.fromTheInternet() || party.where() == Naming.Place.INTERNET) {
            return KuboCard.RED;
        }
        return party.where() == Naming.Place.DOCKER ? KuboCard.VIOLET : KuboCard.CYAN;
    }

    /** Amber out to the internet, violet to a container, green to this server or a private network. */
    private static Color calledColour(ConnectionSketch.Party party) {
        return switch (party.where()) {
            case INTERNET -> KuboCard.AMBER;
            case DOCKER -> KuboCard.VIOLET;
            default -> KuboCard.GREEN;
        };
    }

    /** A port takes the colour of the furthest place on it. */
    private static Color portColour(List<ConnectionSketch.Party> parties, String program, int port, boolean in) {
        boolean internet = false;
        boolean docker = false;
        for (ConnectionSketch.Party party : parties) {
            if (party.program().equals(program) && party.port() == port) {
                internet |= party.where() == Naming.Place.INTERNET || party.fromTheInternet();
                docker |= party.where() == Naming.Place.DOCKER;
            }
        }
        if (internet) {
            return in ? KuboCard.RED : KuboCard.AMBER;
        }
        if (docker) {
            return KuboCard.VIOLET;
        }
        return in ? KuboCard.CYAN : KuboCard.GREEN;
    }

    private static void aligned(GraphicsContext gc, String words, double x, double y, Color colour,
                                TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
