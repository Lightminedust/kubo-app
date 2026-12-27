package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.kubernetes.Kube;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * A cluster as it is woven: a thread down for each machine, a thread across for each thing that runs, and a pod
 * where the two cross. Each pod is as full as its memory limit is. What is reached from outside gets its light from
 * the right, where its address is written; an address with no pod behind it stops on a cross. Pods no machine takes
 * stand apart, on no thread.
 */
final class ClusterLoom extends ClickMap {

    private static final double HEAD = 132;
    private static final double ROW = 42;
    private static final double SPACE = 32;
    private static final double POD_W = 9;
    private static final double POD_H = 18;

    /** What a click asks for. */
    interface Picks {
        void strand(Kube.Strand strand);

        void pod(Kube.Pod pod);

        void node(Kube.Node node);
    }

    /** A machine, or the name of one the account may not read. */
    private record Column(String name, Kube.Node node) {
    }

    /** One line of the drawing: a namespace, or something that runs in it. */
    private record Line(String namespace, Kube.Strand strand) {
    }

    private final Picks picks;
    private final Set<String> flipped = new HashSet<>();
    private Kube.Cluster cluster;
    private List<Kube.Strand> strands = List.of();
    private Map<String, List<Kube.Strand>> spaces = Map.of();
    private List<Column> columns = List.of();
    private List<Line> lines = List.of();
    private boolean nowhere;
    private boolean outside;
    private String filter = "";
    private String strandKey = "";
    private String podKey = "";
    private String nodeName = "";
    private boolean light = true;

    ClusterLoom(Picks picks) {
        super(true);
        this.picks = picks;
    }

    void show(Kube.Cluster cluster, List<Kube.Strand> strands, String filter) {
        this.cluster = cluster;
        this.filter = filter.strip().toLowerCase(Locale.ROOT);
        this.strands = strands;
        List<Column> columns = new ArrayList<>();
        cluster.nodes().stream().sorted(java.util.Comparator.comparing((Kube.Node one) -> one.roles().isEmpty())
                .thenComparing(Kube.Node::name)).forEach(one -> columns.add(new Column(one.name(), one)));
        cluster.pods().stream().map(Kube.Pod::node).filter(name -> !name.isEmpty()
                && columns.stream().noneMatch(one -> one.name().equals(name))).distinct().sorted()
                .forEach(name -> columns.add(new Column(name, null)));
        this.columns = columns;
        nowhere = cluster.pods().stream().anyMatch(ClusterLoom::unplaced);
        outside = strands.stream().anyMatch(one -> !cluster.serving(one.workload()).isEmpty());
        weave();
        paint();
    }

    private static boolean unplaced(Kube.Pod pod) {
        return pod.node().isEmpty() && pod.health() != Kube.Health.DONE;
    }

    /** What is picked, by name: empty words for nothing. */
    void picked(String strand, String pod, String node) {
        strandKey = strand;
        podKey = pod;
        nodeName = node;
        paint();
    }

    private void weave() {
        Map<String, List<Kube.Strand>> spaces = new LinkedHashMap<>();
        for (Kube.Strand one : strands) {
            Kube.Workload workload = one.workload();
            if (filter.isEmpty() || workload.name().contains(filter) || workload.namespace().contains(filter)
                    || one.pods().stream().anyMatch(pod -> pod.name().contains(filter) || pod.node().contains(filter))) {
                spaces.computeIfAbsent(workload.namespace(), key -> new ArrayList<>()).add(one);
            }
        }
        List<Line> lines = new ArrayList<>();
        spaces.forEach((name, all) -> {
            lines.add(new Line(name, null));
            if (open(name, all)) {
                all.forEach(one -> lines.add(new Line(name, one)));
            }
        });
        this.spaces = spaces;
        this.lines = lines;
    }

    /** The cluster's own namespaces stay folded while all goes well in them, until they are clicked. */
    private boolean open(String namespace, List<Kube.Strand> all) {
        boolean quiet = Kube.system(namespace) && filter.isEmpty()
                && all.stream().noneMatch(one -> one.health() == Kube.Health.FAILING);
        return quiet == flipped.contains(namespace);
    }

    @Override
    protected double head() {
        return HEAD;
    }

    @Override
    protected double content(double width) {
        double height = HEAD + 10;
        for (Line line : lines) {
            height += line.strand() == null ? SPACE : ROW;
        }
        return height;
    }

    // Where things stand

    private double names(double w) {
        return Math.max(150, Math.min(236, w * 0.28));
    }

