package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Counter;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.MachineSketch;
import com.kubo.model.network.ServiceOwner;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Worn;
import javafx.scene.Cursor;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The machine, drawn top to bottom the way a packet comes in: the internet and the resolvers, the gateway, the door
 * on the server's edge with its addresses, and inside, the server's own programs and every Docker network with the
 * containers plugged into it.
 *
 * <p>What moves is drawn where it was measured, at one speed everywhere, closer together the more bytes there were:
 * down for what comes in, up for what goes out. The door's traffic comes down from the internet; inside, each Docker
 * network gets what its bridge carried, and the server's own programs what the door carried and no bridge did. A
 * line with nothing on it is quiet, not dead.
 *
 * <p>Every port is written beside what holds it. A port the internet reaches is joined to the server's wall and
 * goes through it; one the firewall stops reaches the wall and is crossed there; one that stays on the server or on
 * its Docker network does not touch the wall at all. Clicking a port picks it on the map, clicking an address copies
 * it, and a network with many containers folds and opens on a click.
 */
final class MachineMap extends Flow {

    private static final double LINE = 16;
    private static final double PAD = 8;
    /** Room right of the server's wall, for the way out of a port that goes through it. */
    private static final double OUTSIDE = 14;
    /** More containers than this on one network, and it folds. */
    private static final int FOLDS_ABOVE = 6;
    private static final int SHOWN_FOLDED = 4;
    private static final int MOST_RESOLVERS = 3;
    /** Most ports written beside one row; the nearer ones are counted. */
    private static final int MOST_PORTS = 2;
    /** How fast anything travels, in pixels a second: one speed, so a stream reads as one stream. */
    private static final double SPEED = 34;
    private static final Color INTERNET = Color.web("#ff3fd8");
    private static final Color EDGE = Color.web("#35e8ff");
    private static final Color CABLE = Color.web("#35e8ff");
    private static final Color DATA = Color.web("#35e8ff");
    private static final Color OWN = Color.web("#d8d8e2");

    private enum Act { COPY, FOLD, PORT }

    /** Somewhere on the drawing a click does something. */
    private record Hit(double x, double y, double w, double h, Act act, String value, Endpoint endpoint) {
        boolean contains(double px, double py) {
            return px >= x && px <= x + w && py >= y && py <= y + h;
        }
    }

    /** Where a port meets the wall, drawn over the wall once it is drawn. */
    private record Piercing(double y, MachineSketch.Out out, Color colour) {
    }

    private MachineSketch sketch = MachineSketch.empty();
    private boolean here;
    private Consumer<Endpoint> onPort = endpoint -> { };
    private final Set<String> unfolded = new HashSet<>();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Piercing> piercings = new ArrayList<>();
    private double pointerX = -1;
    private double pointerY = -1;
    private String copied = "";
    private long copiedUntil;
    private double charWidth;

