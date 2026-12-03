package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.SiteDraft;
import com.kubo.model.network.Upstream;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.VPos;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The new site, drawn as the requests it will answer: one lane per kind of request, each going in from the left
 * as somebody would type it, through the port it arrives on, the rate limit and Nginx, to whatever answers it or
 * to where it is stopped.
 *
 * <p>Every choice on the form shows as a lane changing. With HTTPS, the http:// lane reaches port 80 and is sent
 * straight back (301). A single page app takes /about to index.html where a static site stops it (404). PHP
 * refuses /.env. A websocket travels both ways. Too many requests from one address stop at the limit (503).
 */
final class SiteFlow extends Flow {

    private static final double ROW = 30;
    private static final double PORT_W = 58;
    private static final double NGINX_W = 84;

    /** How a lane ends. */
    private enum End { ANSWERED, SENT_BACK, LIMITED, REFUSED }

    /**
     * One kind of request.
     *
     * @param target which box answers it, when it is answered
     * @param both   true for a websocket: the answer keeps coming back along the same line
     */
    private record Lane(String scheme, String path, Color colour, End end, String code, String target,
                        boolean both) {
    }

    /** What answers, as drawn on the right. */
    private record Target(String name, String under, Glyph.Kind sign, Color colour) {
    }

    private SiteDraft draft = SiteDraft.empty();
    private List<Upstream> pools = List.of();
    private double charWidth;

    SiteFlow() {
        super(200);
    }

    /** The pools Nginx already has, so a pool's servers are drawn by name. */
    void pools(List<Upstream> pools) {
        this.pools = pools == null ? List.of() : List.copyOf(pools);
    }