    private double right(double w) {
        return outside ? w - Math.max(120, Math.min(220, w * 0.25)) : w - 14;
    }

    private double step(double w) {
        return (right(w) - names(w)) / Math.max(1, columns.size() + (nowhere ? 1 : 0));
    }

    private double x(double w, int column) {
        return Math.round(names(w) + step(w) * (column + 0.5));
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (cluster == null) {
            return;
        }
        count(gc, w);
        for (int i = 0; i < columns.size(); i++) {
            machine(gc, columns.get(i), x(w, i), step(w));
        }
        if (nowhere) {
            double x = x(w, columns.size());
            String word = t("nowhere");
            write(gc, word, x - width(word, NAME) / 2, 70, KuboCard.RED, NAME);
        }
        if (columns.stream().anyMatch(one -> one.node() != null) && step(w) >= 44) {
            write(gc, t("processor"), 2, 98, QUIET, SMALL);
            write(gc, t("memory"), 2, 114, QUIET, SMALL);
        }
        clipUnderHead(gc, w, h);
        double bottom = Math.min(h, content(w) - offset() - 6);
        for (int i = 0; i < columns.size(); i++) {
            Kube.Node node = columns.get(i).node();
            if (node != null && node.name().equals(nodeName)) {
                gc.setFill(PICKED);
                gc.fillRect(x(w, i) - step(w) / 2 + 2, HEAD, step(w) - 4, bottom - HEAD);
            }
            boolean off = node != null && (node.closed() || !node.ready());
            gc.setLineDashes(off ? new double[]{2, 5} : null);
            line(gc, x(w, i), HEAD - 4, x(w, i), bottom, node != null && !node.ready()
                    ? faded(KuboCard.RED, 0.6) : RULE);
            gc.setLineDashes();
        }
        double y = HEAD - offset();
        int index = 0;
        for (Line line : lines) {
            double tall = line.strand() == null ? SPACE : ROW;
            if (y > -tall && y < h) {
                if (line.strand() == null) {
                    space(gc, line.namespace(), y, w);
                } else {
                    thread(gc, line.strand(), y, w, t, index);
                }
            }
            y += tall;
            index++;
        }
        if (lines.isEmpty()) {
            write(gc, filter.isEmpty() ? t("nothing runs here yet") : t("nothing has this name"), 2, y + 20, QUIET,
                    SMALL);
        }
        gc.restore();
    }

    /** How many pods run, and what the others do. */
    private void count(GraphicsContext gc, double w) {
        List<Kube.Pod> pods = cluster.pods().stream().filter(one -> one.health() != Kube.Health.DONE).toList();
        long up = pods.stream().filter(one -> one.health() == Kube.Health.RUNNING).count();
        long failing = pods.stream().filter(one -> one.health() == Kube.Health.FAILING && !unplaced(one)).count();
        long lost = pods.stream().filter(ClusterLoom::unplaced).filter(one -> one.health() == Kube.Health.FAILING)
                .count();
        long starting = pods.size() - up - failing - lost;
        double x = 2 + write(gc, up + " / " + pods.size(), 2, 14, failing + lost > 0 ? KuboCard.RED : TEXT, BIG) + 14;
        x += write(gc, t("pods run"), x, 15, MUTED, SMALL) + 26;
        x = said(gc, x, failing, com.kubo.i18n.Words.context("pods", "fail"), KuboCard.RED);
        x = said(gc, x, lost, t("placed nowhere"), KuboCard.RED);
        said(gc, x, starting, t("start"), KuboCard.AMBER);
        if (step(w) < 44) {
            // Too many machines to write their names: the one under the pointer, or the one picked, says its own.
            return;
        }
        double end = w - 8;
        if (cluster.metrics()) {
            end = legend(gc, end, com.kubo.i18n.Words.context("memory", "asked"), Heart.LILAC) - 16;
            legend(gc, end, com.kubo.i18n.Words.context("memory", "used"), KuboCard.GREEN);
        } else {
            legend(gc, end, com.kubo.i18n.Words.context("memory", "asked"), Heart.LILAC);
        }
    }

    private static double said(GraphicsContext gc, double x, long count, String words, Color colour) {
        if (count == 0) {
            return x;
        }
        x += write(gc, String.valueOf(count), x, 15, colour, SMALL) + 6;
        return x + write(gc, words, x, 15, MUTED, SMALL) + 18;
    }

