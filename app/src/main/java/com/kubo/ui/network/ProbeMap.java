package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.ProbeReading;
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
import java.util.function.Consumer;

/**
 * Where the server's traffic goes, drawn as the roads a probe takes: from the server to the gateway and on to the
 * internet, from the server to somewhere typed, and from the gateway to each resolver. Every place on it is a
 * question: a click asks it, travellers run while it is asked, and the answer is written on the road it took, green,
 * amber or red, crossed where it stopped. A traced route puts its hops on the road to the target.
 */
final class ProbeMap extends Flow {

    /** What a place on the drawing answered, or that it is being asked. */
    enum State { UNTRIED, ASKING, GOOD, SLOW, BAD, UNKNOWN }

    record Result(State state, String words) {
    }

    static final String GATEWAY = "gateway";
    static final String INTERNET = "internet";
    static final String PING = "target:ping";
    static final String ROUTE = "target:route";
    static final String PORT = "target:port";
    static final String OWNER = "target:whois";

    static String resolver(String address) {
        return "dns:" + address;
    }

    private static final double PAD = 14;
    private static final double ROW = 20;
    private static final Color WORLD = Color.web("#ff3fd8");
    private static final Color ASKING = KuboCard.CYAN;

    private record Hit(double x, double y, double w, double h, String key) {
        boolean contains(double px, double py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }
    }

    private final String address;
    private final String gateway;
    private final List<String> resolvers;
    private final Map<String, Result> results = new HashMap<>();
    private final List<Hit> hits = new ArrayList<>();
    private List<ProbeReading.Hop> hops = List.of();
    private String target = "";
    private int port = 443;
    private String name = "";
    private Consumer<String> onAsk = key -> { };
    private double pointerX = -1;
    private double pointerY = -1;

