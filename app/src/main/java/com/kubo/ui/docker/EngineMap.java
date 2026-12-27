package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.EngineCheck.Flaw;
import com.kubo.docker.EngineCommands.Runs;
import com.kubo.docker.EngineFile;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.docker.EngineHands.Part;
import com.kubo.ui.docker.EngineHands.View;
import com.kubo.ui.drawn.Crate;
import com.kubo.ui.drawn.DrawnMap;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

/** Docker itself drawn with what it gives to each container it makes from now on, and those it runs already with what they were given. */
final class EngineMap extends DrawnMap {

    private static final double DOCKER = 206;
    private static final double GAP = 74;
    private static final double OUT = 112;
    private static final double NEXT = 216;
    private static final double NOW = NEXT + 50;
    private static final double PAPER = 1.7;

    private View view;
    private EngineHands hands;
    private Strand down;
    private Strand gives;
    private double cabled = -1;

    void setHands(EngineHands hands) {
        this.hands = hands;
    }

    void show(View view) {
        this.view = view;
        paint();
    }

    @Override
    protected double content(double width) {
        return view == null ? 0 : TOP + NOW + (view.now().runs().isEmpty() ? 0 : 96);
    }

    private Runnable to(Part part) {
        return () -> hands.open(part);
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (view == null || w < 300) {
            return;
        }
        double up = -Math.round(offset());
        EngineFile file = view.file();
        List<String> mirrors = file.list("registry-mirrors");
        world(gc, up, t, true, cut(mirrors.isEmpty() ? t("images of docker hub") : t("{0} first", EngineWords.some(mirrors, "")), FineSigns.SAID,
                RIGHT - 80));
        head(gc, w, up);
        wall(gc, w, up + WALL, view.name(), EngineWords.many(file), t("text"), hands == null ? null : hands::text, true, 0);
        double all = Math.min(w, 1240);
        double y = Math.round(up + TOP + 8);
        double next = 60 + DOCKER + GAP;
        double wide = all - OUT - next;
        if (cabled != wide) {
            cabled = wide;
            down = Strand.bent(FineSigns.ROUND, TRUNK, WALL + 1, TRUNK, TOP + 8 + 60, 55, TOP + 8 + 60);
            gives = Strand.line(60 + DOCKER, TOP + 8 + 60, next - 5, TOP + 8 + 60);
        }
        gc.save();
        gc.translate(0, up);
        FineSigns.cable(gc, down, MapSigns.faded(MapSigns.AMBER, 0.85), 1.4);
        MapSigns.arrow(gc, 59, TOP + 8 + 60, 1, MapSigns.AMBER);
        FineSigns.cable(gc, gives, MapSigns.CYAN, 1.5);
        MapSigns.arrow(gc, next - 1, TOP + 8 + 60, 1, MapSigns.CYAN);
        gc.restore();
        docker(gc, 60, y);
        next(gc, next, y, wide);
        out(gc, next + wide, y + 44);
        now(gc, 60, y + NOW - 8, all - 60);
    }

    private void head(GraphicsContext gc, double w, double up) {
        boolean answers = view.now().answers();
        write(gc, "docker", RIGHT, up + 15, QUIET, FineSigns.SAID);
        if (answers) {
            double x = SAID + write(gc, view.now().version(), SAID, up + 15, TEXT, FineSigns.LINE) + 12;
            write(gc, EngineWords.runs(view.now()), x, up + 15, MUTED, FineSigns.SAID);
        }
        write(gc, Words.context("engine", "logs"), RIGHT, up + 41, QUIET, FineSigns.SAID);
        Log log = view.file().log();
        boolean hot = hands != null && hit(RIGHT - 4, up + 30, w - RIGHT, 22, to(Part.LOG));
        write(gc, cut(EngineWords.log(log), FineSigns.LINE, w - SAID), SAID, up + 41,
                hot ? Color.WHITE : view.file().limited() ? TEXT : MapSigns.AMBER, FineSigns.LINE);
        List<Flaw> flaws = view.flaws();
        faults(gc, w, up + 67, (int) flaws.stream().filter(Flaw::grave).count(), flaws.size(),
                flaws.size() == 1 ? EngineWords.said(flaws.get(0)) : "",
                hands == null ? null : to(Part.FLAWS));
    }