    private static double legend(GraphicsContext gc, double right, String word, Color colour) {
        double wide = writeTo(gc, word, right, 46, QUIET, SMALL);
        gc.setFill(colour);
        gc.fillRect(right - wide - 12, 45, 7, 3);
        return right - wide - 12;
    }

    /** The head of a thread down: the machine, and how much of it is used and asked for. */
    private void machine(GraphicsContext gc, Column column, double x, double step) {
        Kube.Node node = column.node();
        double wide = Math.min(step - 14, 170);
        double left = x - wide / 2;
        boolean on = node != null && node.name().equals(nodeName);
        boolean hot = node != null && hit(x - step / 2 + 1, 56, step - 2, HEAD - 58, () -> picks.node(node));
        if (hot || on) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(x - step / 2 + 2, 56, step - 4, HEAD - 56);
        }
        if (step < 44) {
            if (hot || on) {
                write(gc, column.name(), 2, 70, TEXT, NAME);
                write(gc, KubeWords.node(node), 2, 86, node.troubled() || node.closed() ? KubeWords.colour(node)
                        : QUIET, SMALL);
            }
            upright(gc, node, x);
            return;
        }
        write(gc, cut(width(column.name(), NAME) <= wide + 8 ? column.name() : own(column.name()), NAME, wide + 8),
                left, 66, TEXT, NAME);
        if (node == null) {
            write(gc, cut(t("not readable"), SMALL, wide), left, 82, QUIET, SMALL);
            return;
        }
        boolean alarm = node.troubled() || node.closed();
        String said = KubeWords.node(node);
        if (alarm || width(said, SMALL) <= wide + 8) {
            write(gc, cut(said, SMALL, wide + 10), left, 82, alarm ? KubeWords.colour(node) : QUIET, SMALL);
        }
        Kube.Share asked = cluster.asked(node);
        gauge(gc, left, 98, wide, node.cpuShare(), node.cpu() <= 0 ? -1 : asked.cpu() / (double) node.cpu());
        gauge(gc, left, 114, wide, node.memoryShare(), node.memory() <= 0 ? -1
                : asked.memory() / (double) node.memory());
    }

    /** What tells a machine from the others, when their names are too long to stand side by side. */
    private String own(String name) {
        int same = name.length();
        for (Column other : columns) {
            int i = 0;
            while (i < same && i < other.name().length() && other.name().charAt(i) == name.charAt(i)) {
                i++;
            }
            if (!other.name().equals(name)) {
                same = i;
            }
        }
        return columns.size() < 2 || same >= name.length() ? name : name.substring(same);
    }

    /** What is used fills it; what is asked for is a mark on it, or fills it when use is not measured. */
    private static void gauge(GraphicsContext gc, double x, double y, double wide, double used, double asked) {
        boolean words = wide >= 84;
        double bar = words ? wide - 40 : wide;
        double shown = used >= 0 ? used : asked;
        gc.setFill(RULE);
        gc.fillRect(x, y - 1, bar, 3);
        if (shown >= 0) {
            gc.setFill(used >= 0 ? KubeWords.level(used) : Heart.LILAC);
            gc.fillRect(x, y - 1, Math.max(1, bar * Math.min(1, shown)), 3);
        }
        if (used >= 0 && asked >= 0) {
            gc.setFill(Heart.LILAC);
            gc.fillRect(Math.round(x + bar * Math.min(1, asked)) - 1, y - 4, 2, 9);
        }
        if (words && shown >= 0) {
            writeTo(gc, KubeWords.percent(shown), x + wide, y, used >= 0 ? MUTED : Heart.LILAC, SMALL);
        }
    }

    /** With a machine every few pixels: its memory only, upright. */
    private void upright(GraphicsContext gc, Kube.Node node, double x) {
        if (node == null) {
            return;
        }
        double share = node.memoryShare() >= 0 ? node.memoryShare() : node.memory() <= 0 ? 0
                : cluster.asked(node).memory() / (double) node.memory();
        gc.setFill(RULE);
        gc.fillRect(x - 1, 92, 3, 30);
        gc.setFill(node.ready() ? node.memoryShare() >= 0 ? KubeWords.level(share) : Heart.LILAC : KuboCard.RED);
        double tall = Math.max(1, 30 * Math.min(1, share));
        gc.fillRect(x - 1, 122 - tall, 3, tall);
    }

    private void space(GraphicsContext gc, String name, double top, double w) {
        List<Kube.Strand> all = spaces.get(name);
        boolean open = open(name, all);
        double y = top + 19;
        boolean hot = hit(0, top + 6, w - 6, SPACE - 8, () -> {
            if (!flipped.remove(name)) {
                flipped.add(name);
            }
            weave();
            paint();
        });
        // Over the threads down: the name of a namespace belongs to no machine.
        gc.setFill(WELL);
        gc.fillRect(0, y - 9, w - 6, 18);
        double x = 2 + write(gc, open ? "−" : "+", 2, y, hot ? TEXT : QUIET, SMALL) + 8;
        x += write(gc, name, x, y, Heart.LILAC, SMALL) + 10;
        x += write(gc, String.valueOf(all.size()), x, y, QUIET, SMALL) + 10;
        double end = w - 8;
        if (!open) {
            boolean fails = all.stream().anyMatch(one -> one.health() == Kube.Health.FAILING);
            boolean starts = all.stream().anyMatch(one -> one.health() == Kube.Health.STARTING);
            String said = fails ? t("something fails") : starts ? t("starting") : t("all runs");
            end -= writeTo(gc, said, end, y, fails ? KuboCard.RED : starts ? KuboCard.AMBER : KuboCard.GREEN, SMALL)
                    + 10;
        }
        line(gc, x, y, end, y, hot ? QUIET : RULE);
    }

    private void thread(GraphicsContext gc, Kube.Strand strand, double top, double w, double t, int index) {
        Kube.Workload one = strand.workload();
        boolean on = one.key().equals(strandKey);
        boolean hot = hit(0, top + 1, w - 6, ROW - 2, () -> picks.strand(strand));
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRect(0, top + 1, w - 6, ROW - 2);
        }
        Color colour = KubeWords.colour(strand);
        double y = Math.round(top + ROW / 2);
        double names = names(w);
        gc.setFill(colour);
        gc.fillRect(3, top + 11, 5, 5);
        write(gc, cut(one.name(), NAME, names - 26), 16, top + 13, TEXT, NAME);
        boolean fine = colour.equals(KuboCard.GREEN) || colour.equals(KuboCard.GREY);
        write(gc, cut(KubeWords.state(strand), SMALL, names - 26), 16, top + 29, fine ? QUIET : colour, SMALL);

        // Which machines it is on, the last place being none.
        List<List<Kube.Pod>> placed = new ArrayList<>();
        int first = -1;
        int last = -1;
        for (int i = 0; i < columns.size() + (nowhere ? 1 : 0); i++) {
            String name = i < columns.size() ? columns.get(i).name() : "";
            List<Kube.Pod> here = strand.pods().stream().filter(pod -> pod.node().equals(name)
                    && (!name.isEmpty() || unplaced(pod))).toList();
            placed.add(here);
            if (!here.isEmpty() && i < columns.size()) {
                first = first < 0 ? i : first;
                last = i;
            }
        }
        double right = right(w);
        List<Kube.Service> services = cluster.serving(one);
        List<Kube.Ingress> addresses = cluster.addresses(one);
        boolean open = !addresses.isEmpty() || services.stream().anyMatch(Kube.Service::open);
        boolean answers = strand.pods().stream().anyMatch(pod -> pod.health() == Kube.Health.RUNNING);
        if (!services.isEmpty()) {
            if (!answers) {
                stop(gc, right - 2, y, KuboCard.RED);
            } else if (open) {
                fibre(gc, Strand.line(right, y, x(w, first), y), Heart.ICE, light, t, index * 0.31);
            } else {
                line(gc, x(w, first), y, right, y, Color.web("#33333f"));
            }
            address(gc, services, addresses, right + 12, top, w, answers);
        }
        if (first >= 0 && last > first && !(open && answers)) {
            line(gc, x(w, first), y, x(w, last), y, Color.web("#33333f"));
        }
        double step = step(w);
        for (int i = 0; i < placed.size(); i++) {
            if (!placed.get(i).isEmpty()) {
                knots(gc, placed.get(i), x(w, i), y, step);
            }
        }
    }

    /** What is typed to reach it from outside, or the service that reaches it from inside. */
    private void address(GraphicsContext gc, List<Kube.Service> services, List<Kube.Ingress> addresses, double x,
                         double top, double w, boolean answers) {
        double room = w - x - 10;
        Kube.Service open = services.stream().filter(Kube.Service::open).findFirst().orElse(null);
        if (!addresses.isEmpty()) {
            String more = addresses.size() > 1 ? "  +" + (addresses.size() - 1) : "";
            write(gc, cut(addresses.get(0).address(), SMALL, room - width(more, SMALL)) + more, x, top + 13,
                    answers ? Heart.ICE : KuboCard.RED, SMALL);
            write(gc, cut((addresses.get(0).tls() ? "https" : "http") + "  ·  " + addresses.get(0).service(), SMALL,
                    room), x, top + 29, QUIET, SMALL);
        } else if (open != null) {
            write(gc, cut(open.external().isEmpty() ? open.name() : open.external(), SMALL, room), x, top + 13,
                    answers ? Heart.ICE : KuboCard.RED, SMALL);
            write(gc, cut(open.ports(), SMALL, room), x, top + 29, QUIET, SMALL);
        } else {
            Kube.Service inside = services.get(0);
            write(gc, cut(inside.name(), SMALL, room), x, top + 13, answers ? MUTED : KuboCard.RED, SMALL);
            write(gc, cut(inside.ports(), SMALL, room), x, top + 29, QUIET, SMALL);
        }
    }

    /** The pods of one thing on one machine, side by side on the crossing. */
    private void knots(GraphicsContext gc, List<Kube.Pod> pods, double x, double y, double step) {
        int fit = Math.max(1, (int) ((step - 6) / (POD_W + 4)));
        boolean more = pods.size() > fit;
        // The ones in trouble are among those drawn, whatever the room.
        List<Kube.Pod> shown = pods.stream().sorted(java.util.Comparator.comparing((Kube.Pod one) ->
                one.health() == Kube.Health.FAILING ? 0 : one.health() == Kube.Health.STARTING ? 1 : 2))
                .limit(more ? Math.max(1, fit - 2) : fit).toList();
        String rest = more ? "+" + (pods.size() - shown.size()) : "";
        double wide = shown.size() * (POD_W + 4) - 4;
        double left = Math.round(x - (wide + (more ? 4 + width(rest, SMALL) : 0)) / 2);
        for (Kube.Pod pod : shown) {
            knot(gc, pod, left, y - POD_H / 2);
            left += POD_W + 4;
        }
        if (more) {
            write(gc, rest, left, y, MUTED, SMALL);
        }
    }

    private void knot(GraphicsContext gc, Kube.Pod pod, double x, double top) {
        Color colour = KubeWords.colour(pod.health());
        boolean on = (pod.namespace() + "/" + pod.name()).equals(podKey);
        boolean hot = hit(x - 2, top - 3, POD_W + 4, POD_H + 6, () -> picks.pod(pod));
        gc.setFill(WELL);
        gc.fillRect(x - 2, top - 2, POD_W + 4, POD_H + 4);
        double limit = pod.share().memoryLimit();
        if (pod.health() == Kube.Health.FAILING) {
            gc.setStroke(colour);
            gc.setLineWidth(1);
            double middle = top + POD_H / 2;
            gc.strokeLine(x + 2.5, middle - 2.5, x + POD_W - 2.5, middle + 2.5);
            gc.strokeLine(x + 2.5, middle + 2.5, x + POD_W - 2.5, middle - 2.5);
        } else if (pod.memory() >= 0 && limit > 0) {
            double share = Math.min(1, pod.memory() / limit);
            double tall = Math.max(1, (POD_H - 2) * share);
            gc.setFill(faded(share >= 0.9 ? KuboCard.RED : share >= 0.75 ? KuboCard.AMBER : colour, 0.6));
            gc.fillRect(x + 1, top + POD_H - 1 - tall, POD_W - 2, tall);
        } else if (pod.health() == Kube.Health.RUNNING) {
            // Nothing says how much it may take: how full it is cannot be told.
            gc.setFill(faded(colour, 0.6));
            gc.fillRect(x + POD_W / 2 - 1.5, top + POD_H / 2 - 1.5, 3, 3);
        }
        gc.setStroke(on || hot ? Color.WHITE : pod.leaving() ? faded(colour, 0.4) : colour);
        gc.setLineWidth(1);
        gc.strokeRect(Math.round(x) + 0.5, Math.round(top) + 0.5, POD_W - 1, POD_H - 1);
        if (on) {
            gc.strokeRect(Math.round(x) - 2.5, Math.round(top) - 2.5, POD_W + 5, POD_H + 5);
        }
    }

    /** Only for the previews: no light, so two renders are the same. */
    void still() {
        light = false;
        paint();
    }

    /** Only for the previews: this namespace folded, or opened. */
    void flipForPreview(String namespace) {
        flipped.add(namespace);
        weave();
        paint();
    }
}