    void show(SiteDraft draft) {
        this.draft = draft;
        paint();
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        if (charWidth <= 0) {
            charWidth = width("0000000000", SMALL) / 10;
        }
        boolean https = draft.security() == SiteDraft.Security.HTTPS;
        List<Lane> lanes = lanes(https);
        Map<String, Target> targets = targets();

        double serverX = Math.max(230, w * 0.30);
        double portX = serverX + 20;
        boolean limited = draft.rateLimit().on();
        double wallX = portX + PORT_W + 56;
        double nginxX = limited ? wallX + 46 : portX + PORT_W + 70;
        double targetW = Math.min(230, Math.max(160, w * 0.22));
        double targetX = w - 18 - targetW;
        double first = Math.max(48, (h - (lanes.size() - 1) * ROW) / 2 + 8);

        // The server's edge: what is left of it is the internet.
        gc.setStroke(KuboCard.CYAN.deriveColor(0, 1, 1, 0.22));
        gc.setLineWidth(1);
        gc.strokeRoundRect(serverX + 0.5, 10.5, w - serverX - 8, h - 21, 10, 10);
        String server = t("server");
        gc.setFill(WELL);
        gc.fillRect(serverX + 10, 4, server.length() * charWidth + 8, 13);
        text(gc, server, serverX + 14, 10.5, KuboCard.CYAN.deriveColor(0, 1, 1, 0.7));

        // Where each kind of lane runs, for the pillars drawn over them afterwards.
        double plainY = -1;
        double portTop = Double.MAX_VALUE;
        double portBottom = -1;
        double nginxTop = Double.MAX_VALUE;
        double nginxBottom = -1;
        Map<String, List<Double>> answered = new LinkedHashMap<>();

        for (int i = 0; i < lanes.size(); i++) {
            Lane lane = lanes.get(i);
            double y = first + i * ROW;
            double offset = i * 0.21;
            double start = origin(gc, lane, y, serverX - 26);
            Color colour = lane.colour();
            switch (lane.end()) {
                case SENT_BACK -> {
                    // To port 80 and straight back with the address to use instead.
                    path(gc, start, y - 3, portX, y - 3, colour, true, t, offset);
                    path(gc, portX, y + 3, start, y + 3, colour, true, t, offset + 0.5);
                    text(gc, lane.code(), portX + PORT_W + 8, y, colour);
                    plainY = y;
                }
                case LIMITED -> {
                    segment(gc, start, portX, y, colour, false, true, t, offset);
                    path(gc, portX + PORT_W, y, wallX - 4, y, colour, false, t, 0);
                    stop(gc, wallX - 14, y, KuboCard.RED);
                    text(gc, lane.code(), wallX + 10, y, KuboCard.RED);
                    portTop = Math.min(portTop, y);
                    portBottom = Math.max(portBottom, y);
                }
                case ANSWERED, REFUSED -> {
                    segment(gc, start, portX, y, colour, lane.both(), true, t, offset);
                    if (limited) {
                        segment(gc, portX + PORT_W, wallX, y, colour, lane.both(), true, t, offset + 0.3);
                        segment(gc, wallX, nginxX, y, colour, lane.both(), true, t, offset + 0.5);
                    } else {
                        segment(gc, portX + PORT_W, nginxX, y, colour, lane.both(), true, t, offset + 0.3);
                    }
                    if (lane.end() == End.REFUSED) {
                        double from = nginxX + NGINX_W;
                        path(gc, from, y, from + 26, y, QUIET, false, t, 0);
                        stop(gc, from + 22, y, KuboCard.RED);
                        text(gc, lane.code(), from + 34, y, KuboCard.RED);
                    } else {
                        answered.computeIfAbsent(lane.target(), key -> new ArrayList<>()).add(y);
                    }
                    portTop = Math.min(portTop, y);
                    portBottom = Math.max(portBottom, y);
                    nginxTop = Math.min(nginxTop, y);
                    nginxBottom = Math.max(nginxBottom, y);
                }
            }
        }

        // What answers, and the lanes into it.
        boolean alone = answered.size() == 1;
        int index = 0;
        for (Map.Entry<String, List<Double>> group : answered.entrySet()) {
            Target target = targets.get(group.getKey());
            List<Double> ys = group.getValue();
            double top = ys.get(0);
            double bottom = ys.get(ys.size() - 1);
            Upstream pool = draft.target() == SiteDraft.Target.UPSTREAM ? pool() : null;
            if (pool != null && !pool.servers().isEmpty()) {
                members(gc, pool, ys, nginxX + NGINX_W, targetX, targetW, t, h);
            } else {
                for (double y : ys) {
                    Lane lane = laneAt(lanes, y, first);
                    segment(gc, nginxX + NGINX_W, targetX, y, target.colour(), lane != null && lane.both(), true, t,
                            0.7 + index * 0.13);
                }
                double height = alone ? Math.max(42, bottom - top + 28) : bottom - top + 26;
                double middle = (top + bottom) / 2;
                answer(gc, targetX, middle - height / 2, targetW, height, target, height >= 40);
            }
            index++;
        }

        // The pillars, over the lanes.
        if (plainY >= 0) {
            box(gc, portX, plainY - 12, PORT_W, 24, KuboCard.AMBER, ":80", "");
        }
        if (portBottom >= 0) {
            Color colour = https ? KuboCard.GREEN : KuboCard.AMBER;
            double top = portTop - 13;
            double height = portBottom - portTop + 26;
            if (https) {
                // The lock inside the port: green with a certificate to show, red without one.
                boolean certificate = draft.certificate().strip().startsWith("/");
                box(gc, portX, top, PORT_W, height, colour, "", "");
                sign(gc, Glyph.Kind.LOCK, portX + 7, top + height / 2 - 6, 12,
                        certificate ? KuboCard.GREEN : KuboCard.RED);
                gc.setFont(LABEL);
                gc.setFill(TEXT);
                gc.setTextBaseline(VPos.CENTER);
                gc.fillText(":443", portX + 23, top + height / 2);
            } else {
                box(gc, portX, top, PORT_W, height, colour, ":80", "");
            }
        }
        if (limited && portBottom >= 0) {
            SiteDraft.RateLimit rate = draft.rateLimit();
            Color gate = rate == SiteDraft.RateLimit.TIGHT ? KuboCard.RED : rate == SiteDraft.RateLimit.STRICT
                    ? KuboCard.AMBER : KuboCard.CYAN;
            wall(gc, wallX, portTop - 14, portBottom + 14, gate, null, false);
            aligned(gc, rate.perSecond() + "/s", wallX, portTop - 24, gate, TextAlignment.CENTER);
        }
        if (nginxBottom >= 0) {
            double top = nginxTop - 15;
            double height = nginxBottom - nginxTop + 30;
            box(gc, nginxX, top, NGINX_W, height, KuboCard.CYAN, "nginx", "");
            if (draft.gzip()) {
                aligned(gc, "gzip", nginxX + NGINX_W / 2, top + height + 10, KuboCard.VIOLET,
                        TextAlignment.CENTER);
            }
        }
    }