    private void docker(GraphicsContext gc, double x, double y) {
        EngineFile file = view.file();
        Crate.draw(gc, x, y, DOCKER, 120, MapSigns.HOUSE, Crate.Look.PLAIN, false);
        write(gc, "docker", x + 13, y + 20, TEXT, FineSigns.WHO);
        write(gc, view.now().version(), x + 13 + width("docker", FineSigns.WHO) + 9, y + 20, MUTED, FineSigns.LINE);
        double room = DOCKER - Crate.DOOR - 26;
        double at = y + 50;
        boolean hot = hands != null && hit(x + 6, at - 10, room + 14, 36, to(Part.GOES));
        write(gc, t("while it restarts"), x + 13, at, QUIET, FineSigns.SMALLEST);
        write(gc, cut(file.on(EngineFile.GOES_ON) ? t("containers go on") : t("containers stop"), FineSigns.SAID, room), x + 13, at + 16,
                hot ? Color.WHITE : TEXT, FineSigns.SAID);
        String root = file.word("data-root").isEmpty() ? "/var/lib/docker" : file.word("data-root");
        BoxSigns.disc(gc, x + 14, y + 138, 13, 13, FineSigns.VIOLET, false);
        write(gc, cut(root, FineSigns.SAID, DOCKER - 26), x + 34, y + 138, MapSigns.DIM, FineSigns.SAID);
    }

    /** What every container gets that is made from now on, unless its own file says otherwise. */
    private void next(GraphicsContext gc, double x, double y, double wide) {
        EngineFile file = view.file();
        Crate.draw(gc, x, y, wide, NEXT, MapSigns.CYAN, Crate.Look.OFF, false);
        write(gc, t("each new container"), x + 14, y + 20, TEXT, FineSigns.WHO);
        double left = x + 14;
        double room = wide - Crate.DOOR - 34;
        log(gc, left, y + 48, room);
        double at = y + 48 + 18 + LogPaper.TALL * PAPER + 30;
        row(gc, "dns", EngineWords.some(file.list("dns"), t("the one of the server")), file.list("dns").isEmpty(), left, at, room, Part.NAMES);
        if (at + 22 < y + NEXT - 8) {
            String pools = file.at("default-address-pools").isArray() && !file.at("default-address-pools").isEmpty()
                    ? file.at("default-address-pools").get(0).path("base").asText("") : file.word("bip");
            row(gc, t("addresses"), pools.isEmpty() ? t("docker chooses") : pools, pools.isEmpty(), left, at + 22, room, Part.OTHERS);
        }
    }

    private void row(GraphicsContext gc, String name, String said, boolean usual, double x, double y, double room, Part part) {
        boolean hot = hands != null && hit(x - 6, y - 10, room + 10, 20, to(part));
        write(gc, name, x, y, QUIET, FineSigns.SAID);
        write(gc, cut(said, FineSigns.LINE, room - 118), x + 118, y, hot ? Color.WHITE : usual ? MUTED : TEXT, FineSigns.LINE);
    }

    private void log(GraphicsContext gc, double x, double y, double room) {
        Log log = view.file().log();
        boolean hot = hands != null && hit(x - 6, y - 10, room + 10, LogPaper.TALL * PAPER + 30, to(Part.LOG));
        write(gc, Words.context("container", "log"), x, y, hot ? Color.WHITE : MapSigns.CYAN, FineSigns.STRONG);
        double top = y + 18;
        double wide = LogPaper.WIDE * PAPER;
        double middle = top + LogPaper.TALL * PAPER / 2;
        Double one = LogPaper.most(log);
        if (log != null && log.off()) {
            LogPaper.sheet(gc, x + 1, top, PAPER, FineSigns.DEAD, 0, false);
            write(gc, t("not kept"), x + wide + 14, middle, MUTED, FineSigns.PLAIN);
            return;
        }
        if (one == null) {
            boolean plain = LogPaper.plain(log);
            LogPaper.sheet(gc, x + 1, top, PAPER, plain ? MapSigns.AMBER : MapSigns.GREEN, plain ? 1 : 0, plain);
            write(gc, plain ? t("no limit") : log.driver(), x + wide + 14, middle, plain ? MapSigns.AMBER : TEXT, FineSigns.PLAIN);
            return;
        }
        int files = LogPaper.files(log);
        int shown = Math.min(files, (int) Math.max(1, Math.min(6, (room - 110) / (wide + 10))));
        for (int i = 0; i < shown; i++) {
            LogPaper.sheet(gc, x + 1 + i * (wide + 10), top, PAPER, MapSigns.GREEN, i == 0 ? 1 : i == 1 ? 0.35 : 0, false);
        }
        double words = x + 1 + shown * (wide + 10) + 6;
        write(gc, cut(t("{0} at most", BoxWords.whole((long) (one * files))), FineSigns.PLAIN, x + room - words), words, middle - 9, TEXT,
                FineSigns.PLAIN);
        write(gc, cut(files == 1 ? t("1 file") : t("{0} files", files), FineSigns.SAID, x + room - words), words, middle + 9, QUIET, FineSigns.SAID);
    }

