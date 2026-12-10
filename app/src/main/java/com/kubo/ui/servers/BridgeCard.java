package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.bridge.BridgeMaker;
import com.kubo.bridge.BridgePlan;
import com.kubo.bridge.BridgeRead;
import com.kubo.bridge.BridgeService;
import com.kubo.session.Server;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;

/**
 * Builds a WireGuard bridge between two servers of the session. Both are picked among the open ones, root being
 * needed on each; each is read, and the ports it listens on are offered to the other side. The bridge is drawn as it
 * will be made, then made step by step, each step's verdict in the journal's words. A step that fails takes back what
 * was done on both servers.
 */
final class BridgeCard extends KuboCard {

    /** What the card asks of its screen. */
    interface Hands {
        void close();

        /** The bridge was made: read the bridges again and show it. */
        void made(String iface, Server a, Server b);
    }

    /** A server that can be picked, with the service its steps run through; locked with the reason when it cannot. */
    record Candidate(Server server, BridgeService service, String fallback, String lockedWhy) {

        boolean usable() {
            return lockedWhy == null || lockedWhy.isBlank();
        }
    }

    private final List<Candidate> candidates;
    private final ExecutorService worker;
    private final Hands hands;
    private final BridgePicture picture = new BridgePicture();
    private final Map<Server, BridgeRead> reads = new LinkedHashMap<>();
    private final Map<Server, Set<Integer>> offers = new LinkedHashMap<>();
    private final VBox steps = new VBox(6);
    private final Map<String, Step> lines = new LinkedHashMap<>();
    private Candidate a;
    private Candidate b;
    private BridgePlan plan;
    private int asked;
    private boolean building;
    private volatile boolean closed;

    BridgeCard(List<Candidate> candidates, Server first, Server second, ExecutorService worker, Hands hands) {
        super(Glyph.Kind.ARROWS, CYAN, t("new bridge"), "", hands::close);
        this.candidates = List.copyOf(candidates);
        this.worker = worker;
        this.hands = hands;
        setMark("wireguard");
        picture(picture);
        setPrefWidth(680);
        a = usable(first);
        if (a == null) {
            a = candidates.stream().filter(Candidate::usable).findFirst().orElse(null);
        }
        b = usable(second);
        if (b == null || b == a) {
            b = candidates.stream().filter(one -> one.usable() && one != a).findFirst().orElse(null);
        }
        stepPick();
    }

    void dispose() {
        closed = true;
    }

    private Candidate usable(Server server) {
        return candidates.stream().filter(one -> one.server() == server && one.usable()).findFirst().orElse(null);
    }

    // Step 1: the two servers, and what each opens to the other

    private void stepPick() {
        clearBody();
        clearActions();
        section(t("from"), choice(true));
        section(t("to"), choice(false));
        secondary(t("cancel"), hands::close);
        Button go = primary(t("build the bridge"), this::build);
        plan = null;
        if (a == null || b == null || a == b) {
            say(Tone.NOTE, t("two servers open with root are needed"));
            go.setDisable(true);
            drawPicture(BridgePicture.Stage.PLANNED);
            return;
        }
        BridgeRead readA = reads.get(a.server());
        BridgeRead readB = reads.get(b.server());
        if (readA == null || readB == null) {
            drawPicture(BridgePicture.Stage.PLANNED);
            read();
            return;
        }
        section(t("{0} opens to {1}", b.server().name(), a.server().name()), ports(b, readB));
        section(t("{0} opens to {1}", a.server().name(), b.server().name()), ports(a, readA));
        replan();
        String problem = !readA.module() ? t("no wireguard in the kernel of {0}", a.server().name())
                : !readB.module() ? t("no wireguard in the kernel of {0}", b.server().name())
                : plan == null ? t("no free wg-kubo number on both servers") : null;
        say(problem == null ? Tone.NOTE : Tone.PROBLEM, problem == null ? "" : problem);
        go.setDisable(problem != null);
    }

