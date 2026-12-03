package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerInside;
import com.kubo.model.docker.ContainerStats;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.scope.Format;
import javafx.application.Platform;
import javafx.geometry.VPos;
import javafx.scene.Cursor;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Tooltip;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A container cut open: a hull, and everything that goes through its walls. By the left the ports, with who can come
 * in; by the top the networks it is plugged into; by the bottom the folders and volumes of the server it writes to.
 * Inside, the program, what it uses and whether it comes back. The memory is the level of the water in the hull, and
 * the processor is what stirs its surface. A hull without walls (every right on the server, the server's own network,
 * Docker's socket) is drawn red where the wall is missing.
 */
final class ContainerHull extends Flow {

    /** What a click asks for; null for a drawing nobody can act on. */
    interface Hands {
        void comeBack(boolean on);

        /** @param path a folder inside the container */
        void open(String path);
    }

    private static final double SKY = 46;
    private static final double SEA = 38;
    private static final double ROW = 32;
    private static final double LINE_H = 20;
    private static final int MOST_PORTS = 5;
    private static final int MOST_MOUNTS = 4;
    private static final Color RULE = Color.web("#262633");
    private static final Color WELL = Color.web("#08080d");
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 12.5);

    private record Hit(double x0, double y0, double x1, double y1, Runnable act) {
        boolean holds(double x, double y) {
            return x >= x0 && x <= x1 && y >= y0 && y <= y1;
        }
    }

    private record Hint(double x0, double y0, double x1, double y1, String whole) {
    }

    /** One line of words inside the hull. */
    private record Word(Glyph.Kind sign, Color colour, String text, Color ink, String more, Color moreInk, String verb,
                        Color verbInk, Runnable act) {
    }

    private DockerContainer container;
    private ContainerDetails details;
    private Hands hands;
    private final List<Hit> hits = new ArrayList<>();
    private double pointerX = -1;
    private double pointerY = -1;
    /** What had to be shortened, to be read whole under the pointer. */
    private final List<Hint> hints = new ArrayList<>();
    private String hinted = "";
    private Tooltip tip;

    ContainerHull() {
        super(220);
        getStyleClass().remove("kdiagram");
        setOnMouseMoved(event -> {
            pointerX = event.getX();
            pointerY = event.getY();
            setCursor(hitAt(pointerX, pointerY) == null ? Cursor.DEFAULT : Cursor.HAND);
            hint(hints.stream().filter(one -> pointerX >= one.x0() && pointerX <= one.x1() && pointerY >= one.y0()
                    && pointerY <= one.y1()).map(Hint::whole).findFirst().orElse(""));
            paint();
        });
        setOnMouseExited(event -> {
            pointerX = -1;
            pointerY = -1;
            paint();
        });
        setOnMouseClicked(event -> {
            Hit hit = hitAt(event.getX(), event.getY());
            if (hit != null) {
                hit.act().run();
            }
        });
        // How many lines the folders take depends on the room they have; it is asked once the layout is over.
        widthProperty().addListener((observable, before, now) -> Platform.runLater(this::fit));
    }

    private void hint(String whole) {
        if (whole.equals(hinted)) {
            return;
        }
        hinted = whole;
        if (tip != null) {
            tip.hide();
            Tooltip.uninstall(this, tip);
            tip = null;
        }
        if (!whole.isEmpty()) {
            tip = new Tooltip(whole);
            tip.setShowDelay(Duration.millis(250));
            Tooltip.install(this, tip);
        }
    }

    /** @param details null while they are being read */
    void show(DockerContainer container, ContainerDetails details, Hands hands) {
        this.container = container;
        this.details = details;
        this.hands = hands;
        hint("");
        fit();
        paint();
    }

    private void fit() {
        double width = getWidth() > 0 ? getWidth() : 500;
        double height = container == null ? 10 : SKY + hullHeight(width) + sea(width);
        if (getPrefHeight() != height) {
            setMinHeight(height);
            setPrefHeight(height);
            requestLayout();
        }
    }

    /** Where the left wall stands: past the widest of the words beside it. */
    private double wall(double w) {
        double leftRoom = 92;
        for (PortMapping port : ports()) {
            leftRoom = Math.max(leftRoom, 22 + Math.max(width(outside(port), LABEL), width(who(port), SMALL)));
        }
        return Math.min(leftRoom, w * 0.34) + (w < 460 ? 26 : 44);
    }

    /** True when the folders cannot stand side by side with every word whole. */
    private boolean inRows(double w) {
        int shown = Math.min(MOST_MOUNTS, mounts().size());
        double room = (w - 6 - wall(w) - 8) / Math.max(1, shown) - 26;
        return mounts().stream().limit(shown).anyMatch(mount -> width(mount.destination(), SMALL) > room
                || width(outside(mount), SMALL) > room);
    }

    private double sea(double w) {
        int shown = Math.min(MOST_MOUNTS, mounts().size());
        return !inRows(w) ? SEA : 16 + shown * ROW + (mounts().size() > shown ? 14 : 0);
    }

    private Hit hitAt(double x, double y) {
        for (Hit hit : List.copyOf(hits)) {
            if (hit.holds(x, y)) {
                return hit;
            }
        }
        return null;
    }

    private ContainerInside inside() {
        return details == null ? ContainerInside.UNKNOWN : details.inside();
    }

    private List<PortMapping> ports() {
        List<PortMapping> all = new ArrayList<>(details == null ? container.ports() : details.ports());
        // One line a port, the widest way in; the ones reached from outside first.
        List<PortMapping> kept = new ArrayList<>();
        all.sort((a, b) -> Integer.compare(rank(a), rank(b)));
        for (PortMapping port : all) {
            if (kept.stream().noneMatch(one -> one.containerPort() == port.containerPort()
                    && one.hostPort() == port.hostPort() && one.protocol().equals(port.protocol()))) {
                kept.add(port);
            }
        }
        return kept;
    }

    /** Up, rather than falling and being picked up again. */
    private boolean stands() {
        return container.state() == ContainerState.RUNNING;
    }

    private static int rank(PortMapping port) {
        return !port.isPublished() ? 3 : port.exposure() == Exposure.PUBLIC ? 0 : port.exposure() == Exposure.INTERNAL
                ? 1 : 2;
    }

    private List<Word> words() {
        List<Word> words = new ArrayList<>();
        ContainerInside inside = inside();
        boolean runs = stands();
        if (details == null) {
            words.add(new Word(Glyph.Kind.PULSE, QUIET, t("reading"), MUTED, "", QUIET, null, null, null));
            return words;
        }
        if (runs || container.state() == ContainerState.PAUSED) {
            words.add(new Word(Glyph.Kind.TERMINAL, Heart.ICE, command(), TEXT, inside.user().isEmpty() ? ""
                    : t("as {0}", inside.user()), QUIET, null, null, null));
            ContainerStats stats = container.stats();
            if (stats != null) {
                boolean limited = inside.memoryLimit() > 0;
                String of = stats.memLimitBytes() > 0 ? t("of {0}", Format.bytes(stats.memLimitBytes())) : "";
                words.add(new Word(Glyph.Kind.SERVER, Heart.BLUE, Format.bytes(stats.memUsedBytes()), TEXT,
                        limited ? of + "  ·  " + t("limited") : of, limited ? KuboCard.AMBER : MUTED, null, null, null));
                words.add(new Word(Glyph.Kind.PULSE, Heart.BLUE, t("{0} of a core", percent(stats.cpuPercent())), TEXT,
                        "", MUTED, null, null, null));
            }
        } else {
            boolean calm = DockerWords.calmEnding(inside);
            String ago = DockerWords.since(inside.finishedAt());
            words.add(new Word(Glyph.Kind.CROSS, calm ? MUTED : KuboCard.RED, container.state() == ContainerState.CREATED
                    ? DockerWords.state(container.state()) : DockerWords.ending(inside), calm ? TEXT : KuboCard.RED,
                    ago.isEmpty() ? "" : t("{0} ago", ago), MUTED, null, null, null));
            words.add(new Word(Glyph.Kind.TERMINAL, QUIET, command(), MUTED, "", QUIET, null, null, null));
        }
        if (container.health().isKnown() && runs) {
            Color colour = container.health() == Health.HEALTHY ? KuboCard.GREEN : container.health() == Health.STARTING
                    ? KuboCard.AMBER : KuboCard.RED;
            int streak = inside.healthStreak();
            words.add(new Word(Glyph.Kind.SHIELD_CHECK, colour, DockerWords.health(container.health()), colour,
                    streak > 0 ? streak == 1 ? t("1 check failed") : t("{0} checks failed in a row", streak) : "",
                    KuboCard.RED, null, null, null));
        }
        int restarts = inside.restarts();
        if (restarts > 3) {
            words.add(new Word(Glyph.Kind.ARROWS, KuboCard.RED, t("brought back {0} times", restarts), KuboCard.RED, "",
                    QUIET, null, null, null));
        }
        if (inside.privileged()) {
            words.add(new Word(Glyph.Kind.SHIELD, KuboCard.RED, t("every right on the server"), KuboCard.RED, "", QUIET,
                    null, null, null));
        }
        boolean back = details.comesBack();
        words.add(new Word(Glyph.Kind.RESTART, back ? Heart.LILAC : KuboCard.AMBER,
                back ? t("comes back after a reboot") : details.restartPolicy().startsWith("on-failure")
                        ? t("back after an error") : t("stays down after a reboot"), back ? TEXT : KuboCard.AMBER,
                restarts == 0 || restarts > 3 ? "" : restarts == 1 ? t("brought back once")
                        : t("brought back {0} times", restarts), MUTED, hands == null ? null : back ? t("turn off") : t("turn on"),
                back ? KuboCard.AMBER : KuboCard.GREEN, hands == null ? null : () -> hands.comeBack(!back)));
        return words;
    }

    /** The program as somebody would say it: its own name, not its folder. */
    private String command() {
        String text = details.command().strip();
        if (text.isEmpty()) {
            return "—";
        }
        int space = text.indexOf(' ');
        String program = space < 0 ? text : text.substring(0, space);
        return program.substring(program.lastIndexOf('/') + 1) + (space < 0 ? "" : text.substring(space));
    }

    private static String percent(double value) {
        String said = String.format(Locale.ROOT, value >= 10 ? "%.0f" : "%.1f", value);
        return (com.kubo.i18n.Words.french() ? said.replace('.', ',') + " %" : said + "%");
    }

    private double hullHeight(double w) {
        int shown = Math.min(MOST_PORTS, Math.max(1, ports().size()));
        return Math.max(24 + words().size() * LINE_H + (mounts().isEmpty() || inRows(w) ? 8 : 28), shown * 36 + 16);
    }

    private List<Mount> mounts() {
        return details == null ? List.of() : details.mounts();
    }

    // Drawing

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        hits.clear();
        hints.clear();
        if (container == null) {
            return;
        }
        List<PortMapping> ports = ports();
        double x = wall(w);
        double leftRoom = x - (w < 460 ? 26 : 44);
        double right = w - 6;
        double top = SKY;
        double bottom = h - sea(w);
        boolean runs = stands();
        boolean bad = container.health() == Health.UNHEALTHY && runs || !runs && container.state() != ContainerState.PAUSED
                && container.state() != ContainerState.CREATED && !DockerWords.calmEnding(inside());

        gc.setFill(WELL);
        gc.fillRoundRect(x, top, right - x, bottom - top, 12, 12);
        double inner = x + (ports.isEmpty() ? 22 : 40);
        water(gc, x, right, top, bottom, inner, t);
        walls(gc, x, right, top, bottom, runs, bad);
        networks(gc, x, right, top);
        drawPorts(gc, ports, leftRoom, x, top, bottom, runs);
        if (inRows(w)) {
            drawRows(gc, x, right, bottom, runs);
        } else {
            drawMounts(gc, x, right, bottom, runs);
        }

        double y = top + 24;
        for (Word word : words()) {
            line(gc, word, inner, y, right - inner - 10);
            y += LINE_H;
        }
    }

    /** The memory as a level, the processor as what stirs it. */
    private void water(GraphicsContext gc, double x, double right, double top, double bottom, double inner, double t) {
        ContainerStats stats = container.stats();
        if (stats == null || !stands()) {
            return;
        }
        double share = Math.max(0.02, Math.min(1, stats.memPercent() / 100));
        double level = bottom - (bottom - top - 4) * share;
        double stir = Math.min(5, 0.8 + stats.cpuPercent() / 14);
        Color surface = share > 0.9 ? KuboCard.RED : share > 0.75 ? KuboCard.AMBER : Heart.ICE;
        gc.save();
        gc.beginPath();
        gc.rect(x + 1, top + 1, right - x - 2, bottom - top - 2);
        gc.closePath();
        gc.clip();
        gc.beginPath();
        gc.moveTo(x, bottom);
        for (double at = x; at <= right; at += 4) {
            gc.lineTo(at, level + Math.sin(at * 0.045 + t * 1.1) * stir + Math.sin(at * 0.021 - t * 0.7) * stir * 0.6);
        }
        gc.lineTo(right, bottom);
        gc.closePath();
        gc.setFill(new LinearGradient(0, level - 6, 0, bottom, false, CycleMethod.NO_CYCLE,
                new Stop(0, surface.deriveColor(0, 1, 1, 0.2)), new Stop(1, Heart.BLUE.deriveColor(0, 1, 1, 0.06))));
        gc.fill();
        // The surface stops at the words rather than run through them.
        List<double[]> written = written(inner, top, right);
        boolean pen = false;
        gc.beginPath();
        for (double at = x; at <= right; at += 2) {
            double y = level + Math.sin(at * 0.045 + t * 1.1) * stir + Math.sin(at * 0.021 - t * 0.7) * stir * 0.6;
            double here = at;
            if (written.stream().anyMatch(one -> here >= one[0] && here <= one[1] && Math.abs(y - one[2]) < 9)) {
                pen = false;
            } else if (pen) {
                gc.lineTo(at, y);
            } else {
                gc.moveTo(at, y);
                pen = true;
            }
        }
        gc.setStroke(surface.deriveColor(0, 1, 1, 0.7));
        gc.setLineWidth(1);
        gc.stroke();
        gc.restore();
    }

    /** Where words stand inside: from, to, and the middle of the line. */
    private List<double[]> written(double inner, double top, double right) {
        List<double[]> spans = new ArrayList<>();
        double y = top + 24;
        for (Word word : words()) {
            double wide = 20 + width(word.text(), SMALL) + (word.more().isEmpty() ? 0 : width(word.more(), SMALL) + 12)
                    + (word.verb() == null ? 0 : width(word.verb(), SMALL) + 12);
            spans.add(new double[]{inner - 5, Math.min(right, inner + wide + 6), y});
            y += LINE_H;
        }
        return spans;
    }

    private void walls(GraphicsContext gc, double x, double right, double top, double bottom, boolean runs,
                       boolean bad) {
        boolean open = inside().privileged();
        gc.setLineWidth(1);
        if (bad) {
            gc.setStroke(KuboCard.RED.deriveColor(0, 1, 1, 0.85));
        } else if (runs) {
            gc.setStroke(new LinearGradient(x, 0, right, 0, false, CycleMethod.NO_CYCLE, new Stop(0, Heart.ROSE),
                    new Stop(0.4, Heart.LILAC), new Stop(0.7, Heart.BLUE), new Stop(1, Heart.ICE)));
        } else {
            gc.setStroke(QUIET);
        }
        if (!runs) {
            gc.setLineDashes(4, 4);
        }
        if (open) {
            gc.setStroke(KuboCard.RED);
            gc.setLineDashes(2, 5);
        }
        gc.strokeRoundRect(x + 0.5, top + 0.5, right - x - 1, bottom - top - 1, 12, 12);
        gc.setLineDashes();
    }

    /** The networks, plugged in from above. */
    private void networks(GraphicsContext gc, double x, double right, double top) {
        ContainerInside inside = inside();
        if (inside.onHostNetwork()) {
            String words = t("the server's own network");
            double wide = width(words, SMALL);
            double middle = (x + right) / 2;
            // The wall is missing there.
            cutLine(gc, middle - wide / 2 - 14, top, wide + 28);
            sign(gc, Glyph.Kind.SERVER, middle - 7, top - 34, 14, KuboCard.RED);
            write(gc, words, middle - wide / 2, top - 8, KuboCard.RED, SMALL);
            return;
        }
        List<ContainerInside.Plug> plugs = inside.plugs();
        if (plugs.isEmpty()) {
            if (details != null) {
                String words = t("no network");
                write(gc, words, (x + right) / 2 - width(words, SMALL) / 2, top - 18, QUIET, SMALL);
            }
            return;
        }
        int shown = Math.min(3, plugs.size());
        double slot = (right - x - 20) / shown;
        for (int i = 0; i < shown; i++) {
            ContainerInside.Plug plug = plugs.get(i);
            double middle = x + 10 + slot * (i + 0.5);
            String name = cut(plug.network() + (i == shown - 1 && plugs.size() > shown ? "  +" + (plugs.size() - shown)
                    : ""), SMALL, slot - 14);
            boolean bare = plug.network().equals("bridge");
            write(gc, name, middle - width(name, SMALL) / 2, top - 40, TEXT, SMALL);
            if (name.endsWith("…")) {
                hintIfCut(plug.network(), name, middle - width(name, SMALL) / 2, top - 40);
            }
            String under = plug.address().isEmpty() ? DockerWords.state(container.state()) : plug.address();
            under = cut(under, SMALL, slot - 14);
            write(gc, under, middle - width(under, SMALL) / 2, top - 26, QUIET, SMALL);
            Color colour = plug.address().isEmpty() ? QUIET : bare ? KuboCard.GREY : Heart.LILAC;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
            gc.setLineWidth(1);
            gc.strokeLine(Math.round(middle) + 0.5, top - 16, Math.round(middle) + 0.5, top - 4);
            ring(gc, Math.round(middle) + 0.5, top, colour);
        }
    }

    private static String outside(PortMapping port) {
        return port.isPublished() ? ":" + port.hostPort() + (port.protocol().equals("udp") ? " udp" : "")
                : t("not published");
    }

    private static String who(PortMapping port) {
        return !port.isPublished() ? t("docker only") : switch (port.exposure()) {
            case PUBLIC -> t("every address");
            case INTERNAL -> port.hostIp();
            case LOCAL -> t("this server");
        };
    }

    /** The ports, through the left wall. */
    private void drawPorts(GraphicsContext gc, List<PortMapping> ports, double leftRoom, double x, double top,
                           double bottom, boolean runs) {
        if (ports.isEmpty()) {
            String words = inside().onHostNetwork() ? t("every port") : t("no port");
            double y = (top + bottom) / 2;
            sign(gc, Glyph.Kind.PORT, 2, y - 8, 15, inside().onHostNetwork() ? KuboCard.RED : QUIET);
            write(gc, words, 24, y, inside().onHostNetwork() ? KuboCard.RED : QUIET, SMALL);
            return;
        }
        int shown = Math.min(MOST_PORTS, ports.size());
        double step = Math.min(38, (bottom - top - 14) / shown);
        double y = (top + bottom) / 2 - step * (shown - 1) / 2;
        for (int i = 0; i < shown; i++, y += step) {
            PortMapping port = ports.get(i);
            boolean open = port.isPublished() && port.exposure() == Exposure.PUBLIC;
            Color colour = !runs || !port.isPublished() ? QUIET : open ? KuboCard.RED : Heart.ROSE;
            sign(gc, open ? Glyph.Kind.GLOBE : port.isPublished() ? Glyph.Kind.SERVER : Glyph.Kind.BOX, 2, y - 14, 14,
                    colour);
            write(gc, cut(outside(port), LABEL, leftRoom - 22), 22, y - 7, port.isPublished() ? TEXT : MUTED, LABEL);
            String who = i == shown - 1 && ports.size() > shown ? t("+{0} more", ports.size() - shown) : who(port);
            write(gc, cut(who, SMALL, leftRoom - 22), 22, y + 8, open ? colour : MUTED, SMALL);
            double from = 22 + Math.max(width(outside(port), LABEL), width(who(port), SMALL)) + 10;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
            gc.setLineWidth(1);
            if (!port.isPublished() || !runs) {
                gc.setLineDashes(3, 4);
            }
            if (port.isPublished()) {
                gc.strokeLine(Math.min(from, x - 10), Math.round(y) + 0.5, x - 4, Math.round(y) + 0.5);
            }
            gc.setLineDashes();
            ring(gc, x + 0.5, Math.round(y) + 0.5, colour);
            write(gc, String.valueOf(port.containerPort()), x + 9, y, colour == QUIET ? MUTED : colour, SMALL);
        }
    }

    /** The folders and volumes of the server, through the bottom. */
    private void drawMounts(GraphicsContext gc, double x, double right, double bottom, boolean runs) {
        List<Mount> mounts = mounts();
        if (mounts.isEmpty()) {
            if (details != null) {
                String words = t("no volume");
                write(gc, words, (x + right) / 2 - width(words, SMALL) / 2, bottom + 18, QUIET, SMALL);
            }
            return;
        }
        int shown = Math.min(MOST_MOUNTS, mounts.size());
        double slot = (right - x - 8) / shown;
        for (int i = 0; i < shown; i++) {
            Mount mount = mounts.get(i);
            double left = x + 4 + slot * i;
            double at = Math.round(left + 14) + 0.5;
            boolean docker = mount.source().endsWith("/docker.sock");
            Color colour = docker ? KuboCard.RED : !runs ? QUIET : mount.isBind() ? KuboCard.AMBER : Heart.LILAC;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
            gc.setLineWidth(1);
            if (!mount.readWrite()) {
                gc.setLineDashes(2, 3);
            }
            gc.strokeLine(at, bottom - 10, at, bottom + 12);
            gc.setLineDashes();
            ring(gc, at, bottom, colour);
            // Inside, where it is seen; outside, what it is on the server.
            String inside = mount.destination();
            double textX = at + 8;
            Runnable open = hands == null || !runs || docker ? null : () -> hands.open(mount.destination());
            if (open == null) {
                write(gc, inside, textX, bottom - 12, MUTED, SMALL);
            } else {
                verb(gc, inside, textX, bottom - 12, TEXT, open);
            }
            sign(gc, mount.isBind() ? Glyph.Kind.FOLDER : Glyph.Kind.BOX, at - 6, bottom + 14, 12, colour);
            write(gc, outside(mount), textX, bottom + 14, docker ? KuboCard.RED : TEXT, SMALL);
            String under = i == shown - 1 && mounts.size() > shown ? t("+{0} more", mounts.size() - shown)
                    : mount.readWrite() ? mount.isBind() ? t("folder") : t("volume") : t("read only");
            write(gc, under, textX, bottom + 28, QUIET, SMALL);
        }
    }

    /** The same, a row each under the hull: what it is on the server, then where the container sees it. */
    private void drawRows(GraphicsContext gc, double x, double right, double bottom, boolean runs) {
        List<Mount> mounts = mounts();
        int shown = Math.min(MOST_MOUNTS, mounts.size());
        double signX = x + 14 + shown * 14;
        double textX = signX + 18;
        double room = right - textX;
        for (int i = 0; i < shown; i++) {
            Mount mount = mounts.get(i);
            boolean docker = mount.source().endsWith("/docker.sock");
            Color colour = docker ? KuboCard.RED : !runs ? QUIET : mount.isBind() ? KuboCard.AMBER : Heart.LILAC;
            // The last row hangs from the first ring: no line crosses another.
            double at = Math.round(x + 16 + (shown - 1 - i) * 14) + 0.5;
            double y = Math.round(bottom + 18 + i * ROW) + 0.5;
            gc.setStroke(colour.deriveColor(0, 1, 1, 0.75));
            gc.setLineWidth(1);
            if (!mount.readWrite()) {
                gc.setLineDashes(2, 3);
            }
            gc.strokeLine(at, bottom, at, y);
            gc.strokeLine(at, y, signX - 4, y);
            gc.setLineDashes();
            ring(gc, at, bottom, colour);
            sign(gc, mount.isBind() ? Glyph.Kind.FOLDER : Glyph.Kind.BOX, signX, y - 6, 12, colour);
            whole(gc, outside(mount), docker ? mount.source() : outside(mount), textX, y, room,
                    docker ? KuboCard.RED : TEXT);
            double after = textX + width("→ ", SMALL);
            String tail = mount.readWrite() ? "" : t("read only");
            double left = room - (after - textX) - (tail.isEmpty() ? 0 : width(tail, SMALL) + 14);
            write(gc, "→", textX, y + 14, QUIET, SMALL);
            String inside = cutPath(mount.destination(), left);
            if (hands == null || !runs || docker) {
                write(gc, inside, after, y + 14, MUTED, SMALL);
            } else {
                verb(gc, inside, after, y + 14, TEXT, () -> hands.open(mount.destination()));
            }
            hintIfCut(mount.destination(), inside, after, y + 14);
            if (!tail.isEmpty()) {
                write(gc, tail, after + width(inside, SMALL) + 14, y + 14, QUIET, SMALL);
            }
        }
        if (mounts.size() > shown) {
            write(gc, t("+{0} more", mounts.size() - shown), textX, bottom + 18 + shown * ROW, QUIET, SMALL);
        }
    }

    private void whole(GraphicsContext gc, String words, String full, double x, double y, double room, Color colour) {
        String kept = cutPath(words, room);
        write(gc, kept, x, y, colour, SMALL);
        hintIfCut(full, kept, x, y);
    }

    private void hintIfCut(String full, String kept, double x, double y) {
        if (!full.equals(kept)) {
            hints.add(new Hint(x - 2, y - 8, x + width(kept, SMALL) + 2, y + 8, full));
        }
    }

    /** What a mount is on the server: a folder's path, a volume's name, or what holding Docker's socket means. */
    private static String outside(Mount mount) {
        String source = mount.source();
        if (source.endsWith("/docker.sock")) {
            return t("commands docker");
        }
        if (!source.startsWith("/var/lib/docker/volumes/")) {
            return source;
        }
        String rest = source.substring("/var/lib/docker/volumes/".length());
        int slash = rest.indexOf('/');
        String name = slash < 0 ? rest : rest.substring(0, slash);
        // A volume nobody named carries 64 characters that say nothing.
        return name.matches("[0-9a-f]{64}") ? name.substring(0, 12) : name;
    }

    /** A path too long keeps its last folders whole: never half a name. */
    static String cutPath(String path, double room) {
        if (width(path, SMALL) <= room) {
            return path;
        }
        int slash = path.indexOf('/', 1);
        while (slash > 0) {
            String kept = "…" + path.substring(slash);
            if (width(kept, SMALL) <= room) {
                return kept;
            }
            slash = path.indexOf('/', slash + 1);
        }
        return cut(path.substring(path.lastIndexOf('/') + 1), SMALL, room);
    }

    /** A line of words inside: its sign, what it is, the rest quieter, and what changes it. */
    private void line(GraphicsContext gc, Word word, double x, double y, double room) {
        sign(gc, word.sign(), x, y - 6, 12, word.colour());
        double at = x + 20;
        double end = x + room;
        double verbRoom = word.verb() == null ? 0 : width(word.verb(), SMALL) + 12;
        String text = cut(word.text(), SMALL, end - at - verbRoom);
        write(gc, text, at, y, word.ink(), SMALL);
        hintIfCut(word.text(), text, at, y);
        at += width(text, SMALL) + 10;
        if (!word.more().isEmpty() && at + width(word.more(), SMALL) + verbRoom <= end) {
            write(gc, word.more(), at, y, word.moreInk(), SMALL);
            at += width(word.more(), SMALL) + 12;
        }
        if (word.verb() != null) {
            verb(gc, word.verb(), at, y, word.verbInk(), word.act());
        }
    }

    private void verb(GraphicsContext gc, String words, double x, double y, Color colour, Runnable act) {
        double wide = width(words, SMALL);
        Hit hit = new Hit(x - 4, y - 9, x + wide + 4, y + 10, act);
        boolean hot = hit.holds(pointerX, pointerY);
        write(gc, words, x, y, hot ? colour : MUTED, SMALL);
        gc.setStroke(hot ? colour : RULE);
        gc.setLineWidth(1);
        gc.strokeLine(x, y + 8.5, x + wide, y + 8.5);
        hits.add(hit);
    }

    /** Where something goes through a wall. */
    private static void ring(GraphicsContext gc, double x, double y, Color colour) {
        gc.setFill(WELL);
        gc.fillOval(x - 4, y - 4, 8, 8);
        gc.setStroke(colour);
        gc.setLineWidth(1);
        gc.strokeOval(x - 3.5, y - 3.5, 7, 7);
    }

    /** Takes a piece of a wall away, for what is written in its place. */
    private static void cutLine(GraphicsContext gc, double x, double y, double wide) {
        gc.setFill(Color.web("#050508"));
        gc.fillRect(x, y - 4, wide, 9);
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