    /** Whom its ports open to when they do not say. */
    private void out(GraphicsContext gc, double x, double y) {
        String at = view.file().opensAt();
        boolean all = at.isEmpty() || at.equals("0.0.0.0");
        Color colour = all ? MapSigns.AMBER : MapSigns.GREEN;
        boolean hot = hands != null && hit(x, y - 14, OUT, 62, to(Part.PORTS));
        gc.setFill(MapSigns.faded(colour, hot ? 0.4 : 0.14));
        gc.fillRect(x + 1, y - 9, 40, 18);
        gc.setStroke(colour);
        gc.setLineWidth(1.1);
        gc.strokeRect(x + 1.5, y - 8.5, 39, 17);
        String word = t("port");
        write(gc, word, x + 1 + (40 - width(word, FineSigns.SAID)) / 2, y, hot ? Color.WHITE : colour, FineSigns.SAID);
        line(gc, x + 41, Math.round(y), x + 74, Math.round(y), colour);
        MapSigns.arrow(gc, x + 79, Math.round(y), 1, colour);
        List<String> words = List.of(EngineWords.opens(view.file()).split(" (?=\\S+$)", 2));
        for (int i = 0; i < words.size(); i++) {
            write(gc, cut(words.get(i), FineSigns.SAID, OUT - 4), x + 5, y + 22 + i * 15, hot ? Color.WHITE : MapSigns.DIM, FineSigns.SAID);
        }
    }

    /** Those that run: they keep what they were made with. */
    private void now(GraphicsContext gc, double x, double y, double wide) {
        List<Runs> all = view.now().runs();
        if (all.isEmpty()) {
            return;
        }
        double at = x + write(gc, t("they run now"), x, y, MapSigns.CYAN, FineSigns.STRONG) + 12;
        write(gc, t("with the log they were made with"), at, y, QUIET, FineSigns.SAID);
        List<Runs> order = all.stream().sorted(java.util.Comparator.comparing((Runs one) -> !one.endless())
                .thenComparing(one -> one.driver().equals("none"))).toList();
        // Every one of them has its place, smaller when they are many.
        double step = Math.max(5, Math.min(19, Math.floor(wide / order.size())));
        double side = step - Math.min(5, Math.ceil(step / 4));
        for (int i = 0; i < Math.min(order.size(), Math.floor(wide / step)); i++) {
            Runs one = order.get(i);
            Color colour = one.endless() ? MapSigns.AMBER : one.driver().equals("none") ? FineSigns.DEAD : MapSigns.GREEN;
            gc.setFill(MapSigns.faded(colour, 0.16));
            gc.fillRect(x + i * step, y + 23 - side / 2, side, side);
            gc.setStroke(colour);
            gc.setLineWidth(1.1);
            gc.strokeRect(x + i * step + 0.5, y + 23.5 - side / 2, side - 1, side - 1);
        }
        List<String> endless = EngineWords.endless(view.now());
        if (endless.isEmpty()) {
            return;
        }
        double words = x + write(gc, endless.size() == 1 ? t("1 without a limit") : t("{0} without a limit", endless.size()), x, y + 48,
                MapSigns.AMBER, FineSigns.SAID) + 12;
        StringBuilder said = new StringBuilder(endless.get(0));
        for (int i = 1; i < endless.size(); i++) {
            String more = i + 1 < endless.size() ? " +" + (endless.size() - i - 1) : "";
            if (width(said + ", " + endless.get(i) + more, FineSigns.SAID) > wide - (words - x)) {
                said.append(" +").append(endless.size() - i);
                break;
            }
            said.append(", ").append(endless.get(i));
        }
        write(gc, cut(said.toString(), FineSigns.SAID, wide - (words - x)), words, y + 48, MapSigns.DIM, FineSigns.SAID);
    }
}