    private Choice<Candidate> choice(boolean first) {
        List<Option<Candidate>> options = new ArrayList<>();
        for (Candidate one : candidates) {
            options.add(new Option<>(one, Glyph.Kind.SERVER, one.server().name(), Network.under(one.server()), CYAN,
                    one.lockedWhy()));
        }
        return new Choice<>(options, first ? a : b, picked -> {
            if (first) {
                if (picked == b) {
                    b = a;
                }
                a = picked;
            } else {
                if (picked == a) {
                    a = b;
                }
                b = picked;
            }
            stepPick();
        });
    }

    /** Reads the two servers, the ones not read yet, then asks again with their ports. */
    private void read() {
        int ask = ++asked;
        say(Tone.WORKING, t("reading {0} and {1}", a.server().name(), b.server().name()));
        List<Candidate> both = List.of(a, b);
        worker.execute(() -> {
            String trouble = null;
            Map<Server, BridgeRead> found = new LinkedHashMap<>();
            for (Candidate side : both) {
                try {
                    found.put(side.server(), side.service().read());
                } catch (RuntimeException failed) {
                    trouble = side.server().name() + ": " + (failed.getMessage() == null
                            ? t("the server did not answer") : failed.getMessage());
                    break;
                }
            }
            String problem = trouble;
            Platform.runLater(() -> {
                if (closed || ask != asked) {
                    return;
                }
                if (problem != null) {
                    say(Tone.PROBLEM, Parts.lower(problem));
                    primaryButton().setDisable(true);
                    return;
                }
                reads.putAll(found);
                stepPick();
            });
        });
    }

    /** The ports a server listens on, each a tile: on, the other server reaches it through the bridge. */
    private VBox ports(Candidate side, BridgeRead read) {
        Set<Integer> on = offersOf(side);
        List<Option<Integer>> options = new ArrayList<>();
        for (BridgeRead.Listening one : read.offerable()) {
            options.add(new Option<>(one.port(), Glyph.Kind.PORT, String.valueOf(one.port()),
                    one.program().isEmpty() ? one.address() : one.program(), CYAN,
                    one.local() ? t("listens on {0} only", one.address()) : null));
        }
        for (Integer typed : on) {
            if (options.stream().noneMatch(option -> option.value().equals(typed))) {
                options.add(new Option<>(typed, Glyph.Kind.PORT, String.valueOf(typed), t("nothing listens"), AMBER));
            }
        }
        VBox content = new VBox(10);
        if (!options.isEmpty()) {
            content.getChildren().add(new Toggles<>(options, on, (port, now) -> {
                if (now) {
                    on.add(port);
                } else {
                    on.remove(port);
                }
                replan();
            }));
        }
        Field typed = Field.text(t("another port"), "8080", "");
        Button add = KuboCard.smallQuiet(t("add"), () -> { });
        add.setOnAction(event -> {
            int port;
            try {
                port = Integer.parseInt(typed.text().strip());
            } catch (NumberFormatException notNumber) {
                port = -1;
            }
            if (port < 1 || port > 65535 || port == 22) {
                typed.say(port == 22 ? t("ssh stays out of the bridge") : t("a port from 1 to 65535"), false);
                return;
            }
            on.add(port);
            stepPick();
        });
        if (typed.input() instanceof javafx.scene.control.TextField field) {
            field.setOnAction(event -> add.fire());
        }
        HBox row = new HBox(10, typed, add);
        row.setAlignment(Pos.BOTTOM_LEFT);
        HBox.setHgrow(typed, Priority.ALWAYS);
        content.getChildren().add(row);
        return content;
    }

    private Set<Integer> offersOf(Candidate side) {
        return offers.computeIfAbsent(side.server(), key -> new LinkedHashSet<>());
    }

    private void replan() {
        BridgeRead readA = reads.get(a.server());
        BridgeRead readB = reads.get(b.server());
        if (readA != null && readB != null) {
            plan = BridgePlan.plan(a.server().name(), readA, a.fallback(), List.copyOf(offersOf(a)),
                    b.server().name(), readB, b.fallback(), List.copyOf(offersOf(b)));
        }
        drawPicture(BridgePicture.Stage.PLANNED);
    }

