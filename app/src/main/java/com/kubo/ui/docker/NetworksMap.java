package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.Fibers;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Docker's networks as islands: what stands on the same one can talk. Each container has a line on its island, with
 * the port it opens to the shore on the left, red when every address may come in. A container that stands on two
 * islands is a bridge: a thin arc on the right joins its two lines, because through it one island can reach the other.
 * Empty islands are behind one word.
 */
final class NetworksMap extends Flow {

    /** What a click asks for. */
    interface Hands {
        void pick(DockerContainer container);

        void connect(DockerNetwork network);

        void disconnect(DockerNetwork network, String container);

        void remove(DockerNetwork network);

        void create();
    }

    private static final double TOP = 34;
    private static final double SHORE = 168;
    private static final double HEAD = 34;
    private static final double ROW = 36;
    private static final double FOOT = 28;
    private static final double GAP = 22;
    private static final double BRIDGES = 64;
    private static final double TITLE = 30;
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);
    private static final Color RULE = Color.web("#262633");
    private static final Color GROUND = Color.web("#050508");
    private static final Color[] ISLANDS = {Heart.LILAC, Heart.ICE, Heart.ROSE, Heart.BLUE, Color.web("#8fe3c0"),
        Color.web("#e8c35a")};

    private record Hit(double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private record Island(DockerNetwork network, Color colour, double y, double height) {
    }

    private List<DockerNetwork> networks = List.of();
    private Map<String, DockerContainer> byName = Map.of();
    private boolean read;
    private boolean canAct;
    private boolean emptyShown;
    private String picked = "";
    private Hands hands;
    private final List<Hit> hits = new ArrayList<>();
    private double offset;
    private double pointerX = -1;
    private double pointerY = -1;

    NetworksMap() {
        super(200, false);
        getStyleClass().remove("kdiagram");
        setMinSize(0, 0);
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnScroll(event -> {
            scrollTo(offset - event.getDeltaY());
            event.consume();
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                hit.act().run();
            }
        });
    }

    void setHands(Hands hands, boolean canAct) {
        this.hands = hands;
        this.canAct = canAct;
    }

    void show(List<DockerNetwork> networks, List<DockerContainer> containers, String picked) {
        this.networks = List.copyOf(networks);
        Map<String, DockerContainer> names = new LinkedHashMap<>();
        containers.forEach(container -> names.put(container.name(), container));
        this.byName = names;
        this.picked = picked == null ? "" : picked;
        this.read = true;
        scrollTo(offset);
        paint();
    }

    /** Only for the previews: the empty ones out. */
    void unfoldForPreview() {
        emptyShown = true;
        scrollTo(content());
        paint();
    }

    private void scrollTo(double wanted) {
        offset = Fibers.clamp(wanted, 0, Math.max(0, content() - getHeight()));
    }

    @Override
    protected void layoutChildren() {
        scrollTo(offset);
        super.layoutChildren();
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    // Where things stand

    private List<DockerNetwork> inhabited() {
        return networks.stream().filter(network -> !network.containers().isEmpty()).toList();
    }

    private List<DockerNetwork> empty() {
        return networks.stream().filter(network -> network.containers().isEmpty()).toList();
    }

    private List<Island> islands() {
        List<Island> islands = new ArrayList<>();
        double y = TOP;
        int colour = 0;
        for (DockerNetwork network : inhabited()) {
            boolean host = network.name().equals("host");
            double height = HEAD + network.containers().size() * ROW + (canAct && !network.isBuiltIn() ? FOOT : 8);
            islands.add(new Island(network, host ? KuboCard.RED : network.isBuiltIn() ? KuboCard.GREY
                    : ISLANDS[colour++ % ISLANDS.length], y, height));
            y += height + GAP;
        }
        return islands;
    }

    private double emptyTop() {
        List<Island> islands = islands();
        return islands.isEmpty() ? TOP : islands.get(islands.size() - 1).y() + islands.get(islands.size() - 1).height()
                + GAP;
    }

    private double content() {
        return emptyTop() + (empty().isEmpty() ? 0 : TITLE + (emptyShown ? empty().size() * 28 : 0)) + 12;
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        if (!read) {
            write(gc, t("reading"), 6, 20, QUIET, SMALL);
            return;
        }
        List<Island> islands = islands();
        if (canAct) {
            String verb = t("new network");
            verb(gc, verb, w - 14 - width(verb, SMALL), 12, KuboCard.CYAN, () -> hands.create());
        }
        write(gc, t("outside"), 4, 12, QUIET, SMALL);
        gc.save();
        gc.beginPath();
        gc.rect(0, TOP - 12, w, h - TOP + 12);
        gc.closePath();
        gc.clip();
        double left = SHORE;
        double right = w - BRIDGES;
        Map<String, List<double[]>> places = new LinkedHashMap<>();
        for (Island island : islands) {
            island(gc, island, left, right, places);
        }
        bridges(gc, places, right);
        empties(gc, left, w);
        gc.restore();
        double content = content();
        if (content > h + 1) {
            double track = h - TOP;
            double size = Math.max(24, track * track / Math.max(1, content - TOP));
            gc.setFill(RULE);
            gc.fillRect(w - 4, TOP + (track - size) * Math.min(1, offset / Math.max(1, content - h)), 4, size);
        }
    }

    private void island(GraphicsContext gc, Island island, double left, double right,
                        Map<String, List<double[]>> places) {
        DockerNetwork network = island.network();
        double top = island.y() - offset;
        Color colour = island.colour();
        boolean bare = network.name().equals("bridge");
        boolean host = network.name().equals("host");
        gc.setFill(colour.deriveColor(0, 1, 1, 0.035));
        gc.fillRoundRect(left, top, right - left, island.height(), 16, 16);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.55));
        gc.setLineWidth(1);
        if (bare) {
            gc.setLineDashes(4, 4);
        }
        gc.strokeRoundRect(left + 0.5, top + 0.5, right - left - 1, island.height() - 1, 16, 16);
        gc.setLineDashes();

        // Its name, cut into its edge, and what standing on it means.
        String name = network.name();
        double nameWide = width(name, NAME);
        gc.setFill(GROUND);
        gc.fillRect(left + 18, top - 4, nameWide + 12, 9);
        write(gc, name, left + 24, top, colour == KuboCard.GREY ? MUTED : colour, NAME);
        String meaning = host ? t("the server's own network") : network.name().equals("none") ? t("no network")
                : network.internal() ? t("nothing goes out") : bare ? t("by address only, not by name") : "";
        double x = left + 26;
        double line = top + 20;
        if (!network.subnet().isEmpty()) {
            write(gc, network.subnet(), x, line, QUIET, SMALL);
            x += width(network.subnet(), SMALL) + 14;
        }
        if (!meaning.isEmpty()) {
            write(gc, meaning, x, line, host ? KuboCard.RED : network.internal() ? Heart.ICE : KuboCard.AMBER, SMALL);
        }

        // Who stands on it, joined by one line: they can talk.
        List<String> members = network.containers();
        double spine = left + 30.5;
        double first = top + HEAD + ROW / 2;
        double last = first + ROW * (members.size() - 1);
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.5));
        if (bare) {
            gc.setLineDashes(3, 4);
        }
        if (members.size() > 1 && !network.name().equals("none")) {
            gc.strokeLine(spine, first, spine, last);
        }
        gc.setLineDashes();
        for (int i = 0; i < members.size(); i++) {
            double y = first + ROW * i;
            member(gc, network, members.get(i), colour, left, right, spine, y);
            places.computeIfAbsent(members.get(i), key -> new ArrayList<>()).add(new double[]{right, y});
        }
        if (canAct && !network.isBuiltIn()) {
            verb(gc, t("+ add a container"), left + 48, top + island.height() - 16, KuboCard.CYAN,
                    () -> hands.connect(network));
        }
    }

    private void member(GraphicsContext gc, DockerNetwork network, String name, Color colour, double left,
                        double right, double spine, double y) {
        DockerContainer container = byName.get(name);
        Color state = container == null ? QUIET : DockerWords.colour(container);
        boolean runs = container != null && container.state().isRunning();
        boolean hot = pointerX > left && pointerX < right && Math.abs(pointerY - y) < ROW / 2;
        boolean chosen = container != null && container.id().equals(picked);
        if (hot || chosen) {
            gc.setFill(Color.rgb(255, 255, 255, chosen ? 0.045 : 0.022));
            gc.fillRect(left + 8, y - ROW / 2 + 2, right - left - 16, ROW - 4);
        }
        // The way in from outside, through the shore.
        if (container != null && !network.name().equals("none")) {
            shore(gc, network, container, left, spine, y, runs);
        }
        gc.setFill(GROUND);
        gc.fillOval(spine - 5, y - 5, 10, 10);
        gc.setStroke(runs ? colour == KuboCard.GREY ? MUTED : colour : QUIET);
        gc.setLineWidth(1);
        if (!runs) {
            gc.setLineDashes(2, 2);
        }
        gc.strokeOval(spine - 4.5, y - 4.5, 9, 9);
        gc.setLineDashes();
        gc.setFill(state);
        gc.fillOval(spine - 1.8, y - 1.8, 3.6, 3.6);

        double x = spine + 18;
        double verbX = right - 18 - width(t("unplug"), SMALL);
        double room = verbX - x - 14;
        String shown = cut(name, LABEL, Math.max(60, room));
        Hit hit = new Hit(x - 24, y - ROW / 2 + 4, x + width(shown, LABEL) + 6, y + ROW / 2 - 4, container == null
                ? () -> { } : () -> hands.pick(container));
        write(gc, shown, x, y, chosen || hit.holds(pointerX, pointerY) ? Color.WHITE : runs ? TEXT : MUTED, LABEL);
        if (container != null) {
            hits.add(hit);
        }
        x += width(shown, LABEL) + 12;
        String address = network.addresses().getOrDefault(name, "");
        String under = runs ? address : container == null ? "" : DockerWords.state(container.state());
        if (!under.isEmpty() && x + width(under, SMALL) < verbX - 10) {
            write(gc, under, x, y, runs ? QUIET : state, SMALL);
        }
        if (canAct && !network.isBuiltIn()) {
            verb(gc, t("unplug"), verbX, y, KuboCard.RED, () -> hands.disconnect(network, name));
        }
    }

    /** The ports a container opens, from the outside to its line. Drawn on the first of its networks only. */
    private void shore(GraphicsContext gc, DockerNetwork network, DockerContainer container, double left, double spine,
                       double y, boolean runs) {
        boolean first = inhabited().stream().filter(one -> one.containers().contains(container.name())).findFirst()
                .map(one -> one.name().equals(network.name())).orElse(false);
        boolean host = network.name().equals("host");
        if (!first) {
            return;
        }
        List<PortMapping> ports = container.publishedPorts();
        if (ports.isEmpty() && !host) {
            return;
        }
        if (host) {
            way(gc, new Way(t("every port"), "", "", KuboCard.RED, Glyph.Kind.GLOBE), left, spine,
                    y, y, runs, true);
            return;
        }
        List<Way> ways = ways(ports);
        for (int i = 0; i < ways.size(); i++) {
            way(gc, ways.get(i), left, spine, y + (i - (ways.size() - 1) / 2.0) * 17, y, runs, ways.size() == 1);
        }
    }

    /** A way in: its ports, and who may take it, in words and in as few of them as it takes. */
    private record Way(String ports, String who, String brief, Color colour, Glyph.Kind sign) {
    }

    /** The ports of a container, put together by who may come in: every address, one address, this server only. */
    private static List<Way> ways(List<PortMapping> ports) {
        Map<String, List<PortMapping>> byWho = new LinkedHashMap<>();
        ports.stream().filter(port -> port.exposure() == Exposure.PUBLIC).forEach(port -> byWho.computeIfAbsent(
                t("every address"), key -> new ArrayList<>()).add(port));
        ports.stream().filter(port -> port.exposure() == Exposure.INTERNAL).forEach(port -> byWho.computeIfAbsent(
                port.hostIp(), key -> new ArrayList<>()).add(port));
        ports.stream().filter(port -> port.exposure() == Exposure.LOCAL).forEach(port -> byWho.computeIfAbsent(
                t("this server"), key -> new ArrayList<>()).add(port));
        List<Way> ways = new ArrayList<>();
        byWho.forEach((who, group) -> {
            boolean open = group.get(0).exposure() == Exposure.PUBLIC;
            List<String> said = group.stream().map(port -> ":" + port.hostPort()).distinct().toList();
            String first = String.join(" ", said.subList(0, Math.min(2, said.size())));
            ways.add(new Way(first + (said.size() > 2 ? " +" + (said.size() - 2) : ""), who,
                    open ? "0.0.0.0" : group.get(0).exposure() == Exposure.LOCAL ? "127.0.0.1" : who, open ? KuboCard.RED
                    : Heart.ROSE, open ? Glyph.Kind.GLOBE : Glyph.Kind.SERVER));
        });
        return ways;
    }

    /** @param stacked who may come in under the ports, rather than after them */
    private void way(GraphicsContext gc, Way way, double left, double spine, double at, double y, boolean runs,
                     boolean stacked) {
        Color colour = runs ? way.colour() : QUIET;
        boolean open = way.sign() == Glyph.Kind.GLOBE;
        sign(gc, way.sign(), 4, at - 7, 14, colour);
        write(gc, way.ports(), 24, stacked && !way.who().isEmpty() ? at - 7 : at, !runs ? MUTED : open ? KuboCard.RED : TEXT, SMALL);
        double end = 24 + width(way.ports(), SMALL);
        double whoX = stacked ? 24 : end + 8;
        double room = left - whoX - 14;
        String who = width(way.who(), SMALL) <= room ? way.who() : cut(way.brief(), SMALL, room);
        write(gc, who, whoX, stacked ? at + 7 : at, !runs ? QUIET : open ? KuboCard.RED : MUTED, SMALL);
        double from = Math.max(end, whoX + width(who, SMALL)) + 8;
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
        gc.setLineWidth(1);
        if (!runs) {
            gc.setLineDashes(3, 4);
        }
        double row = Math.round(y) + 0.5;
        gc.beginPath();
        gc.moveTo(Math.min(from, left - 10), at == y ? row : at);
        if (at != y) {
            gc.bezierCurveTo(left - 8, at, left - 8, row, left - 3, row);
        }
        gc.lineTo(spine - 5, row);
        gc.stroke();
        gc.setLineDashes();
        // Where it goes through the shore.
        gc.setFill(GROUND);
        gc.fillOval(left - 3.5, y - 3.5, 8, 8);
        gc.strokeOval(left - 3, y - 3, 7, 7);
    }

    /** A container on two islands: through it one reaches the other. */
    private void bridges(GraphicsContext gc, Map<String, List<double[]>> places, double right) {
        int lane = 0;
        for (Map.Entry<String, List<double[]>> place : places.entrySet()) {
            List<double[]> ends = place.getValue();
            if (ends.size() < 2) {
                continue;
            }
            double out = right + 26 + (lane++ % 3) * 16;
            boolean hot = pointerX > right - 400 && ends.stream().anyMatch(end -> Math.abs(pointerY - end[1]) < ROW / 2);
            gc.setStroke(KuboCard.AMBER.deriveColor(0, 1, 1, hot ? 1 : 0.7));
            gc.setLineWidth(1);
            for (int i = 0; i + 1 < ends.size(); i++) {
                double y1 = ends.get(i)[1];
                double y2 = ends.get(i + 1)[1];
                gc.beginPath();
                gc.moveTo(right, y1);
                gc.bezierCurveTo(out - 6, y1, out, y1 + 8, out, Math.min(y1 + 30, (y1 + y2) / 2));
                gc.lineTo(out, Math.max(y2 - 30, (y1 + y2) / 2));
                gc.bezierCurveTo(out, y2 - 8, out - 6, y2, right, y2);
                gc.stroke();
            }
            for (double[] end : ends) {
                gc.setFill(GROUND);
                gc.fillOval(right - 4, end[1] - 4, 8, 8);
                gc.strokeOval(right - 3.5, end[1] - 3.5, 7, 7);
            }
        }
    }

    private void empties(GraphicsContext gc, double left, double w) {
        List<DockerNetwork> empty = empty();
        if (empty.isEmpty()) {
            return;
        }
        double y = emptyTop() + TITLE / 2 - offset;
        write(gc, t("empty"), left, y, KuboCard.RED, SMALL);
        double x = left + width(t("empty"), SMALL) + 8;
        write(gc, String.valueOf(empty.size()), x, y, QUIET, SMALL);
        x += width(String.valueOf(empty.size()), SMALL) + 12;
        String verb = emptyShown ? t("hide") : t("show");
        double vx = w - BRIDGES - width(verb, SMALL);
        gc.setStroke(RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, Math.round(y) + 0.5, vx - 12, Math.round(y) + 0.5);
        verb(gc, verb, vx, y, TEXT, () -> {
            emptyShown = !emptyShown;
            scrollTo(offset);
            paint();
        });
        if (!emptyShown) {
            return;
        }
        for (DockerNetwork network : empty) {
            y += 28;
            gc.setStroke(QUIET);
            gc.setLineDashes(2, 2);
            gc.strokeOval(left + 2.5, y - 4.5, 9, 9);
            gc.setLineDashes();
            write(gc, network.name(), left + 22, y, MUTED, LABEL);
            double at = left + 22 + width(network.name(), LABEL) + 12;
            if (!network.subnet().isEmpty()) {
                write(gc, network.subnet(), at, y, QUIET, SMALL);
                at += width(network.subnet(), SMALL) + 14;
            }
            if (network.isBuiltIn()) {
                write(gc, t("docker's own"), at, y, QUIET, SMALL);
            } else if (canAct) {
                verb(gc, t("add a container"), at, y, KuboCard.CYAN, () -> hands.connect(network));
                at += width(t("add a container"), SMALL) + 16;
                verb(gc, t("delete"), at, y, KuboCard.RED, () -> hands.remove(network));
            }
        }
    }

    private void verb(GraphicsContext gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = width(words, SMALL);
        Hit hit = new Hit(x - 5, y - 10, x + wide + 5, y + 11, act);
        boolean hot = hit.holds(pointerX, pointerY);
        write(gc, words, x, y, hot ? colour : MUTED, SMALL);
        gc.setStroke(hot ? colour : RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 8.5, x + wide, y + 8.5);
        hits.add(hit);
    }

    private static void write(GraphicsContext gc, String words, double x, double y, Color colour, Font font) {
        gc.setTextAlign(TextAlignment.LEFT);
        gc.setTextBaseline(VPos.CENTER);
        gc.setFont(font);
        gc.setFill(colour);
        gc.fillText(words, x, y);
    }

    private static String cut(String words, Font font, double room) {
        if (width(words, font) <= room) {
            return words;
        }
        String kept = words;
        while (kept.length() > 1 && width(kept + "…", font) > room) {
            kept = kept.substring(0, kept.length() - 1);
        }
        return room < 14 ? "" : kept + "…";
    }
}
