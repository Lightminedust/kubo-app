package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Versions;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.LogDigest;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Way;
import com.kubo.model.server.ListeningPort.Exposure;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.shell.LogLine;
import com.kubo.ui.Earth;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;

/**
 * One container from top to bottom: who comes to it and by where, the network it is on, itself with what it takes, and what it calls
 * and keeps. What may be changed is changed on its own line, and what it says is under it.
 */
final class BoxRoute extends SideMap {

    /**
     * What is known of it.
     *
     * @param busy    the cores it kept busy, the last readings, negative where that is not known
     * @param digest  its log over a day, null while it is read
     * @param lines   the end of its log, null while it is read
     * @param moments what happened to it
     * @param logOpen its log is on the screen beside this: what happened takes its place here
     */
    record Seen(Yard yard, Box box, List<Trouble> troubles, double[] busy, Versions.Found found, LogDigest digest, List<JournalEntry> lines,
                List<Moment> moments, boolean logOpen) {
    }

    private record Act(String words, Color ink, Runnable act) {
    }

    private enum Sign { BOX, CHIP, DISC, FOLDER, PLUS }

    /** A line that leads to it, or that leaves from it. */
    private record Row(Sign sign, Box box, String chip, Color colour, String name, String said, Color ink, List<Act> acts, Runnable open,
                       boolean faint, boolean light) {
    }

    private static final double X = 20;
    private static final double IN = 26;
    private static final double OUT = 24;
    private static final double BLOCK = 112;
    private static final double LINE = 17;
    private static final int MOST_PORTS = 5;
    private static final int FEWEST = 2;
    private static final int MOST = 14;
    private static final Color SHADE = Color.web("#101019");

    private Seen seen;
    private YardHands hands;
    private List<Row> ins = List.of();
    private List<Row> outs = List.of();
    private List<Way> names = List.of();
    private boolean outside;

    void setHands(YardHands hands) {
        this.hands = hands;
    }

    void show(Seen now) {
        boolean other = seen == null || now == null || !seen.box().id().equals(now.box().id());
        seen = now;
        if (now != null) {
            names = now.yard().ways(now.box().name());
            outside = !names.isEmpty() || now.box().runs() && now.box().doors().stream().anyMatch(port -> port.exposure() == Exposure.PUBLIC);
            ins = ins();
            outs = outs();
        }
        if (other) {
            scrollTo(0);
        }
        paint();
    }

    private Runnable can(Runnable act) {
        return hands == null ? null : act;
    }

    // What leads to it

    private List<Row> ins() {
        Yard yard = seen.yard();
        Box box = seen.box();
        List<Row> rows = new ArrayList<>();
        for (BoxTalks.Call call : yard.talks().to(box.name())) {
            Box from = yard.named(call.from());
            if (from == null) {
                continue;
            }
            rows.add(new Row(Sign.BOX, from, "", BoxWords.colour(from), named(from), connections(call.open(), call.waiting()), MUTED,
                    call.port() > 0 ? List.of(new Act(t("port {0}", String.valueOf(call.port())), QUIET, null)) : List.of(),
                    can(() -> hands.open(from)), call.open() == 0, call.open() > 0));
        }
        rows.sort(Comparator.comparing(Row::faint));
        List<PortMapping> ports = new ArrayList<>(box.doors());
        ports.sort(Comparator.comparing((PortMapping port) -> YardPlan.reach(yard, port)).thenComparing(PortMapping::hostPort));
        boolean runs = box.runs() || box.broken();
        for (int i = 0; i < ports.size(); i++) {
            if (i == MOST_PORTS - 1 && ports.size() > MOST_PORTS) {
                rows.add(new Row(Sign.CHIP, null, "+" + (ports.size() - i), MUTED, "", t("more ports"), QUIET, List.of(new Act(t("see"), MUTED,
                        can(() -> hands.settings(box)))), can(() -> hands.settings(box)), true, false));
                break;
            }
            PortMapping port = ports.get(i);
            YardPlan.Reach reach = YardPlan.reach(yard, port);
            String inside = port.containerPort() == port.hostPort() ? "" : " → " + port.containerPort();
            String udp = port.protocol().equals("tcp") ? "" : " " + port.protocol();
            rows.add(new Row(Sign.CHIP, null, String.valueOf(port.hostPort()), runs ? DockerMap.colour(reach) : QUIET, "",
                    BoxWords.reach(yard, port) + inside + udp, reach == YardPlan.Reach.AROUND ? FineSigns.FAULT : MUTED,
                    List.of(new Act(Words.context("port", "close"), MUTED, can(() -> hands.door(box, port)))), can(() -> hands.door(box, port)),
                    reach == YardPlan.Reach.HERE || !runs, false));
        }
        if (box.facts().rights().onHostNetwork()) {
            rows.add(new Row(Sign.PLUS, null, "", QUIET, "", t("it opens its ports on the server itself"), QUIET, List.of(), null, true, false));
        } else {
            rows.add(new Row(Sign.PLUS, null, "", QUIET, "", t("open a port"), MUTED, List.of(), can(() -> hands.openPort(box)), true, false));
        }
        return rows;
    }