    private void drawPicture(BridgePicture.Stage stage) {
        String over = plan == null ? "wireguard" : plan.iface() + "  ·  udp " + plan.a().listen();
        picture.show(side(a, true), side(b, false), over, stage);
    }

    private BridgePicture.Side side(Candidate side, boolean first) {
        if (side == null) {
            return new BridgePicture.Side("?", "", "", List.of(), "", true);
        }
        BridgeRead read = reads.get(side.server());
        List<String> shown = new ArrayList<>();
        for (Integer port : offersOf(side)) {
            String program = read == null ? "" : read.offerable().stream().filter(one -> one.port() == port)
                    .map(BridgeRead.Listening::program).findFirst().orElse("");
            shown.add(program.isEmpty() ? String.valueOf(port) : port + " " + program);
        }
        String adds = read != null && (!read.wg() || !read.nft()) ? "wireguard-tools" : "";
        String under = plan == null ? Network.under(side.server()) : plan.me(first).address();
        String tunnel = plan == null ? "" : plan.me(first).tunnel();
        return new BridgePicture.Side(side.server().name(), under, tunnel, shown, adds, true);
    }

    // Step 2: the work, step by step

    /** One line of the work, the way the journal writes one. */
    private static final class Step extends HBox {
        private final Label verdict = new Label("[  ..  ]");
        private final Label after = new Label();

        Step(String text) {
            super(10);
            verdict.getStyleClass().add("journal-warning");
            verdict.setMinWidth(Region.USE_PREF_SIZE);
            Label words = KuboCard.line(text);
            after.getStyleClass().add("jv-count");
            after.setMinWidth(Region.USE_PREF_SIZE);
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            getChildren().addAll(verdict, words, gap, after);
            setAlignment(Pos.CENTER_LEFT);
            setOpacity(0.45);
        }

        void done(boolean ok, String detail) {
            setOpacity(1);
            verdict.setText(ok ? "[  OK  ]" : "[FAILED]");
            verdict.getStyleClass().setAll("label", ok ? "journal-ok" : "journal-error");
            after.setText(detail == null ? "" : detail);
        }
    }

    /** The lines of the work, one per step and server, each waiting for its verdict. */
    private void layOut(List<Integer> offersA, List<Integer> offersB) {
        BridgeRead readA = reads.get(a.server());
        BridgeRead readB = reads.get(b.server());
        String nameA = a.server().name();
        String nameB = b.server().name();
        clearBody();
        clearActions();
        lines.clear();
        steps.getChildren().clear();
        line(BridgeMaker.Step.READ + "|" + nameA, t("reading {0}", nameA));
        line(BridgeMaker.Step.READ + "|" + nameB, t("reading {0}", nameB));
        if (!readA.wg() || !readA.nft()) {
            line(BridgeMaker.Step.INSTALL + "|" + nameA, t("wireguard-tools on {0}", nameA));
        }
        if (!readB.wg() || !readB.nft()) {
            line(BridgeMaker.Step.INSTALL + "|" + nameB, t("wireguard-tools on {0}", nameB));
        }
        line(BridgeMaker.Step.KEYS + "|" + nameA, t("key pair on {0}", nameA));
        line(BridgeMaker.Step.KEYS + "|" + nameB, t("key pair on {0}", nameB));
        line(BridgeMaker.Step.WRITE + "|" + nameA, t("conf and firewall on {0}", nameA));
        line(BridgeMaker.Step.WRITE + "|" + nameB, t("conf and firewall on {0}", nameB));
        line(BridgeMaker.Step.UP + "|" + nameA, t("{0} up on {1}", plan.iface(), nameA));
        line(BridgeMaker.Step.UP + "|" + nameB, t("{0} up on {1}", plan.iface(), nameB));
        line(BridgeMaker.Step.ANSWER + "|", t("{0} and {1} answer each other", nameA, nameB));
        for (Integer port : offersB) {
            line(BridgeMaker.Step.PORTS + "|" + nameB + "|" + port, t("{0} reaches {1}:{2}", nameA, nameB, port));
        }
        for (Integer port : offersA) {
            line(BridgeMaker.Step.PORTS + "|" + nameA + "|" + port, t("{0} reaches {1}:{2}", nameB, nameA, port));
        }
        if (!offersB.contains(22)) {
            line(BridgeMaker.Step.GUARD + "|" + nameB + "|22", t("{0}:{1} stays shut", nameB, "22"));
        }
        if (!offersA.contains(22)) {
            line(BridgeMaker.Step.GUARD + "|" + nameA + "|22", t("{0}:{1} stays shut", nameA, "22"));
        }
        section(t("building"), steps);
        drawPicture(BridgePicture.Stage.MAKING);
    }