    MachineMap() {
        super(120);
        // Drawn straight into its tile: the tile is the frame.
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            setCursor(Cursor.DEFAULT);
        });
        setOnMouseClicked(event -> click(event.getX(), event.getY()));
    }

    /** It is the computer Kubo runs on, and it is named so. */
    void setHere(boolean here) {
        this.here = here;
    }

    /** What a click on a port does: the map picks that port. */
    void setOnPort(Consumer<Endpoint> onPort) {
        this.onPort = onPort == null ? endpoint -> { } : onPort;
    }

    void show(MachineSketch sketch) {
        this.sketch = sketch == null ? MachineSketch.empty() : sketch;
        double height = Math.ceil(lay(null, 260, 0));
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

    private void click(double x, double y) {
        Hit hit = hitAt(x, y);
        if (hit == null) {
            return;
        }
        if (hit.act() == Act.PORT) {
            onPort.accept(hit.endpoint());
            return;
        }
        if (hit.act() == Act.FOLD) {
            if (!unfolded.remove(hit.value())) {
                unfolded.add(hit.value());
            }
            show(sketch);
            return;
        }
        ClipboardContent content = new ClipboardContent();
        content.putString(hit.value());
        Clipboard.getSystemClipboard().setContent(content);
        copied = hit.value();
        copiedUntil = System.currentTimeMillis() + 1400;
        paint();
    }

    @Override
    protected void paint(Brush gc, double w, double h, double t) {
        hits.clear();
        piercings.clear();
        lay(gc, w, t);
    }

    /**
     * Lays the drawing out from the top and, with a pen, draws it. Without one it only measures: the height does
     * not depend on the width, so the panel knows how tall to be before it is drawn.
     *
     * @return where the drawing ends
     */
    private double lay(Brush gc, double w, double t) {
        charWidth = width("0000000000", SMALL) / 10;
        MachineSketch.Door way = sketch.way();
        if (!sketch.read()) {
            // Nothing read yet: nothing is drawn as missing that was only not asked for.
            if (gc != null) {
                text(gc, "—", PAD, 12, QUIET);
            }
            return 28;
        }
        double wallX = w - OUTSIDE;

        // Outside: the internet on the left, the resolvers on the right.
        double y = 16;
        double dnsX = Math.max(PAD + 108, w * 0.5);
        int resolvers = Math.min(MOST_RESOLVERS, sketch.resolvers().size());
        double trunkX = PAD + 22;
        if (!Worn.plain()) {
            // Wider letters start a little sooner rather than end cut.
            double most = sketch.resolvers().stream().limit(resolvers).mapToDouble(MachineMap::wide).max().orElse(0);
            dnsX = Math.max(trunkX + 14 + wide(t("internet")) + 10, Math.min(dnsX, w - 16 - most));
        }
        if (gc != null) {
            sign(gc, Glyph.Kind.GLOBE, trunkX - 8, y - 8, 16, INTERNET);
            text(gc, t("internet"), trunkX + 14, y, MUTED);
            text(gc, t("dns"), dnsX, y, QUIET);
            for (int i = 0; i < resolvers; i++) {
                double rowY = y + (i + 1) * LINE;
                String address = sketch.resolvers().get(i);
                boolean last = i == resolvers - 1 && sketch.resolvers().size() > resolvers;
                String shown = fit(address, w - dnsX - 16 - (last ? 4 * charWidth : 0));
                gc.setFill(KuboCard.VIOLET);
                gc.fillOval(dnsX + 1, rowY - 2, 4, 4);
                text(gc, shown, dnsX + 10, rowY, MUTED);
                if (last) {
                    text(gc, "+" + (sketch.resolvers().size() - resolvers), dnsX + 10 + wide(shown) + charWidth, rowY, QUIET);
                }
                hit(dnsX, rowY, w - dnsX - PAD, Act.COPY, address);
            }
            if (resolvers == 0) {
                text(gc, "—", dnsX, y + LINE, QUIET);
            }
        }
        double outside = y + Math.max(1, resolvers) * LINE;

        // The gateway: where the default route hands everything over.
        double gatewayY = outside + 30;
        String gatewayWords = !sketch.routed() ? t("no route")
                : sketch.gateway().isEmpty() ? t("direct") : sketch.gateway();
        double gatewayW = Math.max(84, wide(gatewayWords) + 22);
        double frameTop = gatewayY + 11 + 40;
        Counter.Rate doorRate = way == null ? null : way.rate();
        if (gc != null) {
            double fromY = y + 10;
            if (sketch.routed() && way != null) {
                // The two lanes of the way out, in on the left and out on the right, through the gateway.
                Color lane = way.up() ? INTERNET : QUIET;
                Route in = new Route(trunkX - 3, fromY).to(trunkX - 3, frameTop - 11);
                Route out = new Route(trunkX + 3, fromY).to(trunkX + 3, frameTop - 11);
                hairline(gc, in, lane, 0.35);
                hairline(gc, out, lane, 0.35);
                if (doorRate != null) {
                    stream(gc, in, doorRate.received(), t, false);
                    stream(gc, out, doorRate.sent(), t, true);
                    String rate = "↓ " + perSecond(doorRate.received()) + "   ↑ " + perSecond(doorRate.sent());
                    if (trunkX + 16 + wide(rate) > w) {
                        rate = "↓ " + compact(doorRate.received()) + "   ↑ " + compact(doorRate.sent());
                    }
                    text(gc, rate, trunkX + 16, (gatewayY + frameTop) / 2, QUIET);
                }
                if (resolvers > 0) {
                    fibre(gc, PAD + gatewayW - 12, gatewayY - 11, dnsX + 3, y + LINE + 4, KuboCard.VIOLET, 0.3);
                }
            } else if (!sketch.routed()) {
                fibre(gc, trunkX, fromY, trunkX, gatewayY - 11, QUIET, 0.3);
                stop(gc, trunkX, (fromY + gatewayY - 11) / 2, KuboCard.RED);
            }
            Color gatewayColour = sketch.routed() ? KuboCard.GREY : KuboCard.RED;
            frame(gc, PAD, gatewayY - 11, gatewayW, 22, gatewayColour);
            aligned(gc, gatewayWords, PAD + gatewayW / 2, gatewayY, sketch.routed() ? TEXT : KuboCard.RED,
                    TextAlignment.CENTER);
            if (sketch.routed()) {
                text(gc, t("gateway"), PAD + gatewayW + 8, gatewayY, QUIET);
                hit(PAD, gatewayY, gatewayW, Act.COPY, sketch.gateway());
            }
        }

        // Inside: the door's addresses first.
        double ringX = trunkX + 16;
        double trunkTop = frameTop + 11;
        y = trunkTop + 15;
        if (way != null) {
            double spotX = trunkX + 10;
            if (way.spots().isEmpty()) {
                if (gc != null) {
                    text(gc, t("no address"), spotX, y, QUIET);
                }
                y += LINE;
            }
            for (MachineSketch.Spot spot : way.spots()) {
                if (gc != null) {
                    spot(gc, wallX, spotX, y, spot.cidr(), spot.address(), spot.open() ? KuboCard.AMBER : MUTED,
                            spot.you());
                }
                y += LINE;
            }
        }
        if (!sketch.youFound() && !sketch.reachedAt().isEmpty()) {
            if (gc != null) {
                youTag(gc, trunkX + 10, y, KuboCard.CYAN);
                double x = trunkX + 10 + youWidth() + 6;
                text(gc, fit(sketch.reachedAt(), wallX - x - 6), x, y, KuboCard.CYAN);
                hit(trunkX + 10, y, wallX - trunkX - 16, Act.COPY, sketch.reachedAt());
            }
            y += LINE;
        }
        y += 8;

        // What the door carried and no bridge did stayed with the server's own programs.
        double bridgesIn = 0;
        double bridgesOut = 0;
        for (MachineSketch.Network network : sketch.networks()) {
            if (network.rate() != null) {
                bridgesIn += network.rate().sent();
                bridgesOut += network.rate().received();
            }
        }
        double trunkBottom = trunkTop;

        // The server's own programs on its public addresses.
        if (!sketch.programs().isEmpty()) {
            double headY = y;
            trunkBottom = headY;
            if (gc != null) {
                Route branch = new Route(trunkX, trunkTop).to(trunkX, headY - LINE * 0.8).bend(ringX - 5, headY);
                hairline(gc, new Route(trunkX, headY - LINE * 0.8).bend(ringX - 5, headY), OWN, 0.4);
                if (doorRate != null) {
                    stream(gc, branch, Math.max(0, doorRate.received() - bridgesIn), t, false);
                    stream(gc, branch, Math.max(0, doorRate.sent() - bridgesOut), t, true);
                }
                ring(gc, ringX, headY, OWN, true);
                text(gc, t("system"), ringX + 10, headY, TEXT);
            }
            y += LINE;
            double lastY = y;
            for (MachineSketch.Program program : sketch.programs()) {
                if (gc != null) {
                    double cableX = ringX + 14;
                    elbow(gc, ringX, y - LINE * 0.8, cableX - 4, y, OWN, 0.4);
                    double nameX = sign(gc, signOf(program), cableX, y, OWN);
                    String name = program.name().isEmpty() ? t("unnamed") : program.name();
                    double taken = ports(gc, wallX, y, program.ports(), beside(name, nameX, wallX));
                    String written = fit(name, wallX - 14 - taken - nameX - 6);
                    text(gc, written, nameX, y, program.name().isEmpty() ? QUIET : MUTED);
                }
                lastY = y;
                y += LINE;
            }
            if (gc != null) {
                fibre(gc, ringX, headY + 5, ringX, lastY - LINE * 0.8, OWN, 0.4);
            }
            y += 6;
        }

        for (MachineSketch.Network network : sketch.networks()) {
            boolean busy = network.up() && network.plugged() > 0;
            Color colour = busy ? CABLE : QUIET;
            double headY = y;
            trunkBottom = headY;
            if (gc != null) {
                Route branch = new Route(trunkX, trunkTop).to(trunkX, headY - LINE * 0.8).bend(ringX - 5, headY);
                hairline(gc, new Route(trunkX, headY - LINE * 0.8).bend(ringX - 5, headY), colour,
                        busy ? 0.45 : 0.25);
                if (network.rate() != null) {
                    stream(gc, branch, network.rate().sent(), t, false);
                    stream(gc, branch, network.rate().received(), t, true);
                }
                ring(gc, ringX, headY, colour, busy);
                String name = network.name();
                double nameX = ringX + 10;
                String state = network.up() ? "" : t("down");
                double stateRoom = state.isEmpty() ? 0 : wide(state) + charWidth;
                double room = wallX - 6 - nameX - stateRoom;
                // A network with nothing on it says all it has on one line, its name first: the range goes when
                // the line is too short for both.
                boolean subnetFits = !busy && !network.subnet().isEmpty()
                        && wide(name) + 2 * charWidth + wide(network.subnet()) <= room;
                String shown = fit(name, room - (subnetFits ? wide(network.subnet()) + 2 * charWidth : 0));
                text(gc, shown, nameX, headY, busy ? TEXT : MUTED);
                if (!state.isEmpty()) {
                    text(gc, state, nameX + wide(shown) + charWidth, headY, QUIET);
                }
                boolean folds = network.plugged() > FOLDS_ABOVE;
                if (subnetFits) {
                    aligned(gc, network.subnet(), wallX - 6, headY, QUIET, TextAlignment.RIGHT);
                }
                if (folds) {
                    hit(nameX - 14, headY, wallX - nameX + 8, Act.FOLD, network.link());
                } else {
                    hit(nameX - 14, headY, wallX - nameX + 8, Act.COPY, busy ? network.subnet() : name);
                }
            }
            y += LINE;
            if (!busy) {
                y += 4;
                continue;
            }

            // Its address, and what moves through it.
            if (!network.subnet().isEmpty() || network.rate() != null) {
                if (gc != null) {
                    text(gc, network.subnet(), ringX + 10, y, QUIET);
                    if (!network.subnet().isEmpty()) {
                        hit(ringX + 10, y, wide(network.subnet()), Act.COPY, network.subnet());
                    }
                    if (network.rate() != null && network.rate().total() > 0) {
                        String rate = "↓" + perSecond(network.rate().sent()) + " ↑"
                                + perSecond(network.rate().received());
                        double free = wallX - 6 - (ringX + 10 + wide(network.subnet()) + 2 * charWidth);
                        if (wide(rate) > free) {
                            rate = "↓" + compact(network.rate().sent()) + " ↑" + compact(network.rate().received());
                        }
                        if (wide(rate) <= free) {
                            aligned(gc, rate, wallX - 6, y, MUTED, TextAlignment.RIGHT);
                        }
                    }
                }
                y += LINE;
            }

            // The containers, each on its cable, with its ports.
            List<String> rows = new ArrayList<>(network.containers());
            for (int i = 0; i < network.unnamed(); i++) {
                rows.add(null);
            }
            boolean folded = rows.size() > FOLDS_ABOVE && !unfolded.contains(network.link());
            int shown = folded ? SHOWN_FOLDED : rows.size();
            double spineTop = headY + 5;
            double cableX = ringX + 14;
            double lastY = y;
            for (int i = 0; i < shown; i++) {
                String name = rows.get(i);
                if (gc != null) {
                    elbow(gc, ringX, y - LINE * 0.8, cableX - 4, y, CABLE, 0.4);
                    double nameX = sign(gc, name == null ? null : ProgramSign.of(sketch.use(name), Glyph.Kind.BOX), cableX, y,
                            name == null ? QUIET : CABLE);
                    String words = name == null ? t("container") : sketch.called(name);
                    double taken = name == null ? 0 : ports(gc, wallX, y, sketch.portsOf(name), beside(words, nameX, wallX));
                    String written = fit(words, wallX - 14 - taken - nameX - 6);
                    text(gc, written, nameX, y, name == null ? QUIET : MUTED);
                    if (name != null) {
                        hit(cableX - 4, y, nameX - cableX + 4 + wide(written), Act.COPY, name);
                    }
                }
                lastY = y;
                y += LINE;
            }
            if (folded) {
                if (gc != null) {
                    elbow(gc, ringX, y - LINE * 0.8, cableX - 4, y, CABLE, 0.25);
                    text(gc, t("+{0}", rows.size() - shown), cableX + ProgramSign.WIDE, y, CABLE);
                    hit(cableX - 4, y, wallX - cableX - 2, Act.FOLD, network.link());
                    // A folded network still shows a port that goes out, so it cannot hide behind the fold.
                    List<MachineSketch.Port> outward = new ArrayList<>();
                    for (String hidden : rows.subList(shown, rows.size())) {
                        if (hidden != null) {
                            sketch.portsOf(hidden).stream().filter(MachineSketch.Port::atTheWall)
                                    .forEach(outward::add);
                        }
                    }
                    ports(gc, wallX, y, outward, Double.MAX_VALUE);
                }
                lastY = y;
                y += LINE;
            }
            if (gc != null) {
                fibre(gc, ringX, spineTop, ringX, lastY - LINE * 0.8, CABLE, 0.4);
            }
            y += 6;
        }

        // Anything else with an address of its own: a second card, a tunnel.
        for (MachineSketch.Door door : sketch.others()) {
            double headY = y;
            trunkBottom = headY;
            Color colour = door.up() ? KuboCard.GREEN : KuboCard.RED;
            if (gc != null) {
                elbow(gc, trunkX, headY - LINE * 0.8, ringX - 5, headY, colour, 0.4);
                ring(gc, ringX, headY, colour, door.up());
                String role = role(door);
                String state = door.up() ? role : t("down");
                // A computer names its cards in whole sentences.
                String shown = fit(door.name(), wallX - 6 - ringX - 10 - (state.isEmpty() ? 0 : wide(state) + charWidth));
                text(gc, shown, ringX + 10, headY, TEXT);
                if (!state.isEmpty()) {
                    text(gc, state, ringX + 10 + wide(shown) + charWidth, headY, QUIET);
                }
            }
            y += LINE;
            for (MachineSketch.Spot spot : door.spots()) {
                if (gc != null) {
                    spot(gc, wallX, ringX + 10, y, spot.cidr(), spot.address(), spot.open() ? KuboCard.AMBER : MUTED,
                            spot.you());
                }
                y += LINE;
            }
            y += 4;
        }

        if (sketch.loose() > 0) {
            trunkBottom = y;
            if (gc != null) {
                elbow(gc, trunkX, y - LINE * 0.8, ringX - 5, y, CABLE, 0.3);
                square(gc, ringX, y, QUIET);
                text(gc, sketch.loose() == 1 ? t("1 container link") : t("{0} container links", sketch.loose()),
                        ringX + 10, y, QUIET);
            }
            y += LINE;
        }

        double frameBottom = Math.max(y + 2, frameTop + 40);
        if (gc != null) {
            if (trunkBottom > trunkTop) {
                fibre(gc, trunkX, trunkTop, trunkX, trunkBottom - LINE * 0.8, CABLE, 0.4);
            }
            edge(gc, wallX, frameTop, frameBottom);
            pierce(gc, wallX, w);
            if (way != null) {
                door(gc, way, frameTop);
            }
            hover(gc);
        }
        return frameBottom + 6;
    }

    // The pieces

    /** The server's edge, and its name written into it on the right. */
    private void edge(Brush gc, double wallX, double top, double bottom) {
        gc.setStroke(EDGE.deriveColor(0, 1, 1, 0.3));
        gc.setLineWidth(1);
        gc.strokeRoundRect(2.5, top + 0.5, wallX - 2.5, bottom - top, 10, 10);
        String name = here ? t("computer") : t("server");
        double width = wide(name);
        gc.setFill(WELL);
        gc.fillRect(wallX - 14 - width - 4, top - 6, width + 8, 12);
        text(gc, name, wallX - 14 - width, top, EDGE.deriveColor(0, 1, 1, 0.7));
    }

    /**
     * Where each port meets the wall: through it and out for one the internet reaches, a cross on it for one the
     * firewall stops, a question for one behind a firewall that was not read.
     */
    private void pierce(Brush gc, double wallX, double w) {
        for (Piercing piercing : piercings) {
            double y = piercing.y();
            Color colour = piercing.colour();
            switch (piercing.out()) {
                case WORLD, LAN, SOME -> {
                    gc.setFill(WELL);
                    gc.fillRect(wallX - 2, y - 3, 4, 6);
                    gc.setStroke(colour.deriveColor(0, 1, 1, 0.8));
                    gc.setLineWidth(1);
                    gc.strokeLine(wallX - 2, y, w - 4, y);
                    gc.strokeLine(w - 7, y - 3, w - 4, y);
                    gc.strokeLine(w - 7, y + 3, w - 4, y);
                }
                case WALLED -> stop(gc, wallX, y, colour);
                case UNREAD -> text(gc, "?", wallX + 4, y, colour);
                default -> { }
            }
        }
    }

    /** The way in and out, sitting on the edge. */
    private void door(Brush gc, MachineSketch.Door way, double top) {
        double width = wide(way.name()) + 26;
        Color colour = way.up() ? KuboCard.GREEN : KuboCard.RED;
        frame(gc, PAD, top - 11, width, 22, colour);
        gc.setFill(colour);
        gc.fillOval(PAD + 8, top - 2.5, 5, 5);
        text(gc, way.name(), PAD + 18, top, TEXT);
        hit(PAD, top, width, Act.COPY, way.name());
    }

    private void spot(Brush gc, double wallX, double x, double y, String cidr, String address,
                      Color colour, boolean you) {
        double room = wallX - 6 - x - (you ? youWidth() + 8 : 0);
        String shown = fit(cidr, room);
        text(gc, shown, x, y, colour);
        if (you) {
            youTag(gc, x + wide(shown) + 8, y, KuboCard.CYAN);
        }
        hit(x, y, wallX - 6 - x, Act.COPY, address);
    }

    private double youWidth() {
        return tagWidth(t("you"));
    }

    private void youTag(Brush gc, double x, double y, Color colour) {
        tag(gc, x + 4, y, colour, Glyph.Kind.LAPTOP, t("you"));
    }

    /**
     * The ports of one row, written from the wall inwards, the furthest reaching nearest the wall, and that one
     * joined to the wall when it goes that far.
     *
     * @param room how much of the line is free beside the name: fewer of them are written rather than half of it, one
     *             at least
     * @return how much of the line they took
     */
    private double ports(Brush gc, double wallX, double y, List<MachineSketch.Port> ports, double room) {
        if (ports.isEmpty()) {
            return 0;
        }
        double right = wallX - 14;
        int shown = Math.min(MOST_PORTS, ports.size());
        while (shown > 1 && width(ports, shown) > room) {
            shown--;
        }
        MachineSketch.Port furthest = ports.get(ports.size() - 1);
        double end = right;
        for (int i = ports.size() - 1; i >= ports.size() - shown; i--) {
            MachineSketch.Port port = ports.get(i);
            String words = ":" + port.number();
            double width = wide(words);
            right -= width;
            text(gc, words, right, y, colourOf(port));
            if (port.endpoint() != null) {
                hits.add(new Hit(right - 3, y - LINE / 2, width + 6, LINE, Act.PORT, words, port.endpoint()));
            }
            right -= charWidth;
        }
        if (ports.size() > shown) {
            String more = "+" + (ports.size() - shown);
            right -= wide(more);
            text(gc, more, right, y, QUIET);
            right -= charWidth;
        }
        if (furthest.atTheWall()) {
            Color colour = colourOf(furthest);
            gc.setStroke(colour.deriveColor(0, 1, 1, furthest.out() == MachineSketch.Out.UNREAD ? 0.4 : 0.7));
            gc.setLineWidth(1);
            if (furthest.out() == MachineSketch.Out.UNREAD) {
                gc.setLineDashes(2, 3);
            }
            gc.strokeLine(end + 3, y, wallX - (furthest.out() == MachineSketch.Out.WALLED ? 5 : 0), y);
            gc.setLineDashes();
            piercings.add(new Piercing(y, furthest.out(), colour));
        }
        return wallX - 14 - right;
    }

    /** How much of a line the ports nearest the wall take, with how many more there are. */
    private double width(List<MachineSketch.Port> ports, int shown) {
        double all = ports.size() > shown ? wide("+" + (ports.size() - shown)) + charWidth : 0;
        for (MachineSketch.Port port : ports.subList(ports.size() - shown, ports.size())) {
            all += wide(":" + port.number()) + charWidth;
        }
        return all;
    }

    /** What is left of a line once a name is written whole on it. */
    private double beside(String name, double nameX, double wallX) {
        return wallX - 14 - nameX - 6 - wide(name);
    }

    /** A port in the colours of the map: red or amber out in the world, cyan stopped, green on the server. */
    private static Color colourOf(MachineSketch.Port port) {
        if (port.out() == MachineSketch.Out.NETWORK) {
            return QUIET;
        }
        if (port.endpoint() != null) {
            return NetworkTree.colourOf(port.endpoint());
        }
        return switch (port.out()) {
            case WORLD -> port.sensitive() ? KuboCard.RED : KuboCard.AMBER;
            case SOME -> NetworkTree.SAPPHIRE;
            case WALLED -> KuboCard.CYAN;
            case UNREAD -> MUTED;
            default -> KuboCard.GREEN;
        };
    }

    private static void frame(Brush gc, double x, double y, double width, double height, Color colour) {
        gc.setFill(WELL);
        gc.fillRoundRect(x, y, width, height, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRoundRect(x + 0.5, y + 0.5, width - 1, height - 1, 8, 8);
    }

    private static void ring(Brush gc, double x, double y, Color colour, boolean lit) {
        gc.setFill(WELL);
        gc.fillOval(x - 4.5, y - 4.5, 9, 9);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeOval(x - 4.5, y - 4.5, 9, 9);
        if (lit) {
            gc.setFill(colour);
            gc.fillOval(x - 1.6, y - 1.6, 3.2, 3.2);
        }
    }

    /** What one of the server's own programs is for, null when the server would not say which one it is. */
    private static Glyph.Kind signOf(MachineSketch.Program program) {
        boolean app = program.ports().stream().anyMatch(port -> port.endpoint() != null && port.endpoint().owner().kind()
                == ServiceOwner.Kind.PM2);
        return program.name().isEmpty() ? null : app ? Glyph.Kind.WINDOW : ProgramSign.of(program.name());
    }

    /** The end of a cable: what is there, or a plain socket when nobody knows. Gives back where its name starts. */
    private static double sign(Brush gc, Glyph.Kind sign, double x, double y, Color colour) {
        if (sign == null) {
            square(gc, x, y, colour);
        } else {
            ProgramSign.draw(gc, sign, x - 1, y, colour);
        }
        return x + ProgramSign.WIDE;
    }

    private static void square(Brush gc, double x, double y, Color colour) {
        gc.setFill(WELL);
        gc.fillRect(x - 3, y - 3, 6, 6);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeRect(x - 2.5, y - 2.5, 6, 6);
    }

    /** A line that leaves and arrives upright, the way a fibre hangs. */
    private static void fibre(Brush gc, double x1, double y1, double x2, double y2, Color colour,
                              double alpha) {
        double middle = (y1 + y2) / 2;
        gc.setStroke(colour.deriveColor(0, 1, 1, alpha));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(x1, middle, x2, middle, x2, y2);
        gc.stroke();
    }

    /** From a spine down and round to the right, where a row hangs off it. */
    private static void elbow(Brush gc, double x1, double y1, double x2, double y2, Color colour,
                              double alpha) {
        gc.setStroke(colour.deriveColor(0, 1, 1, alpha));
        gc.setLineWidth(1);
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.quadraticCurveTo(x1, y2, x2, y2);
        gc.stroke();
    }

    /** A way through the drawing, measured, so what travels on it moves at one speed from end to end. */
    private static final class Route {

        private final List<double[]> points = new ArrayList<>();
        private double length;

        Route(double x, double y) {
            points.add(new double[]{x, y, 0});
        }

        Route to(double x, double y) {
            double[] last = points.get(points.size() - 1);
            length += Math.hypot(x - last[0], y - last[1]);
            points.add(new double[]{x, y, length});
            return this;
        }

        /** Down and round to the right, the curve a row hangs off a spine by. */
        Route bend(double x, double y) {
            double[] from = points.get(points.size() - 1);
            if (Worn.square()) {
                return to(from[0], y).to(x, y);
            }
            for (int i = 1; i <= 12; i++) {
                double k = i / 12.0;
                double u = 1 - k;
                to(u * u * from[0] + 2 * u * k * from[0] + k * k * x, u * u * from[1] + 2 * u * k * y + k * k * y);
            }
            return this;
        }

        double[] at(double distance) {
            for (int i = 1; i < points.size(); i++) {
                double[] b = points.get(i);
                if (b[2] >= distance) {
                    double[] a = points.get(i - 1);
                    double span = b[2] - a[2];
                    double k = span <= 0 ? 0 : (distance - a[2]) / span;
                    return new double[]{a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k};
                }
            }
            double[] last = points.get(points.size() - 1);
            return new double[]{last[0], last[1]};
        }
    }

    private static void hairline(Brush gc, Route route, Color colour, double alpha) {
        gc.setStroke(colour.deriveColor(0, 1, 1, alpha));
        gc.setLineWidth(1);
        gc.beginPath();
        double[] first = route.points.get(0);
        gc.moveTo(first[0], first[1]);
        for (int i = 1; i < route.points.size(); i++) {
            double[] point = route.points.get(i);
            gc.lineTo(point[0], point[1]);
        }
        gc.stroke();
    }

    /**
     * What went through a route: dots at one speed everywhere, the more bytes the closer together, none at all
     * when nothing went through. Backwards for what goes out.
     */
    private static void stream(Brush gc, Route route, double bytes, double t, boolean backwards) {
        if (bytes < 1 || route.length < 4) {
            return;
        }
        double gap = gapFor(bytes);
        double tail = Math.min(gap * 0.8, tail(route.length));
        double phase = ((t * SPEED) % gap + gap) % gap;
        // Backwards, the light runs along the same route read from its other end.
        Along way = !backwards ? new Along() {
            @Override
            public double length() {
                return route.length;
            }

            @Override
            public double[] at(double distance) {
                return route.at(distance);
            }
        } : new Along() {
            @Override
            public double length() {
                return route.length;
            }

            @Override
            public double[] at(double distance) {
                return route.at(route.length - distance);
            }
        };
        for (double d = phase; d < route.length + tail; d += gap) {
            pulse(gc, way, d, tail, DATA);
        }
    }

    /** How far apart the dots of a stream go: a few bytes a second far apart, megabytes close together. */
    static double gapFor(double bytes) {
        double level = Math.log10(Math.max(0, bytes) + 1);
        return Math.max(16, 220 / (1 + level / 1.2));
    }

    private void hit(double x, double centreY, double width, Act act, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        hits.add(new Hit(x - 3, centreY - LINE / 2, width + 6, LINE, act, value, null));
    }

    /** The row under the pointer, lit; a copied one says so for a moment. */
    private void hover(Brush gc) {
        Hit pointed = pointerX < 0 ? null : hitAt(pointerX, pointerY);
        if (pointed != null) {
            gc.setFill(Color.web("#d8d8e2", 0.05));
            gc.fillRoundRect(pointed.x(), pointed.y(), pointed.w(), pointed.h(), 4, 4);
        }
        if (!copied.isEmpty() && System.currentTimeMillis() < copiedUntil) {
            for (Hit hit : hits) {
                if (hit.act() == Act.COPY && hit.value().equals(copied)) {
                    String words = t("copied");
                    double width = 8 + wide(words);
                    double x = hit.x() + hit.w() - width - 2;
                    gc.setFill(WELL);
                    gc.fillRoundRect(x - 2, hit.y() + 1, width + 4, hit.h() - 2, 6, 6);
                    text(gc, words, x + 4, hit.y() + hit.h() / 2, KuboCard.GREEN);
                    break;
                }
            }
        }
    }

    private static void aligned(Brush gc, String words, double x, double y, Color colour,
                                TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }

    private String fit(String words, double room) {
        return room < 3 * charWidth ? Flow.fit(words, room, charWidth) : Flow.fit(words, SMALL, room);
    }

    private static double wide(String words) {
        return width(words, SMALL);
    }

    /** A short word for what a link is, where its name does not say it. */
    private static String role(MachineSketch.Door door) {
        String name = door.name();
        if (name.startsWith("wg") || name.startsWith("tailscale") || name.startsWith("tun")
                || name.startsWith("tap") || name.startsWith("zt")) {
            return t("vpn");
        }
        return "";
    }

    /** Bytes per second, in the unit a reader can hold in their head. */
    static String perSecond(double bytes) {
        boolean french = com.kubo.i18n.Words.french();
        if (bytes < 1024) {
            return String.format(Locale.ROOT, french ? "%.0f o/s" : "%.0f B/s", bytes);
        }
        if (bytes < 1024 * 1024) {
            return french ? String.format(Locale.FRANCE, "%.1f Ko/s", bytes / 1024)
                    : String.format(Locale.ROOT, "%.1f KB/s", bytes / 1024);
        }
        return french ? String.format(Locale.FRANCE, "%.1f Mo/s", bytes / (1024 * 1024))
                : String.format(Locale.ROOT, "%.1f MB/s", bytes / (1024 * 1024));
    }

    /** The same in three or four characters, for a narrow line. */
    static String compact(double bytes) {
        if (bytes < 1024) {
            return String.format(Locale.ROOT, "%.0fB", bytes);
        }
        if (bytes < 1024 * 1024) {
            return String.format(Locale.ROOT, "%.0fK", bytes / 1024);
        }
        return String.format(Locale.ROOT, "%.1fM", bytes / (1024 * 1024));
    }

    /** Only for the previews: the pointer resting at this place of the scene, and one value just copied. */
    void pointForPreview(double sceneX, double sceneY, String justCopied) {
        javafx.geometry.Point2D local = sceneToLocal(sceneX, sceneY);
        pointerX = local.getX();
        pointerY = local.getY();
        copied = justCopied;
        copiedUntil = Long.MAX_VALUE;
        paint();
    }
}