    /** A stretch of a lane, with its travellers; both ways for a websocket. */
    private static void segment(GraphicsContext gc, double x1, double x2, double y, Color colour, boolean both,
                                boolean flowing, double t, double offset) {
        if (both) {
            path(gc, x1, y - 2.5, x2, y - 2.5, colour, flowing, t, offset);
            path(gc, x2, y + 2.5, x1, y + 2.5, colour, flowing, t, offset + 0.5);
        } else {
            path(gc, x1, y, x2, y, colour, flowing, t, offset);
        }
    }

    private static Lane laneAt(List<Lane> lanes, double y, double first) {
        int index = (int) Math.round((y - first) / ROW);
        return index >= 0 && index < lanes.size() ? lanes.get(index) : null;
    }

    /**
     * Where a request starts: what somebody types, the part that differs from lane to lane written brightest.
     *
     * @return where its line starts
     */
    private double origin(GraphicsContext gc, Lane lane, double y, double room) {
        double x = 16;
        if (lane.end() == End.LIMITED) {
            gc.setFill(KuboCard.RED);
            gc.fillOval(x + 3, y - 2.5, 5, 5);
            String words = Flow.fit(t("{0}/s from one address", draft.rateLimit().perSecond() + 1), room - 18,
                    charWidth);
            text(gc, words, x + 16, y, MUTED);
            return x + 16 + words.length() * charWidth + 10;
        }
        sign(gc, Glyph.Kind.GLOBE, x, y - 6, 12, lane.colour());
        boolean named = !draft.serverNames().isEmpty();
        String host = named ? draft.serverNames().get(0) : t("domain");
        double free = room - 18 - (lane.scheme().length() + lane.path().length()) * charWidth;
        host = Flow.fit(host, free, charWidth);
        double cx = x + 18;
        text(gc, lane.scheme(), cx, y, lane.colour());
        cx += lane.scheme().length() * charWidth;
        text(gc, host, cx, y, named ? MUTED : QUIET);
        cx += host.length() * charWidth;
        text(gc, lane.path(), cx, y, TEXT);
        cx += lane.path().length() * charWidth;
        return cx + 10;
    }

    /** The kinds of request this site answers, top to bottom. */
    private List<Lane> lanes(boolean https) {
        List<Lane> lanes = new ArrayList<>();
        String scheme = https ? "https://" : "http://";
        Color colour = https ? KuboCard.GREEN : KuboCard.AMBER;
        if (https) {
            lanes.add(new Lane("http://", "/", KuboCard.AMBER, End.SENT_BACK, "301", "", false));
        }
        SiteDraft.Target target = draft.target();
        String main = switch (target) {
            case PORT -> "program";
            case UPSTREAM -> "pool";
            case FILES -> "folder";
            case PHP -> "php";
        };
        lanes.add(new Lane(scheme, "/", colour, End.ANSWERED, "", main, false));
        switch (target) {
            case PORT, UPSTREAM -> {
                if (draft.websocket()) {
                    lanes.add(new Lane(https ? "wss://" : "ws://", "/", colour, End.ANSWERED, "", main, true));
                }
            }
            case FILES -> lanes.add(draft.singlePage()
                    ? new Lane(scheme, "/about", colour, End.ANSWERED, "", main, false)
                    : new Lane(scheme, "/about", colour, End.REFUSED, "404", "", false));
            case PHP -> {
                lanes.add(new Lane(scheme, "/style.css", colour, End.ANSWERED, "", "folder", false));
                lanes.add(new Lane(scheme, "/.env", colour, End.REFUSED, "403", "", false));
            }
        }
        if (draft.rateLimit().on()) {
            lanes.add(new Lane("", "", KuboCard.RED, End.LIMITED, "503", "", false));
        }
        return lanes;
    }