    private void build() {
        if (building || plan == null || a == null || b == null) {
            return;
        }
        building = true;
        List<Integer> offersA = List.copyOf(offersOf(a));
        List<Integer> offersB = List.copyOf(offersOf(b));
        layOut(offersA, offersB);
        say(Tone.WORKING, t("building the bridge"));
        BridgeMaker.Side sideA = new BridgeMaker.Side(a.server().name(), a.service(), a.fallback(), offersA);
        BridgeMaker.Side sideB = new BridgeMaker.Side(b.server().name(), b.service(), b.fallback(), offersB);
        Server serverA = a.server();
        Server serverB = b.server();
        worker.execute(() -> {
            BridgeMaker.Made made = null;
            String trouble = null;
            try {
                made = BridgeMaker.make(sideA, sideB, (step, side, ok, detail) -> Platform.runLater(() ->
                        told(step, side, ok, detail)));
            } catch (RuntimeException failed) {
                trouble = failed.getMessage() == null ? t("the server did not answer") : failed.getMessage();
            }
            BridgeMaker.Made result = made;
            String problem = trouble;
            Platform.runLater(() -> {
                building = false;
                if (closed) {
                    return;
                }
                if (result == null) {
                    drawPicture(BridgePicture.Stage.CUT);
                    secondary(t("back"), () -> {
                        reads.clear();
                        stepPick();
                    });
                    primary(t("close"), hands::close);
                    say(Tone.PROBLEM, Parts.lower(problem));
                    return;
                }
                plan = result.plan();
                drawPicture(BridgePicture.Stage.LIVE);
                primary(t("show it"), () -> hands.made(result.plan().iface(), serverA, serverB));
                say(Tone.DONE, t("bridge made") + (result.fromA().answers() ? "  ·  " + result.fromA().ping()
                        + " ms" : ""));
            });
        });
    }

    private void line(String key, String text) {
        Step line = new Step(text);
        lines.put(key, line);
        steps.getChildren().add(line);
    }

    /** A step ended: its line says so; a step that was not laid out, such as taking back, gets a line of its own. */
    private void told(BridgeMaker.Step step, String side, boolean ok, String detail) {
        if (closed) {
            return;
        }
        boolean port = step == BridgeMaker.Step.PORTS || step == BridgeMaker.Step.GUARD;
        String key = step + "|" + side + (port ? "|" + detail : "");
        if (!lines.containsKey(key)) {
            line(key, switch (step) {
                case UNDO -> t("taken back on {0}", side);
                case INSTALL -> t("wireguard-tools on {0}", side);
                case KEYS -> t("key pair on {0}", side);
                default -> side + (port ? ":" + detail : "");
            });
        }
        lines.get(key).done(ok, port || detail == null ? "" : Parts.lower(detail));
    }

    // Previews

    /** Only for the previews: both servers as if read, with ports on. */
    void readForPreview(BridgeRead readA, BridgeRead readB, List<Integer> offersA, List<Integer> offersB) {
        asked++;
        reads.put(a.server(), readA);
        reads.put(b.server(), readB);
        offersOf(a).addAll(offersA);
        offersOf(b).addAll(offersB);
        stepPick();
    }

    /** Only for the previews: the work as far as the servers told it. */
    void buildingForPreview(List<Object[]> told) {
        layOut(List.copyOf(offersOf(a)), List.copyOf(offersOf(b)));
        for (Object[] one : told) {
            told((BridgeMaker.Step) one[0], (String) one[1], (Boolean) one[2], (String) one[3]);
        }
        say(Tone.WORKING, t("building the bridge"));
    }
}