    /**
     * @param address   the server's own address, as this session reached it
     * @param gateway   where the default route goes, empty when it names none
     * @param resolvers who answers the names the server asks for
     */
    ProbeMap(String address, String gateway, List<String> resolvers) {
        super(heightFor(resolvers.size()));
        this.address = address == null ? "" : address;
        this.gateway = gateway == null ? "" : gateway;
        this.resolvers = List.copyOf(resolvers);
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
                onAsk.accept(hit.key());
            }
        });
    }

    private static double heightFor(int resolvers) {
        return 146 + Math.max(1, resolvers) * ROW + 18;
    }

    /** What a click on a place does: asks its question. */
    void setOnAsk(Consumer<String> onAsk) {
        this.onAsk = onAsk == null ? key -> { } : onAsk;
    }

    /** The target as typed, and the name the resolvers are asked for. */
    void typed(String target, int port, String name) {
        boolean moved = !this.target.equals(target == null ? "" : target.strip());
        this.target = target == null ? "" : target.strip();
        this.port = port;
        this.name = name == null ? "" : name.strip();
        if (moved) {
            // What was said about another target says nothing about this one.
            results.keySet().removeIf(key -> key.startsWith("target:"));
            hops = List.of();
        }
        paint();
    }

    void asking(String key) {
        results.put(key, new Result(State.ASKING, ""));
        if (key.equals(ROUTE)) {
            hops = List.of();
        }
        paint();
    }

    void answered(String key, State state, String words) {
        results.put(key, new Result(state, words == null ? "" : words));
        paint();
    }

    void route(List<ProbeReading.Hop> traced, State state, String words) {
        hops = List.copyOf(traced);
        answered(ROUTE, state, words);
    }

    private Result result(String key) {
        return results.getOrDefault(key, new Result(State.UNTRIED, ""));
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
        double rowY = 34;
        double serverW = 118;
        double serverRight = PAD + serverW;
        double gatewayW = Math.max(108, gateway.length() * 6.4 + 24);
        double gatewayX = Math.max(serverRight + 70, w * 0.34);
        double globeX = Math.max(gatewayX + gatewayW + 90, w * 0.66);

        Result toGateway = result(GATEWAY);
        Result toWorld = result(INTERNET);

        // The server to the gateway, and on to the internet: asking the internet goes through the gateway.
        Result first = toWorld.state() == State.ASKING || toWorld.state() == State.GOOD
                || toWorld.state() == State.SLOW ? toWorld : toGateway;
        if (!gateway.isEmpty()) {
            road(gc, serverRight, rowY, gatewayX, rowY, first, t, 0);
            road(gc, gatewayX + gatewayW, rowY, globeX - 14, rowY, toWorld, t, 0.4);
            said(gc, toGateway, (serverRight + gatewayX) / 2, rowY - 11);
        } else {
            road(gc, serverRight, rowY, globeX - 14, rowY, toWorld, t, 0);
        }
        said(gc, toWorld, gateway.isEmpty() ? (serverRight + globeX) / 2 : (gatewayX + gatewayW + globeX) / 2,
                rowY - 11);

        // Somewhere typed: its own road from the server, with the hops on it once traced.
        double targetY = rowY + 66;
        double targetW = Math.max(130, Math.min(240, target.length() * 7.6 + 24));
        double targetX = w - PAD - targetW;
        Result ping = result(PING);
        Result route = result(ROUTE);
        Result portState = result(PORT);
        Result owner = result(OWNER);
        double startX = serverRight - 24;
        double roadX = serverRight + 16;
        Result targetRoad = route.state() != State.UNTRIED ? route : ping.state() != State.UNTRIED ? ping
                : portState;
        bend(gc, startX, rowY + 18, roadX, targetY, colourOf(targetRoad.state(), true));
        if (hops.isEmpty()) {
            road(gc, roadX, targetY, targetX, targetY, targetRoad, t, 0.7);
        } else {
            hops(gc, roadX, targetX, targetY, t);
        }
        said(gc, route.state() == State.UNTRIED ? ping : route, (roadX + targetX) / 2,
                hops.isEmpty() ? targetY - 11 : targetY + 30);

        // The places, over the roads.
        Color serverColour = KuboCard.GREEN;
        box(gc, PAD, rowY - 18, serverW, 36, serverColour, t("server"), address);
        if (!gateway.isEmpty()) {
            Color colour = boxColour(toGateway.state(), KuboCard.GREY);
            box(gc, gatewayX, rowY - 18, gatewayW, 36, colour, gateway, t("gateway"));
            hits.add(new Hit(gatewayX, rowY - 18, gatewayW, 36, GATEWAY));
        }
        sign(gc, Glyph.Kind.GLOBE, globeX - 10, rowY - 10, 20, boxColour(toWorld.state(), WORLD));
        text(gc, "1.1.1.1", globeX + 16, rowY - 6, MUTED);
        text(gc, t("internet"), globeX + 16, rowY + 8, QUIET);
        hits.add(new Hit(globeX - 14, rowY - 14, 80, 28, INTERNET));

        String shownTarget = target.isEmpty() ? "?" : fit(target, targetW - 14, 7.6);
        Color targetColour = target.isEmpty() ? QUIET : boxColour(worst(ping, route, portState), KuboCard.GREY);
        if (target.isEmpty()) {
            gc.setLineDashes(3, 4);
        }
        box(gc, targetX, targetY - 18, targetW, 36, targetColour, shownTarget,
                owner.state() == State.GOOD || owner.state() == State.UNKNOWN ? owner.words() : "");
        gc.setLineDashes();
        if (!target.isEmpty()) {
            hits.add(new Hit(targetX, targetY - 18, targetW, 36, PING));
        }
        // The port, as a door on the target's edge.
        String door = ":" + port + (portState.words().isEmpty() ? "" : "  " + portState.words());
        Color doorColour = portState.state() == State.UNTRIED ? QUIET : colourOf(portState.state(), false);
        aligned(gc, door, targetX + targetW, targetY + 28, doorColour, TextAlignment.RIGHT);
        if (portState.state() == State.ASKING) {
            traveller(gc, targetX + targetW - door.length() * 6.4 - 10 + 4 * Math.sin(t * 6), targetY + 28, ASKING);
        }

        // The resolvers, under the server: the name asked of each, and what each said.
        double dnsTop = targetY + 46;
        double spineX = PAD + 20;
        double spineTop = rowY + 18;
        text(gc, t("dns"), spineX + 16, dnsTop, QUIET);
        if (!name.isEmpty()) {
            text(gc, fit(name, w * 0.5, 6.4), spineX + 16 + (t("dns").length() + 2) * 6.4, dnsTop, MUTED);
        }
        List<String> asked = resolvers.isEmpty() ? List.of("") : resolvers;
        double lastY = dnsTop;
        for (int i = 0; i < asked.size(); i++) {
            String server = asked.get(i);
            double y = dnsTop + (i + 1) * ROW;
            lastY = y;
            Result said = result(resolver(server));
            Color colour = said.state() == State.UNTRIED ? KuboCard.VIOLET : colourOf(said.state(), false);
            elbow(gc, spineX, y - ROW * 0.8, spineX + 14, y, said.state(), colour, t, i * 0.21);
            gc.setFill(colour);
            gc.fillOval(spineX + 16, y - 2.5, 5, 5);
            String shown = server.isEmpty() ? t("the default resolver") : server;
            text(gc, shown, spineX + 28, y, said.state() == State.UNTRIED ? MUTED : TEXT);
            double answerX = spineX + 28 + Math.max(16, shown.length() + 2) * 6.4;
            if (said.state() == State.BAD) {
                stop(gc, answerX, y, KuboCard.RED);
                text(gc, said.words(), answerX + 10, y, KuboCard.RED);
            } else if (said.state() != State.UNTRIED && said.state() != State.ASKING) {
                text(gc, "→ " + said.words(), answerX, y, colourOf(said.state(), false));
            }
            hits.add(new Hit(spineX + 10, y - ROW / 2, w - spineX - PAD - 10, ROW, resolver(server)));
        }
        gc.setStroke(KuboCard.VIOLET.deriveColor(0, 1, 1, 0.3));
        gc.setLineWidth(1);
        gc.strokeLine(spineX, spineTop, spineX, lastY - ROW * 0.8);

        hover(gc);
    }

    /** A road: quiet until asked, travellers while asked, then the colour of the answer, crossed where it stopped. */
    private static void road(GraphicsContext gc, double x1, double y1, double x2, double y2, Result result,
                             double t, double offset) {
        State state = result.state();
        Color colour = colourOf(state, true);
        path(gc, x1, y1, x2, y2, colour, state == State.ASKING, t, offset);
        if (state == State.GOOD || state == State.SLOW) {
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.55));
            gc.setLineWidth(1);
            gc.strokeLine(x1, y1, x2, y2);
        }
        if (state == State.BAD) {
            stop(gc, x2 - 12, y2, KuboCard.RED);
        }
    }

    /** The answer, written over the road it came back on. */
    private static void said(GraphicsContext gc, Result result, double x, double y) {
        if (result.words().isEmpty() || result.state() == State.ASKING || result.state() == State.UNTRIED) {
            return;
        }
        aligned(gc, result.words(), x, y, colourOf(result.state(), false), TextAlignment.CENTER);
    }

    /** The traced route: a hop per circle, red from where nothing answers any more. */
    private void hops(GraphicsContext gc, double x1, double x2, double y, double t) {
        int count = hops.size();
        double step = (x2 - x1 - 20) / Math.max(1, count);
        int stopped = -1;
        for (int i = 0; i < count; i++) {
            if (ProbeReading.judge(hops, i) == ProbeReading.Verdict.BAD) {
                stopped = i;
                break;
            }
        }
        double reached = stopped < 0 ? x2 : x1 + step * (stopped + 0.5);
        path(gc, x1, y, reached, y, stopped < 0 ? KuboCard.GREEN : KuboCard.AMBER, true, t, 0.2);
        if (stopped >= 0) {
            gc.setStroke(KuboCard.RED.deriveColor(0, 1, 1, 0.35));
            gc.setLineDashes(3, 4);
            gc.setLineWidth(1);
            gc.strokeLine(reached, y, x2, y);
            gc.setLineDashes();
        }
        for (int i = 0; i < count && (stopped < 0 || i <= stopped); i++) {
            double x = x1 + step * (i + 0.5);
            ProbeReading.Verdict verdict = ProbeReading.judge(hops, i);
            if (verdict == ProbeReading.Verdict.BAD) {
                stop(gc, x, y, KuboCard.RED);
                String words = t("stops here");
                gc.setFill(WELL);
                gc.fillRect(x + 8, y - 7, words.length() * 6.4 + 8, 14);
                text(gc, words, x + 12, y, KuboCard.RED);
                break;
            }
            Color colour = switch (verdict) {
                case GOOD -> KuboCard.GREEN;
                case SLOW -> KuboCard.AMBER;
                default -> QUIET;
            };
            gc.setFill(WELL);
            gc.fillOval(x - 4.5, y - 4.5, 9, 9);
            gc.setStroke(colour);
            gc.setLineWidth(1);
            gc.strokeOval(x - 4.5, y - 4.5, 9, 9);
            ProbeReading.Hop hop = hops.get(i);
            String label = hop.silent() ? "·" : fit(hop.host(), Math.max(40, step * 1.8), 6.4);
            // Labels take turns above and below, so neighbours do not write over each other.
            aligned(gc, label, x, i % 2 == 0 ? y - 12 : y + 13, hop.silent() ? QUIET : MUTED,
                    TextAlignment.CENTER);
        }
    }

    private static void bend(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour) {
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.3));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.quadraticCurveTo(x1, y2, x2, y2);
        gc.stroke();
    }

    private static void elbow(GraphicsContext gc, double x1, double y1, double x2, double y2, State state,
                              Color colour, double t, double offset) {
        gc.setStroke(colour.deriveColor(0, 1, 1, state == State.UNTRIED ? 0.3 : 0.6));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.quadraticCurveTo(x1, y2, x2, y2);
        gc.stroke();
        if (state == State.ASKING) {
            double k = ((t * 0.8 + offset) % 1 + 1) % 1;
            double u = 1 - k;
            traveller(gc, u * u * x1 + 2 * u * k * x1 + k * k * x2, u * u * y1 + 2 * u * k * y2 + k * k * y2,
                    ASKING);
        }
    }

    private void hover(GraphicsContext gc) {
        Hit pointed = pointerX < 0 ? null : hitAt(pointerX, pointerY);
        if (pointed != null) {
            gc.setFill(Color.web("#d8d8e2", 0.05));
            gc.fillRoundRect(pointed.x(), pointed.y(), pointed.w(), pointed.h(), 6, 6);
        }
    }

    private static State worst(Result... results) {
        State worst = State.UNTRIED;
        for (Result result : results) {
            if (result.state().ordinal() > worst.ordinal() && result.state() != State.UNKNOWN) {
                worst = result.state();
            }
        }
        return worst;
    }

    private static Color boxColour(State state, Color quiet) {
        return state == State.UNTRIED || state == State.UNKNOWN ? quiet : colourOf(state, false);
    }

    private static Color colourOf(State state, boolean road) {
        return switch (state) {
            case UNTRIED -> road ? QUIET : MUTED;
            case ASKING -> ASKING;
            case GOOD -> KuboCard.GREEN;
            case SLOW -> KuboCard.AMBER;
            case BAD -> KuboCard.RED;
            case UNKNOWN -> MUTED;
        };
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