    private Map<String, Target> targets() {
        Map<String, Target> targets = new LinkedHashMap<>();
        String folder = draft.root().isBlank() ? t("a folder") : draft.root();
        targets.put("program", new Target(draft.port() > 0 ? "127.0.0.1:" + draft.port() : "127.0.0.1:?",
                t("a program"), Glyph.Kind.TERMINAL, KuboCard.CYAN));
        Upstream pool = pool();
        targets.put("pool", new Target(draft.upstream().isBlank() ? t("a pool") : draft.upstream(),
                pool == null || pool.method().isBlank() ? t("pool") : pool.method(), Glyph.Kind.SERVER,
                KuboCard.VIOLET));
        targets.put("folder", new Target(folder, draft.target() == SiteDraft.Target.PHP ? t("files")
                : "index.html", Glyph.Kind.FOLDER, KuboCard.GREEN));
        String socket = draft.socket().isBlank() ? "" : draft.socket().substring(draft.socket().lastIndexOf('/') + 1);
        targets.put("php", new Target("php-fpm", socket, Glyph.Kind.FILE, KuboCard.AMBER));
        return targets;
    }

    /** The pool the form names, when Nginx already has it. */
    private Upstream pool() {
        String name = draft.upstream().strip();
        return pools.stream().filter(pool -> pool.name().equals(name)).findFirst().orElse(null);
    }

    /** A pool Nginx already has, drawn as its servers: each lane fans out to every one that takes requests. */
    private void members(GraphicsContext gc, Upstream pool, List<Double> ys, double fromX, double x, double width,
                         double t, double h) {
        int shown = Math.min(3, pool.servers().size());
        double gap = 26;
        double middle = (ys.get(0) + ys.get(ys.size() - 1)) / 2;
        double top = middle - (shown - 1) * gap / 2;
        for (int i = 0; i < shown; i++) {
            Upstream.Member member = pool.servers().get(i);
            double y = top + i * gap;
            boolean takes = !member.down() && !member.backup();
            Color colour = takes ? KuboCard.VIOLET : QUIET;
            for (double from : ys) {
                path(gc, fromX, from, x, y, colour, takes, t, i * 0.27);
            }
            if (member.down()) {
                stop(gc, x - 12, y, KuboCard.RED);
            }
            box(gc, x, y - 11, width, 22, colour, member.address(), "");
        }
        String head = pool.name() + (pool.method().isBlank() ? "" : "  " + pool.method());
        text(gc, Flow.fit(head, width, charWidth), x, Math.max(20, top - 22), MUTED);
        if (pool.servers().size() > shown) {
            text(gc, "+" + (pool.servers().size() - shown), x, Math.min(h - 16, top + shown * gap - 4), QUIET);
        }
    }

    /** The box that answers: two lines when there is room, one when it shares the column. */
    private void answer(GraphicsContext gc, double x, double y, double width, double height, Target target,
                        boolean two) {
        if (two) {
            box(gc, x, y, width, height, target.colour(), target.name(), target.under());
            sign(gc, target.sign(), x + 8, y + 7, 12, target.colour());
            return;
        }
        box(gc, x, y, width, height, target.colour(), "", "");
        sign(gc, target.sign(), x + 8, y + height / 2 - 6, 12, target.colour());
        double room = width - 34;
        String name = Flow.fit(target.name(), room * 0.62, charWidth);
        text(gc, name, x + 26, y + height / 2, TEXT);
        String under = Flow.fit(target.under(), room - name.length() * charWidth - 8, charWidth);
        text(gc, under, x + 26 + name.length() * charWidth + 8, y + height / 2, MUTED);
    }

    private static void aligned(GraphicsContext gc, String words, double x, double y, Color colour,
                                TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