    private String named(Box other) {
        return other.stack().equals(seen.box().stack()) || other.stack().isEmpty() ? other.called() : other.stack() + " " + other.called();
    }

    private static String connections(int open, int waiting) {
        return open == 1 ? t("1 connection") : open > 1 ? t("{0} connections", open) : waiting > 0 ? t("nobody answers") : t("no connection now");
    }

    // What it calls and keeps

    private List<Row> outs() {
        Yard yard = seen.yard();
        Box box = seen.box();
        List<Row> rows = new ArrayList<>();
        for (BoxTalks.Call call : yard.talks().of(box.name())) {
            Box to = yard.named(call.to());
            boolean cut = call.open() == 0 && (call.waiting() > 0 || to != null && !to.runs());
            rows.add(new Row(call.port() > 0 ? Sign.CHIP : Sign.BOX, to, String.valueOf(call.port()), cut ? FineSigns.FAULT : MapSigns.GREEN,
                    to == null ? call.to() : named(to), connections(call.open(), cut ? 1 : 0), cut ? FineSigns.FAULT : MUTED, List.of(),
                    to == null ? null : can(() -> hands.open(to)), call.open() == 0, call.open() > 0));
        }
        rows.sort(Comparator.comparing(Row::faint));
        List<BoxTalks.Away> away = yard.talks().away().stream().filter(one -> one.from().equals(box.name()))
                .sorted(Comparator.comparingInt((BoxTalks.Away one) -> -one.open())).toList();
        for (BoxTalks.Away one : away.subList(0, Math.min(4, away.size()))) {
            boolean cut = one.open() == 0 && one.waiting() > 0;
            Color colour = cut ? FineSigns.FAULT : one.here() ? MapSigns.CYAN : MapSigns.MAGENTA;
            rows.add(new Row(Sign.CHIP, null, String.valueOf(one.port()), colour, one.here() ? t("this server") : one.address(),
                    connections(one.open(), one.waiting()), cut ? FineSigns.FAULT : MUTED, List.of(), null, false, one.open() > 0));
        }
        if (away.size() > 4) {
            rows.add(new Row(Sign.PLUS, null, "", QUIET, "", t("{0} more addresses", away.size() - 4), QUIET, List.of(), null, true, false));
        }
        for (Mount mount : box.data()) {
            rows.add(keeps(yard, box, mount));
        }
        rows.add(new Row(Sign.PLUS, null, "", QUIET, "", t("give more"), MUTED, List.of(), can(() -> hands.give(box)), true, false));
        return rows;
    }

    private Row keeps(Yard yard, Box box, Mount mount) {
        boolean socket = mount.source().endsWith("/docker.sock");
        long size = mount.isBind() ? -1 : yard.size(mount.volume());
        String said = socket ? t("commands docker") : !mount.readWrite() ? t("read only") : size >= 0 ? BoxWords.size(size) : "";
        List<Act> acts = new ArrayList<>();
        if (!socket) {
            if (mount.readWrite()) {
                acts.add(new Act(Words.context("data", "save"), MUTED, can(() -> hands.data(box, mount))));
            }
            if (box.runs()) {
                acts.add(new Act(t("browse"), MUTED, can(() -> hands.files(box, mount.destination()))));
            }
        }
        Color colour = mount.isNameless() || socket ? MapSigns.AMBER : FineSigns.VIOLET;
        String name = mount.isBind() ? place(box, mount.source()) : mount.isNameless() ? t("no name") : BoxStore.name(mount, box.stack());
        return new Row(mount.isBind() ? Sign.FOLDER : Sign.DISC, null, "", colour, name, said, socket ? MapSigns.AMBER : MUTED, acts,
                socket ? null : can(() -> hands.data(box, mount)), false, false);
    }

    /** A folder of the stack as its file writes it: ./conf. */
    private static String place(Box box, String source) {
        String folder = box.facts().place().folder();
        return !folder.isEmpty() && source.startsWith(folder + "/") ? "." + source.substring(folder.length()) : source;
    }

    // How tall it is

    private List<Trouble> told() {
        return seen.troubles().subList(0, Math.min(2, seen.troubles().size()));
    }

    /** What is wrong with it, one line or two. */
    private List<String> words(Trouble trouble) {
        String said = BoxWords.said(trouble, seen.yard());
        String detail = BoxWords.detail(trouble, seen.yard());
        // How it is says as much already, on the line over this one.
        boolean known = switch (trouble.kind()) {
            case AGAIN, UNWELL, ENDED, SLOW, KILLED -> !BoxWords.state(seen.yard(), seen.box()).isEmpty();
            default -> false;
        };
        String words = detail.isEmpty() ? said : known && trouble.kind() != Trouble.Kind.KILLED ? detail : said + ", " + detail;
        return wrapped(words, FineSigns.LINE, getWidth() - width(BoxWords.cure(trouble), FineSigns.SAID) - 14, 2, " :/,");
    }

    /** From the top to the middle of the first line that leads to it. */
    private double first() {
        double y = 25 + 24;
        for (Trouble trouble : told()) {
            y += words(trouble).size() > 1 ? 36 : 21;
        }
        return y + (outside ? 32 + 41 : 31);
    }

    private double network() {
        return first() + (ins.size() - 1) * IN + 27;
    }

    private double block() {
        return network() + Math.max(0, seen.box().facts().plugs().size() - 1) * 22 + 24;
    }

    /** To the heading of what it says. */
    private double under() {
        return block() + BLOCK + 21 + (outs.size() - 1) * OUT + 28;
    }

    private int lines(double h) {
        double room = h - under() - 26;
        return (int) Math.max(FEWEST, Math.min(MOST, Math.floor(room / LINE)));
    }

    @Override
    protected double content(double width) {
        return seen == null ? 0 : under() + 26 + lines(getHeight()) * LINE;
    }

    // Drawing

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (seen == null) {
            return;
        }
        double up = -Math.round(offset());
        title(gc, w, up);
        ways(gc, w, up, t);
        networks(gc, w, up);
        block(gc, w, up + block());
        outs(gc, w, up, t);
        if (seen.logOpen()) {
            moments(gc, w, h, up + under());
        } else {
            log(gc, w, h, up + under());
        }
    }

    private void title(GraphicsContext gc, double w, double up) {
        Box box = seen.box();
        double y = up + 8;
        String since = since(box);
        double right = w - (since.isEmpty() ? 0 : writeTo(gc, since, w, y, MUTED, FineSigns.LINE) + 14);
        String state = state(box);
        double states = width(state, FineSigns.PLAIN) + 12;
        double stack = box.stack().isEmpty() ? 0 : width(fit(box.stack(), FineSigns.PLAIN, 90), FineSigns.PLAIN) + 10;
        String name = cut(box.called(), FineSigns.TITLE, right - states - stack);
        double x = write(gc, name, 0, y, MapSigns.CYAN, FineSigns.TITLE) + 10;
        if (stack > 0) {
            boolean hot = hands != null && hit(x - 4, y - 11, stack, 22, () -> hands.stack(box.stack()));
            write(gc, fit(box.stack(), FineSigns.PLAIN, 90), x, y + 1, hot ? TEXT : QUIET, FineSigns.PLAIN);
            x += stack + 2;
        }
        write(gc, state, x, y + 1, ink(box), FineSigns.PLAIN);
        line(gc, 0, y + 18, w, y + 18, FineSigns.HAIR);
        double at = up + 25 + 21;
        for (Trouble trouble : told()) {
            wordTo(gc, BoxWords.cure(trouble), w, at, MapSigns.DIM, can(() -> hands.cure(trouble)));
            List<String> words = words(trouble);
            for (int i = 0; i < words.size(); i++) {
                write(gc, words.get(i), 0, at + i * 15, BoxWords.ink(trouble), FineSigns.LINE);
            }
            at += words.size() > 1 ? 36 : 21;
        }
        links(gc, w, at + 1);
    }

    /** Where else it can be looked at. */
    private void links(GraphicsContext gc, double w, double y) {
        Box box = seen.box();
        double x = 0;
        List<Act> all = new ArrayList<>();
        if (!box.stack().isEmpty()) {
            all.add(new Act(t("its stack"), MUTED, can(() -> hands.stack(box.stack()))));
        }
        if (box.runs()) {
            all.add(new Act(t("its files"), MUTED, can(() -> hands.files(box, null))));
        }
        Runnable code = hands == null ? null : hands.code(box);
        if (code != null) {
            all.add(new Act(t("its code"), MUTED, code));
        }
        Runnable database = hands == null ? null : hands.database(box);
        if (database != null) {
            all.add(new Act(t("open the database"), MapSigns.CYAN, database));
        }
        for (Act one : all) {
            if (x + width(one.words(), FineSigns.SAID) <= w) {
                x += word(gc, one.words(), x, y, one.ink(), FineSigns.SAID, one.act()) + 16;
            }
        }
    }

    private String state(Box box) {
        String said = BoxWords.state(seen.yard(), box);
        return !said.isEmpty() ? said : box.container().health() == Health.HEALTHY ? Words.context("container", "healthy")
                : Words.context("container", "runs");
    }

    private Color ink(Box box) {
        Color colour = BoxWords.colour(box);
        return colour == BoxSigns.OFF ? MUTED : colour;
    }

    private String since(Box box) {
        BoxFacts.Life life = box.facts().life();
        if (box.runs()) {
            return life.started() == null ? "" : Words.context("lasting", "since {0}", BoxWords.lasted(life.started(), seen.yard().at()));
        }
        return life.finished() == null ? "" : t("{0} ago", BoxWords.lasted(life.finished(), seen.yard().at()));
    }

    /** The internet, or whoever is on the same network, and each line that leads to it. */
    private void ways(GraphicsContext gc, double w, double up, double t) {
        Yard yard = seen.yard();
        boolean home = !yard.around().addresses().isEmpty() && !yard.around().onInternet();
        Color world = home ? MapSigns.CYAN : MapSigns.MAGENTA;
        double a = up + first();
        double net = up + network();
        double from = a - 14;
        if (outside) {
            double g = a - 41;
            from = g + 16;
            strand(gc, from, net - 10, MapSigns.faded(world, 0.8));
            if (home) {
                BoxSigns.hub(gc, X, g, 15, world);
            } else {
                Earth.draw(gc, X, g, 16, t, world);
            }
            int here = yard.talks().came().stream().filter(one -> one.to().equals(seen.box().name())).mapToInt(BoxTalks.Came::open).sum();
            double x = X + 26 + write(gc, home ? t("your network") : t("internet"), X + 26, g - (names.isEmpty() ? 0 : 7), world, NAME) + 10;
            if (here > 0) {
                write(gc, connections(here, 0), x, g - (names.isEmpty() ? 0 : 7), MUTED, FineSigns.SAID);
            }
            addresses(gc, w, g + 8);
        } else {
            strand(gc, from, net - 10, MapSigns.faded(MapSigns.CYAN, 0.6));
        }
        for (int i = 0; i < ins.size(); i++) {
            row(gc, ins.get(i), w, a + i * IN, t, true);
        }
    }

    private static void strand(GraphicsContext gc, double from, double to, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.5);
        gc.strokeLine(X, from, X, to);
    }

    private void addresses(GraphicsContext gc, double w, double y) {
        double x = X + 26;
        for (int i = 0; i < names.size(); i++) {
            Way one = names.get(i);
            double wide = width(one.host(), FineSigns.SAID);
            if (x + wide > w - (i < names.size() - 1 ? 30 : 0)) {
                write(gc, i == 0 ? cut(one.host(), FineSigns.SAID, w - x) : "+" + (names.size() - i), x, y, QUIET, FineSigns.SAID);
                return;
            }
            x += word(gc, one.host(), x, y, MapSigns.DIM, FineSigns.SAID, one.opens() ? can(() -> hands.visit(one)) : null) + 12;
        }
        if (!names.isEmpty() && !names.get(0).by().isEmpty()) {
            String by = t("through {0}", names.get(0).by());
            if (x + width(by, FineSigns.SAID) <= w) {
                write(gc, by, x, y, QUIET, FineSigns.SAID);
            }
        }
    }

    /** @param in whether it comes before the container, where the lines hang from the internet, or after it */
    private void row(GraphicsContext gc, Row row, double w, double y, double t, boolean in) {
        boolean hot = row.open() != null && hit(X + 14, y - 11, w - X - 14, 22, row.open());
        double x = X + 19;
        double words = in ? row.sign() == Sign.BOX ? X + 62 : X + 68 : X + 74;
        if (row.sign() == Sign.PLUS) {
            FineSigns.plus(gc, in ? X + 28 : X + 40, y, hot ? TEXT : QUIET);
            write(gc, row.said(), words, y, hot ? TEXT : row.ink(), FineSigns.LINE);
            return;
        }
        double end = row.sign() == Sign.BOX || row.sign() == Sign.CHIP ? X + 15 : X + 26;
        gc.setLineDashes(row.faint() ? new double[]{2, 4} : new double[0]);
        FineSigns.hook(gc, X, y - 9, y, end, MapSigns.faded(row.colour(), row.faint() ? 0.8 : 1), 1.3);
        gc.setLineDashes();
        if (!in) {
            MapSigns.arrow(gc, end + 4, y, 1, row.colour());
        }
        if (row.light()) {
            Flow.light(gc, Strand.bent(8, X, y - 22, X, y, end, y), row.colour(), 1, t, Math.abs(y * 0.017) % 1);
        }
        switch (row.sign()) {
            case BOX -> BoxSigns.small(gc, x, y, row.colour(), row.box() == null ? 0 : BoxWords.share(seen.yard(), row.box()),
                    row.box() == null ? BoxSigns.Look.PLAIN : BoxWords.look(row.box(), hot));
            case CHIP -> FineSigns.chip(gc, x, y, 42, 20, row.chip(), row.colour(), hot);
            case DISC -> BoxSigns.disc(gc, X + 33, y, row.colour());
            default -> FineSigns.folder(gc, X + 33, y, row.colour());
        }
        double right = w;
        List<Act> acts = row.acts();
        for (int i = acts.size() - 1; i >= 0; i--) {
            Act one = acts.get(i);
            right -= wordTo(gc, one.words(), right, y, one.ink(), one.act()) + 14;
        }
        double said = width(row.said(), FineSigns.SAID);
        if (!row.name().isEmpty()) {
            // The end of a path says more than its start.
            String name = row.sign() == Sign.FOLDER ? DockerMap.tail(row.name(), FineSigns.PLAIN, right - words - (said > 0 ? said + 10 : 0))
                    : cut(row.name(), FineSigns.PLAIN, right - words - (said > 0 ? said + 10 : 0));
            words += write(gc, name, words, y, hot ? Color.WHITE : TEXT, FineSigns.PLAIN) + 10;
        }
        write(gc, cut(row.said(), FineSigns.SAID, right - words), words, y, row.ink(), FineSigns.SAID);
    }

    private void networks(GraphicsContext gc, double w, double up) {
        Box box = seen.box();
        double y = up + network();
        List<BoxFacts.Plug> plugs = box.facts().plugs();
        boolean host = box.facts().rights().onHostNetwork();
        strand(gc, y, up + block(), MapSigns.faded(MapSigns.CYAN, 0.9));
        BoxFacts.Plug first = plugs.isEmpty() ? null : plugs.get(0);
        String name = host ? t("the server's own network") : first == null ? t("no network") : first.network();
        double right = w;
        if (!host) {
            right -= wordTo(gc, t("plug"), w, y, MUTED, can(() -> hands.plug(box))) + 12;
            if (plugs.size() > 1) {
                right -= wordTo(gc, t("unplug"), right, y, MUTED, can(() -> hands.unplug(box, first.network()))) + 12;
            }
        }
        double x = X + 26;
        boolean hot = first != null && !host && hands != null && hit(X - 12, y - 12, width(name, NAME) + 42, 24, () ->
                hands.network(first.network()));
        x += write(gc, cut(name, NAME, right - x), x, y, hot ? Color.WHITE : MapSigns.CYAN, NAME) + 10;
        if (first != null && !first.address().isEmpty() && x + width(first.address(), FineSigns.SAID) < right) {
            x += write(gc, first.address(), x, y, QUIET, FineSigns.SAID) + 10;
        }
        line(gc, 0, y, X - 15, y, FineSigns.WALL);
        if (right - x > 10) {
            line(gc, x, y, right, y, FineSigns.WALL);
        }
        BoxSigns.hub(gc, X, y, 10, MapSigns.CYAN);
        for (int i = 1; i < plugs.size(); i++) {
            BoxFacts.Plug plug = plugs.get(i);
            double at = y + i * 22;
            BoxSigns.hub(gc, X, at, 7, MapSigns.CYAN);
            double end = w - wordTo(gc, t("unplug"), w, at, MUTED, can(() -> hands.unplug(box, plug.network()))) - 12;
            boolean on = hands != null && hit(X - 8, at - 10, end - X, 20, () -> hands.network(plug.network()));
            double its = X + 26 + write(gc, cut(plug.network(), FineSigns.LINE, end - X - 26), X + 26, at, on ? Color.WHITE : MapSigns.CYAN,
                    FineSigns.LINE) + 10;
            if (its + width(plug.address(), FineSigns.SAID) < end) {
                write(gc, plug.address(), its, at, QUIET, FineSigns.SAID);
            }
        }
    }

    // Itself

    private void block(GraphicsContext gc, double w, double p) {
        Box box = seen.box();
        BoxFacts facts = box.facts();
        gc.setFill(SHADE);
        gc.fillRoundRect(-6, p, w + 12, BLOCK, 6, 6);
        Color colour = BoxWords.colour(box);
        BoxSigns.box(gc, 1, p + 34, 78, 48, colour, BoxWords.share(seen.yard(), box), BoxWords.look(box, box.runs()), BoxSigns.Cut.BIG);
        double x = 94;
        double y = p + 16;
        double end = x + write(gc, cut(box.called(), FineSigns.WHO, w - x - 90), x, y, TEXT, FineSigns.WHO) + 11;
        double right = w;
        if (facts.rights().privileged()) {
            right -= writeTo(gc, t("every right on the server"), w, y, MapSigns.AMBER, FineSigns.SAID) + 10;
        }
        String id = box.container().shortId() + (facts.rights().user().isEmpty() ? "" : "  " + t("as {0}", facts.rights().user()));
        write(gc, cut(id, FineSigns.SAID, right - end), end, y, QUIET, FineSigns.SAID);
        image(gc, box, x, p + 35, w);
        words(gc, box, x, p + 54, w);
        if (box.container().state().isRunning() && box.container().state() != ContainerState.RESTARTING) {
            memory(gc, box, p + 80, w);
            cores(gc, p + 100, w);
        } else {
            ended(gc, box, p + 80);
        }
    }

    private void image(GraphicsContext gc, Box box, double x, double y, double w) {
        Versions.Found found = seen.found();
        String fresh = found == null ? "" : found.to() != null ? t("go to {0}", found.tag()) : !found.leap().isEmpty() ? t("{0} is out", found.leap())
                : "";
        double right = w;
        if (!fresh.isEmpty()) {
            Color ink = found.to() != null ? FineSigns.VIOLET : MUTED;
            right -= wordTo(gc, fresh, w, y, ink, can(() -> hands.update(box))) + 9;
            if (found.to() != null) {
                BoxSigns.newer(gc, right, y, FineSigns.VIOLET);
            }
            right -= 14;
        }
        String runs = (BoxWords.program(box.facts().image()) + " " + box.version()).strip();
        word(gc, cut(runs, FineSigns.SAID, right - x), x, y, MapSigns.DIM, FineSigns.SAID, can(() -> hands.update(box)));
    }

    /** What it is set to, each a way to change it. */
    private void words(GraphicsContext gc, Box box, double x, double y, double w) {
        BoxFacts facts = box.facts();
        boolean back = facts.life().comesBack();
        List<Act> all = new ArrayList<>();
        all.add(new Act(back ? facts.life().restarts() > 0 && box.runs() ? t("came back {0} times", facts.life().restarts())
                : Words.context("container", "comes back")
                : Words.context("container", "stays off"), back ? MapSigns.DIM : MapSigns.AMBER, can(() -> hands.settings(box))));
        boolean limited = facts.rights().memory() > 0 && facts.rights().memory() < seen.yard().machine().memory() || facts.rights().cores() > 0;
        all.add(new Act(limited ? t("limited") : t("no limit"), MapSigns.DIM, can(() -> hands.settings(box))));
        if (facts.variables() > 0) {
            all.add(new Act(facts.variables() == 1 ? t("1 variable") : t("{0} variables", facts.variables()), MapSigns.DIM,
                    can(() -> hands.variables(box))));
        }
        for (Act one : all) {
            if (x + width(one.words(), FineSigns.SAID) <= w) {
                x += word(gc, one.words(), x, y, one.ink(), FineSigns.SAID, one.act()) + 15;
            }
        }
    }

    private void memory(GraphicsContext gc, Box box, double y, double w) {
        long limit = box.facts().rights().memory();
        long all = seen.yard().machine().memory();
        boolean limited = limit > 0 && limit < all;
        write(gc, t("memory"), 0, y, MUTED, FineSigns.SAID);
        String said = limited ? of(box.memory(), limit) : BoxWords.size(box.memory());
        double wide = 34 * 6;
        Color colour = limited && box.memory() > limit * 0.9 ? FineSigns.FAULT : MapSigns.GREEN;
        BoxSigns.ribs(gc, 58, y - 6.5, wide, 13, List.of(new BoxSigns.Part(box.memory(), colour, 1, "", MUTED, false)), limited ? limit : all, 6);
        writeTo(gc, said, w, y, TEXT, FineSigns.SAID);
    }

    /** 1.1 of 1.9 GB, or 512 MB of 1.9 GB. */
    static String of(long part, long whole) {
        String[] a = BoxWords.size(part).split(" ", 2);
        String b = BoxWords.size(whole);
        return t("{0} of {1}", a.length == 2 && b.endsWith(" " + a[1]) ? a[0] : String.join(" ", a), b);
    }

    private void cores(GraphicsContext gc, double y, double w) {
        write(gc, t("cores"), 0, y, MUTED, FineSigns.SAID);
        double[] busy = seen.busy();
        double most = 0.25;
        for (double one : busy) {
            most = Math.max(most, one);
        }
        for (int i = 0; i < busy.length; i++) {
            double tall = busy[i] < 0 ? 0 : Math.max(1.5, 13 * busy[i] / most);
            gc.setFill(MapSigns.faded(MapSigns.GREEN, i == busy.length - 1 ? 1 : 0.6));
            gc.fillRect(58 + (51 - busy.length + i) * 4, y + 6.5 - tall, 2.6, tall);
        }
        double now = seen.box().cores();
        writeTo(gc, now < 0 ? t("reading") : BoxWords.cores(now) + (now < 0.995 ? "" : " " + t("cores")), w, y, now < 0 ? QUIET : TEXT,
                FineSigns.SAID);
    }

    /** What is left of one that does not run. */
    private void ended(GraphicsContext gc, Box box, double y) {
        BoxFacts.Life life = box.facts().life();
        String said = box.container().state() == ContainerState.CREATED ? t("it was made and never started") : life.finished() == null
                ? DockerWords.state(box.container().state()) : t("ended {0} ago, code {1}", BoxWords.lasted(life.finished(), seen.yard().at()),
                life.exitCode());
        write(gc, said, 0, y, MUTED, FineSigns.SAID);
        if (!life.error().isEmpty()) {
            write(gc, cut(life.error(), FineSigns.SAID, getWidth()), 0, y + 20, FineSigns.FAULT, FineSigns.SAID);
        }
    }

    private void outs(GraphicsContext gc, double w, double up, double t) {
        double b = up + block() + BLOCK + 21;
        if (outs.size() > 1) {
            Color colour = outs.get(0).colour();
            strand(gc, up + block() + BLOCK, b + (outs.size() - 2) * OUT - 9, MapSigns.faded(colour, 0.8));
        }
        for (int i = 0; i < outs.size(); i++) {
            row(gc, outs.get(i), w, b + i * OUT, t, false);
        }
    }

    // What it says, what happened to it

    private void log(GraphicsContext gc, double w, double h, double y) {
        Box box = seen.box();
        double x = write(gc, Words.context("container", "log"), 0, y, MapSigns.CYAN, NAME) + 14;
        double right = w - wordTo(gc, t("everything"), w, y, MUTED, can(() -> hands.log(box))) - 14;
        long size = seen.yard().around().logs().getOrDefault(box.id(), 0L);
        if (size > 100_000_000L) {
            right -= wordTo(gc, t("empty {0}", BoxWords.size(size)), right, y, MapSigns.AMBER, can(() -> hands.emptyLog(box))) + 14;
        }
        if (seen.digest() != null) {
            hours(gc, seen.digest(), seen.yard().at(), x, y + 6, Math.min(190, right - x));
        }
        line(gc, 0, y + 15, w, y + 15, FineSigns.HAIR);
        double at = y + 31;
        if (seen.lines() == null) {
            write(gc, t("reading"), 0, at, QUIET, FineSigns.SAID);
            return;
        }
        if (seen.lines().isEmpty()) {
            write(gc, t("nothing written"), 0, at, QUIET, FineSigns.SAID);
            return;
        }
        int many = Math.min(lines(h), seen.lines().size());
        for (JournalEntry one : seen.lines().subList(seen.lines().size() - many, seen.lines().size())) {
            double from = one.time().isEmpty() ? 0 : write(gc, one.time(), 0, at, QUIET, FineSigns.SAID) + 9;
            write(gc, cut(one.message().replace('\t', ' '), FineSigns.SAID, w - from), from, at, ink(one.level()), FineSigns.SAID);
            at += LINE;
        }
        if (hands != null) {
            hit(0, y + 18, w, many * LINE + 4, () -> hands.log(box));
        }
    }

    static Color ink(LogLine.Level level) {
        return switch (level) {
            case ERROR -> FineSigns.FAULT;
            case WARN -> MapSigns.AMBER;
            default -> MapSigns.DIM;
        };
    }

    /** A day of it, how much it wrote and how much of that was errors. */
    private static void hours(GraphicsContext gc, LogDigest digest, Instant now, double x, double bottom, double wide) {
        int bars = (int) Math.floor(wide / 4);
        if (bars < 12 || digest.slots().isEmpty()) {
            return;
        }
        int[][] day = digest.day(now, bars);
        int[] lines = day[0];
        int[] errors = day[1];
        double most = 1;
        for (int one : lines) {
            most = Math.max(most, one);
        }
        for (int i = 0; i < bars; i++) {
            double tall = lines[i] == 0 ? 0 : Math.max(2, 13 * Math.sqrt(lines[i] / most));
            gc.setFill(MapSigns.faded(MapSigns.CYAN, 0.45));
            gc.fillRect(x + i * 4, bottom - tall, 3, tall);
            if (errors[i] > 0) {
                double red = Math.max(2, tall * errors[i] / lines[i]);
                gc.setFill(MapSigns.ALERT);
                gc.fillRect(x + i * 4, bottom - red, 3, red);
            }
        }
    }

    private void moments(GraphicsContext gc, double w, double h, double y) {
        moments(gc, seen.moments(), seen.yard(), w, y, lines(h), can(() -> hands.past(seen.box())));
    }

    @Override
    protected boolean menu(MouseEvent event) {
        if (seen == null || hands == null) {
            return false;
        }
        hands.menu(seen.box(), new double[]{event.getScreenX(), event.getScreenY()});
        return true;
    }
}
