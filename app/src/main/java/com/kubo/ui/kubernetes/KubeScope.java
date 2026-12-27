package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.i18n.Words;
import com.kubo.kubernetes.Kube;
import com.kubo.kubernetes.KubeCommands;
import com.kubo.kubernetes.KubeLog;
import com.kubo.kubernetes.KubeService;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.Heart;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Tile;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * A Kubernetes cluster: what it runs on which machine, why something does not run, and what to do about it. The
 * drawing is on the left, what is picked in it on the right. It shows in the containers window, beside docker.
 */
public final class KubeScope extends ScreenFrame {

    private enum View { CLUSTER, WARNINGS, LOGS }

    private final KubeService service;
    private final ExecutorService worker = Executors.newCachedThreadPool(runnable -> {
        Thread thread = new Thread(runnable, "kubo-kubernetes");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(1.5), event -> quietRead()));
    private final Timeline tail = new Timeline(new KeyFrame(Duration.seconds(3), event -> followLogs()));
    private final String attention;

    private final Button clusterTab = action(t("cluster"), () -> view(View.CLUSTER));
    private final Button warningsTab = action(t("warnings"), () -> view(View.WARNINGS));
    private final Button logsTab = action(t("logs"), () -> view(View.LOGS));
    private final TextField search = new TextField();
    private final ClusterLoom loom = new ClusterLoom(new ClusterLoom.Picks() {
        @Override
        public void strand(Kube.Strand strand) {
            pick(strand.workload().key(), "", "");
        }

        @Override
        public void pod(Kube.Pod pod) {
            pick(strandOf(pod), pod.namespace() + "/" + pod.name(), "");
        }

        @Override
        public void node(Kube.Node node) {
            pick("", "", node.name());
        }
    });
    private final WarningList warnings = new WarningList(this::pick);
    private final PodLogs logs = new PodLogs(this::readLogs);
    private final StackPane board = new StackPane();
    private final Tile boardTile = new Tile(t("cluster"), board).accent("tile-cyan");
    private final VBox detail = new VBox(8);
    private final Tile detailTile = new Tile(t("picked"), Parts.scroll(detail)).accent("tile-violet");
    private final StackPane emptyBox = new StackPane();
    private final HBox tiles;

    private View view = View.CLUSTER;
    private Kube.Cluster cluster;
    private List<Kube.Strand> strands = List.of();
    private String problem;
    /** What is picked, by name: it is found again after each reading. */
    private String strandKey = "";
    private String podKey = "";
    private String nodeName = "";
    private Kube.Event warning;
    private boolean chosen;
    private int copies = -1;
    private boolean reading;
    private long nextRead;
    private boolean acting;
    private boolean closed;
    private boolean shown = true;
    private Consumer<String> onFirstRead = trouble -> { };

    /** Of what the logs on screen are: a pod, or a workload, and which run of it. */
    private String logsOf = "";
    private boolean logsBefore;
    private boolean logsReading;
    private final com.kubo.command.Pace logsPace = com.kubo.ui.Attentive.pace(this);
    /** The last words of what crashed, by pod and by how many times it did: read once each. */
    private final Map<String, List<String>> lastWords = new HashMap<>();
    /** The versions of each deployment, by the one it runs. */
    private final Map<String, List<Kube.Version>> versions = new HashMap<>();

    /** @param attention what this window is called when it says whether someone looks at it */
    public KubeScope(KubeService service, Runnable software, String attention, String who) {
        super(t("containers"));
        this.service = service;
        this.attention = attention;
        setWho(who);
        setSoftware(software);
        search.getStyleClass().add("kfind");
        search.setPromptText(t("a name"));
        search.setPrefColumnCount(16);
        search.setMinWidth(160);
        search.textProperty().addListener((observable, before, text) -> {
            logs.filter(text);
            drawBoard();
        });
        addActions(clusterTab, warningsTab, logsTab, separator(), search, separator(),
                action(t("re-read"), () -> read(false)));
        boardTile.setMinWidth(480);
        HBox.setHgrow(boardTile, Priority.ALWAYS);
        detail.setMinWidth(0);
        detailTile.setMinWidth(380);
        detailTile.setPrefWidth(470);
        detailTile.setMaxWidth(540);
        tiles = new HBox(18, boardTile, detailTile);
        VBox.setVgrow(tiles, Priority.ALWAYS);
        VBox.setVgrow(emptyBox, Priority.SOMETIMES);
        VBox page = new VBox(16, emptyBox, tiles);
        page.getStyleClass().addAll("home-body", "tiles");
        setBody(page);
        poll.setCycleCount(Timeline.INDEFINITE);
        tail.setCycleCount(Timeline.INDEFINITE);
        view(View.CLUSTER);
        draw();
    }

    // Its life in the window

    /** Told once what is asked first is answered, with what went wrong or null. */
    public void setOnFirstRead(Consumer<String> onFirstRead) {
        this.onFirstRead = onFirstRead;
    }

    /** Whether it is on screen, or something else of the same window in its place. */
    public void shown(boolean on) {
        shown = on;
        if (!on) {
            return;
        }
        if (cluster == null) {
            read(false);
        } else {
            read(true);
        }
        if (poll.getStatus() != javafx.animation.Animation.Status.RUNNING) {
            poll.play();
            tail.play();
        }
    }

    /** Back in front: reads once now rather than at the next turn. */
    public void resume() {
        if (shown && cluster != null) {
            read(true);
        }
    }

    public void rootChanged() {
        if (service != null) {
            service.forgetRoot();
        }
        if (shown) {
            read(false);
        }
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        tail.stop();
        dispose();
        worker.shutdownNow();
    }

    private void view(View next) {
        view = next;
        light(next == View.CLUSTER ? clusterTab : next == View.WARNINGS ? warningsTab : logsTab, clusterTab,
                warningsTab, logsTab);
        boardTile.setTitle(next == View.CLUSTER ? t("cluster") : next == View.WARNINGS ? t("warnings") : t("logs"));
        if (next == View.LOGS) {
            readLogs(crashed());
        }
        drawBoard();
    }

    // Reading

    private void read(boolean quiet) {
        if (service == null || reading || closed) {
            return;
        }
        reading = true;
        if (!quiet) {
            begin(t("asking the cluster"));
        }
        long started = System.nanoTime();
        worker.execute(() -> {
            Kube.Cluster read = null;
            String trouble = null;
            try {
                read = service.read();
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            Kube.Cluster answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                reading = false;
                // Every six seconds, and sooner while something starts or leaves: its state is what is looked at then.
                // A large cluster on a small server is never asked again before a while of what the answer took.
                long took = System.nanoTime() - started;
                nextRead = System.nanoTime() + (answer != null && moving(answer) ? took / 2
                        : Math.max(5_000_000_000L, took * 4));
                if (!quiet) {
                    end();
                }
                if (closed) {
                    return;
                }
                if (answer != null) {
                    apply(answer);
                } else {
                    problem = said;
                    com.kubo.ui.Missed.in(this, () -> read(cluster != null));
                }
                draw();
                onFirstRead.accept(said);
            });
        });
    }

    private static boolean moving(Kube.Cluster cluster) {
        return cluster.pods().stream().anyMatch(pod -> pod.leaving() || pod.health() == Kube.Health.STARTING)
                || cluster.strands().stream().anyMatch(strand -> strand.health() == Kube.Health.STARTING);
    }

    private void apply(Kube.Cluster answer) {
        cluster = answer;
        strands = answer.strands();
        problem = null;
        if (!podKey.isEmpty() && pod() == null) {
            // Replaced by another: what it belonged to stays picked.
            podKey = "";
        }
        if (strand() == null && !strandKey.isEmpty()) {
            strandKey = "";
        }
        if (!chosen && nodeName.isEmpty()) {
            // Nothing picked by hand: what most needs a look, as long as that is what it is.
            strandKey = strands.stream().filter(one -> one.health() == Kube.Health.FAILING).findFirst()
                    .or(() -> strands.stream().findFirst()).map(one -> one.workload().key()).orElse("");
        }
    }

    private void quietRead() {
        if (shown && !busy() && !acting && cluster != null && getScene() != null && getScene().getWindow() != null
                && System.nanoTime() >= nextRead && com.kubo.command.Attention.holds(attention)) {
            read(true);
        }
    }

    // Picking

    private Kube.Strand strand() {
        return strands.stream().filter(one -> one.workload().key().equals(strandKey)).findFirst().orElse(null);
    }

    private Kube.Pod pod() {
        return cluster == null ? null : cluster.pods().stream().filter(one -> (one.namespace() + "/" + one.name())
                .equals(podKey)).findFirst().orElse(null);
    }

    private Kube.Node node() {
        return cluster == null ? null : cluster.nodes().stream().filter(one -> one.name().equals(nodeName)).findFirst()
                .orElse(null);
    }

    private String strandOf(Kube.Pod pod) {
        return strands.stream().filter(one -> one.pods().contains(pod)).findFirst().map(one -> one.workload().key())
                .orElse("");
    }

    private void pick(String strand, String pod, String node) {
        chosen = true;
        copies = -1;
        strandKey = strand;
        podKey = pod;
        nodeName = node;
        if (view == View.LOGS) {
            readLogs(crashed());
        }
        drawBoard();
        drawDetail();
    }

    /** What a warning is about, when it is on screen. */
    private void pick(Kube.Event event) {
        warning = event;
        if (event.kind().equals("Node")) {
            pick("", "", event.name());
            return;
        }
        Kube.Pod pod = cluster.pods().stream().filter(one -> one.namespace().equals(event.namespace())
                && one.name().equals(event.name())).findFirst().orElse(null);
        if (pod != null) {
            pick(strandOf(pod), pod.namespace() + "/" + pod.name(), "");
            return;
        }
        String key = event.namespace() + "/" + event.kind().toLowerCase(java.util.Locale.ROOT) + "/" + event.name();
        pick(strands.stream().anyMatch(one -> one.workload().key().equals(key)) ? key : "", "", "");
    }

    // Drawing

    private void draw() {
        boolean failed = cluster == null && problem != null;
        VBox empty = null;
        if (failed) {
            boolean root = service != null && service.needsRoot();
            String silent = t("the cluster did not answer");
            empty = root ? Parts.empty(Glyph.Kind.LOCK, KuboCard.AMBER, t("{0} needs root", "kubernetes"), "",
                    askRoot()) : Parts.empty(Glyph.Kind.CROSS, KuboCard.RED, silent,
                    problem.equals(silent) ? "" : Parts.lower(problem), KuboCard.small(t("re-read"), () -> read(false)));
        }
        emptyBox.getChildren().clear();
        if (empty != null) {
            empty.setMaxSize(560, Region.USE_PREF_SIZE);
            emptyBox.getChildren().add(empty);
        }
        Parts.show(emptyBox, empty != null);
        Parts.show(tiles, empty == null);
        for (Node one : new Node[]{clusterTab, warningsTab, logsTab, search}) {
            one.setDisable(empty != null);
        }
        drawBoard();
        drawDetail();
        drawStatus();
    }

    private void drawStatus() {
        if (problem != null) {
            unread(Parts.lower(problem));
        } else {
            answered();
        }
        if (cluster == null) {
            return;
        }
        String version = cluster.nodes().isEmpty() ? "" : cluster.nodes().get(0).version();
        setWho("kubernetes" + (version.isEmpty() ? "" : " " + version.replaceFirst("^v", "").replaceFirst("\\+.*$", ""))
                + (cluster.nodes().isEmpty() ? "" : "  ·  " + (cluster.nodes().size() == 1 ? t("1 node")
                : t("{0} nodes", cluster.nodes().size()))));
        setTally(cluster.refused().isEmpty() ? "" : t("this account may not read: {0}",
                String.join(", ", cluster.refused())));
        long failing = strands.stream().filter(one -> one.health() == Kube.Health.FAILING).count();
        long down = cluster.nodes().stream().filter(one -> !one.ready()).count();
        if (problem == null) {
            notice(down > 0 ? down == 1 ? t("1 node is not ready") : t("{0} nodes are not ready", down)
                    : failing == 1 ? t("1 thing does not run") : failing > 1 ? t("{0} things do not run", failing)
                    : t("everything runs"), failing > 0 || down > 0);
        }
        setFacts(cluster.context(), cluster.metrics() ? "" : t("use is not measured"));
    }

    private void drawBoard() {
        if (cluster == null) {
            board.getChildren().setAll(problem == null ? waiting(t("asking the cluster")) : new Region());
            boardTile.setTag("");
            return;
        }
        warnings.show(cluster.events(), warning);
        loom.show(cluster, strands, search.getText());
        loom.picked(podKey.isEmpty() ? strandKey : "", podKey, nodeName);
        warningsTab.setText(t("warnings") + (cluster.events().isEmpty() ? "" : "  "
                + WarningList.grouped(cluster.events()).size()));
        switch (view) {
            case CLUSTER -> {
                long spaces = strands.stream().map(one -> one.workload().namespace()).distinct().count();
                boardTile.setTag(spaces == 1 ? t("1 namespace") : t("{0} namespaces", spaces));
                show(loom);
            }
            case WARNINGS -> {
                boardTile.setTag(cluster.refused().contains("events") ? t("not readable") : "");
                show(warnings);
            }
            case LOGS -> show(logs);
        }
    }

    private void show(Node one) {
        if (board.getChildren().size() != 1 || board.getChildren().get(0) != one) {
            board.getChildren().setAll(one);
        }
    }

    private static Node waiting(String words) {
        com.kubo.ui.Pulse pulse = new com.kubo.ui.Pulse();
        pulse.setText(words);
        pulse.setRunning(true);
        pulse.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        return pulse;
    }

    // What is picked

    private void drawDetail() {
        if (com.kubo.ui.Steady.waits(this::drawDetail, detail)) {
            return;
        }
        detail.getChildren().clear();
        Kube.Pod pod = pod();
        Kube.Strand strand = strand();
        Kube.Node node = node();
        if (pod != null) {
            detailTile.setTitle(t("pod"));
            detailTile.setTag(pod.namespace());
            drawPod(pod, strand);
        } else if (strand != null) {
            detailTile.setTitle(KubeWords.kind(strand.workload().kind()));
            detailTile.setTag(strand.workload().namespace());
            drawStrand(strand);
        } else if (node != null) {
            detailTile.setTitle(t("node"));
            detailTile.setTag(node.address());
            drawNode(node);
        } else {
            detailTile.setTitle(t("picked"));
            detailTile.setTag("");
            if (view == View.WARNINGS && warning != null) {
                detail.getChildren().addAll(Parts.head(KuboCard.AMBER, warning.name(), warning.reason()),
                        KuboCard.mono(warning.message()));
            } else {
                detail.getChildren().add(Parts.muted(cluster == null ? "" : t("nothing picked")));
            }
        }
    }

    private void drawStrand(Kube.Strand strand) {
        Kube.Workload one = strand.workload();
        List<Kube.Service> services = cluster.serving(one);
        List<Kube.Ingress> addresses = cluster.addresses(one);
        detail.getChildren().add(Parts.head(KubeWords.colour(strand), one.name(), one.run() != null
                || !one.lasting() || strand.stopped() ? KubeWords.state(strand)
                : t("{0} of {1} ready", one.ready(), one.desired())));
        List<Node> verbs = new ArrayList<>();
        if (one.lasting() && !strand.stopped()) {
            verbs.add(on(verb(t("restart"), () -> confirmRestart(one, services)), () -> restartScene(one, services)));
        }
        if (one.timer()) {
            verbs.add(on(verb(t("run now"), () -> act(t("starting {0}", one.name()), () -> service.runNow(one),
                    t("{0} is started", one.name()))), () -> ActionPreview.Scene.of(ActionPreview.Verb.RUN_ONCE, one.name(),
                    Glyph.Kind.CLOCK)));
            boolean paused = one.run().paused();
            verbs.add(verb(paused ? t("resume") : t("pause"), () -> act(paused ? t("resuming {0}", one.name())
                    : t("pausing {0}", one.name()), () -> service.pause(one, !paused),
                    paused ? t("{0} runs on time again", one.name()) : t("{0} no longer starts by itself", one.name()))));
        }
        if (!strand.pods().isEmpty()) {
            verbs.add(verb(t("logs"), () -> view(View.LOGS)));
        }
        if (one.lasting()) {
            verbs.add(verb(t("memory"), () -> memory(strand)));
        }
        if (!verbs.isEmpty()) {
            detail.getChildren().add(verbs(verbs));
        }
        if (one.scalable()) {
            detail.getChildren().add(copies(one));
        }
        why(strand, KubeWords.worst(strand));
        if (one.run() != null) {
            if (one.timer()) {
                detail.getChildren().add(Parts.fact(t("starts"), KubeWords.timer(one.run().schedule()), null));
            }
            detail.getChildren().add(Parts.fact(t("last run"), one.run().last() == null ? Words.context("job", "never")
                    : Parts.ago(one.run().last()), null));
        }
        if (!one.boxes().isEmpty()) {
            detail.getChildren().add(Parts.fact(one.boxes().size() == 1 ? t("image") : t("images"),
                    KubeWords.images(one.images()), null));
        }
        for (Kube.Ingress address : addresses) {
            detail.getChildren().add(Parts.fact(t("address"), address.address(), address.host().contains("*")
                    || address.host().isEmpty() ? null : Heart.ICE, KuboCard.small(t("copy"),
                    () -> copy((address.tls() ? "https://" : "http://") + address.address()))));
        }
        for (Kube.Service one1 : services) {
            detail.getChildren().add(Parts.fact(t("service"), one1.name() + "  ·  " + one1.ports()
                    + (one1.external().isEmpty() ? "" : "  ·  " + one1.external()), one1.open() ? Heart.ICE : null));
        }
        use(strand);
        versions(one);
        if (!strand.pods().isEmpty()) {
            detail.getChildren().add(section("pods", String.valueOf(strand.pods().size())));
            strand.pods().stream().limit(12).forEach(pod -> detail.getChildren().add(podRow(pod)));
            if (strand.pods().size() > 12) {
                detail.getChildren().add(Parts.quiet("+" + (strand.pods().size() - 12)));
            }
        }
        warned(cluster.events(strand));
    }

    /** How many copies run, changed here: nothing is asked before the new number is sent. */
    private Node copies(Kube.Workload one) {
        int count = copies >= 0 ? copies : one.desired();
        Button less = verb("−", () -> {
            copies = Math.max(0, count - 1);
            drawDetail();
        });
        less.setDisable(less.isDisable() || count <= 0);
        Button more = verb("+", () -> {
            copies = Math.min(KubeCommands.MOST_REPLICAS, count + 1);
            drawDetail();
        });
        more.setDisable(more.isDisable() || count >= KubeCommands.MOST_REPLICAS);
        Label number = new Label(String.valueOf(count));
        number.getStyleClass().add("fetch-host");
        number.setMinWidth(26);
        number.setAlignment(Pos.CENTER);
        HBox row = Parts.fact(Words.context("count", "copies"), "", null, less, number, more);
        if (count != one.desired()) {
            Button apply = KuboCard.small(count == 0 ? t("stop it") : Words.context("memory", "set it"), () -> {
                copies = -1;
                act(t("asking for {0}", KubeWords.copies(count)), () -> service.scale(one, count),
                        count == 0 ? t("{0} is stopped", one.name()) : t("{0}: {1} asked for", one.name(),
                                KubeWords.copies(count)));
            });
            apply.setDisable(acting);
            on(apply, () -> ActionPreview.Scene.of(ActionPreview.Verb.SCALE, one.name(), Glyph.Kind.BOX)
                    .units(one.desired(), KubeWords::copies).running(one.desired() > 0).to(count));
            row.getChildren().add(apply);
        }
        return row;
    }

    /** Why something does not run: the cause in words, what it said last, and what can be done about it. */
    private void why(Kube.Strand strand, Kube.Pod pod) {
        if (pod == null || pod.cause() == Kube.Cause.NONE || pod.cause() == Kube.Cause.STARTING) {
            return;
        }
        Color colour = KubeWords.colour(pod.health());
        Kube.Workload one = strand == null ? null : strand.workload();
        boolean fits = one != null && one.lasting();
        List<Node> after = new ArrayList<>();
        if (fits && (pod.cause() == Kube.Cause.OUT_OF_MEMORY || pod.cause() == Kube.Cause.NO_MEMORY)) {
            after.add(KuboCard.small(t("change its memory"), () -> memory(strand)));
        }
        detail.getChildren().add(Parts.fact(t("why"), KubeWords.state(pod), colour, after.toArray(Node[]::new)));
        switch (pod.cause()) {
            case OUT_OF_MEMORY -> {
                // For the workload, what it uses and may take is told further down.
                if (pod.share().memoryLimit() > 0 && !podKey.isEmpty()) {
                    detail.getChildren().add(Parts.fact(t("at most"), KubeWords.bytes(pod.share().memoryLimit()),
                            null));
                }
                lastWords(pod);
            }
            case EXITS -> lastWords(pod);
            case NO_MEMORY -> {
                long free = cluster.mostFree();
                detail.getChildren().add(Parts.fact(t("asks for"), KubeWords.bytes(pod.share().memory())
                        + (free < 0 ? "" : "  ·  " + t("a node has {0} left", KubeWords.bytes(free))), null));
            }
            default -> {
                if (!pod.message().isEmpty()) {
                    detail.getChildren().add(KuboCard.mono(pod.message()));
                }
            }
        }
        if (pod.last() != null && pod.last().at() != null) {
            detail.getChildren().add(Parts.fact(t("stopped"), Parts.ago(pod.last().at()) + "  ·  "
                    + KubeWords.restarts(pod.restarts()), null));
        }
    }

    /** The last lines a pod wrote before it ended: where it says why, most of the time. */
    private void lastWords(Kube.Pod pod) {
        String key = pod.namespace() + "/" + pod.name() + "/" + pod.restarts();
        List<String> said = lastWords.get(key);
        if (said == null) {
            if (service != null) {
                lastWords.put(key, List.of());
                worker.execute(() -> {
                    List<String> read = lastLines(pod);
                    Platform.runLater(() -> {
                        lastWords.put(key, read);
                        drawDetail();
                    });
                });
            }
            return;
        }
        if (!said.isEmpty()) {
            detail.getChildren().add(section(t("it said last"), ""));
            detail.getChildren().add(KuboCard.mono(String.join("\n", said)));
        }
    }

    private List<String> lastLines(Kube.Pod pod) {
        for (boolean before : new boolean[]{true, false}) {
            try {
                List<String> lines = service.logs(pod.namespace(), List.of(pod.name()), before, null).stream()
                        .filter(one -> !one.pod().isEmpty()).map(KubeLog.Line::text).toList();
                if (!lines.isEmpty()) {
                    return lines.subList(Math.max(0, lines.size() - 6), lines.size());
                }
            } catch (RuntimeException unread) {
                return List.of();
            }
        }
        return List.of();
    }

    /** What its pods use, against the most each may take. */
    private void use(Kube.Strand strand) {
        Kube.Share share = strand.workload().share();
        Kube.Pod fullest = strand.pods().stream().filter(one -> one.memory() >= 0)
                .max(java.util.Comparator.comparingLong(Kube.Pod::memory)).orElse(null);
        if (fullest != null) {
            memoryFact(fullest);
        } else if (share.memory() >= 0 || share.memoryLimit() >= 0) {
            detail.getChildren().add(Parts.fact(t("memory"), (share.memory() < 0 ? "" : t("{0} asked for",
                    KubeWords.bytes(share.memory()))) + (share.memoryLimit() < 0 ? "" : (share.memory() < 0 ? ""
                    : "  ·  ") + t("{0} at most", KubeWords.bytes(share.memoryLimit()))), null));
        }
        long cpu = strand.pods().stream().filter(one -> one.cpu() >= 0).mapToLong(Kube.Pod::cpu).sum();
        if (fullest != null) {
            detail.getChildren().add(Parts.fact(t("processor"), KubeWords.cpu(cpu) + (share.cpu() < 0 ? "" : "  ·  "
                    + t("{0} asked for", KubeWords.cpu(share.cpu() * Math.max(1, strand.pods().size())))), null));
        }
    }

    private void memoryFact(Kube.Pod pod) {
        long limit = pod.share().memoryLimit();
        double share = limit <= 0 ? -1 : pod.memory() / (double) limit;
        detail.getChildren().add(Parts.fact(t("memory"), KubeWords.bytes(pod.memory()) + "  ·  " + (limit <= 0
                ? t("no limit") : t("{0} at most", KubeWords.bytes(limit))), share >= 0.75 ? KubeWords.level(share)
                : null, share < 0 ? new Node[0] : new Node[]{Parts.bar(share, KubeWords.level(share), 60)}));
    }

    /** The versions it can go back to, for a deployment that had more than one. */
    private void versions(Kube.Workload one) {
        if (!one.kind().equals("deployment") || one.revision() < 2) {
            return;
        }
        String key = one.key() + "/" + one.revision();
        List<Kube.Version> known = versions.get(key);
        if (known == null) {
            if (service != null) {
                versions.put(key, List.of());
                worker.execute(() -> {
                    List<Kube.Version> read;
                    try {
                        read = service.versions(one);
                    } catch (RuntimeException unread) {
                        read = List.of();
                    }
                    List<Kube.Version> answer = read;
                    Platform.runLater(() -> {
                        versions.put(key, answer);
                        drawDetail();
                    });
                });
            }
            return;
        }
        if (known.size() < 2) {
            return;
        }
        detail.getChildren().add(section(t("versions"), ""));
        for (Kube.Version version : known.stream().limit(5).toList()) {
            VBox words = Parts.words(version.revision() + "  ·  " + KubeWords.images(version.images()),
                    version.current() ? t("runs now") : version.created() == null ? "" : Parts.ago(version.created()),
                    "fetch-value");
            HBox row = version.current() ? new HBox(10, words) : new HBox(10, words,
                    KuboCard.small(t("go back"), () -> confirmBack(one, version)));
            row.setAlignment(Pos.CENTER_LEFT);
            detail.getChildren().add(row);
        }
    }

    private Node podRow(Kube.Pod pod) {
        VBox words = Parts.words(KubeWords.tail(pod), KubeWords.state(pod) + (pod.node().isEmpty() ? "" : "  ·  "
                + pod.node()) + (pod.memory() < 0 ? "" : "  ·  " + KubeWords.bytes(pod.memory())), "fetch-value");
        HBox row = new HBox(10, Parts.dot(KubeWords.colour(pod.health())), words, KuboCard.smallQuiet(t("see"),
                () -> pick(strandOf(pod), pod.namespace() + "/" + pod.name(), "")));
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void warned(List<Kube.Event> events) {
        List<Kube.Event> grouped = WarningList.grouped(events);
        if (grouped.isEmpty()) {
            return;
        }
        detail.getChildren().add(section(t("warnings"), ""));
        for (Kube.Event one : grouped.stream().limit(4).toList()) {
            Label words = KuboCard.line(one.message());
            words.setWrapText(true);
            detail.getChildren().add(new VBox(2, Parts.quiet(one.reason() + (one.count() > 1 ? "  ×" + one.count()
                    : "") + (one.last() == null ? "" : "  ·  " + Parts.ago(one.last()))), words));
        }
    }

    private void drawPod(Kube.Pod pod, Kube.Strand strand) {
        detail.getChildren().add(Parts.head(KubeWords.colour(pod.health()), pod.name(), KubeWords.state(pod)));
        List<Node> verbs = new ArrayList<>();
        verbs.add(verb(t("logs"), () -> view(View.LOGS)));
        verbs.add(on(verb(pod.owner().isEmpty() ? t("delete") : Words.context("pod", "replace it"), () -> confirmDelete(pod)),
                () -> podScene(pod)));
        verbs.add(verb(t("copy its name"), () -> copy(pod.name())));
        detail.getChildren().add(verbs(verbs));
        why(strand, pod);
        if (strand != null && !strand.workload().kind().equals("pod")) {
            detail.getChildren().add(Parts.fact(t("part of"), strand.workload().name(), null,
                    KuboCard.small(t("see"), () -> pick(strand.workload().key(), "", ""))));
        }
        if (!pod.node().isEmpty()) {
            boolean known = cluster.nodes().stream().anyMatch(one -> one.name().equals(pod.node()));
            detail.getChildren().add(Parts.fact(t("node"), pod.node(), null, !known ? new Node[0]
                    : new Node[]{KuboCard.small(t("see"), () -> pick("", "", pod.node()))}));
        }
        detail.getChildren().add(Parts.fact(t("made"), Parts.ago(pod.created()), null));
        if (pod.containers() > 1) {
            detail.getChildren().add(Parts.fact(t("containers"), t("{0} of {1} ready", pod.ready(), pod.containers()),
                    pod.ready() < pod.containers() ? KuboCard.AMBER : null));
        }
        if (pod.health() == Kube.Health.RUNNING && pod.restarts() > 0) {
            // It runs now, and did not always: how it ended is worth the same look.
            detail.getChildren().add(Parts.fact(t("before"), KubeWords.restarts(pod.restarts())
                    + (pod.last() == null ? "" : "  ·  " + (pod.last().outOfMemory() ? t("out of memory")
                    : t("stops with code {0}", pod.last().code())) + (pod.last().at() == null ? "" : "  ·  "
                    + Parts.ago(pod.last().at()))), KuboCard.AMBER));
        }
        if (pod.memory() >= 0) {
            memoryFact(pod);
            detail.getChildren().add(Parts.fact(t("processor"), KubeWords.cpu(pod.cpu()), null));
        }
        warned(cluster.events(pod));
    }

    private void drawNode(Kube.Node node) {
        List<Kube.Pod> pods = cluster.on(node).stream().filter(one -> one.health() != Kube.Health.DONE).toList();
        Kube.Share asked = cluster.asked(node);
        detail.getChildren().add(Parts.head(KubeWords.colour(node), node.name(), node.ready() ? node.closed()
                ? t("closed") : t("ready") : t("not ready")));
        List<Node> verbs = new ArrayList<>();
        verbs.add(verb(node.closed() ? t("open it") : t("close it"), () -> act(node.closed()
                ? t("opening {0}", node.name()) : t("closing {0}", node.name()), () -> service.close(node,
                !node.closed()), node.closed() ? t("{0} takes pods again", node.name())
                : t("{0} takes no new pod", node.name()))));
        List<Kube.Pod> moved = moved(pods);
        if (cluster.nodes().size() > 1 && !moved.isEmpty()) {
            verbs.add(verb(t("empty it"), () -> confirmEmpty(node, moved)));
        }
        detail.getChildren().add(verbs(verbs));
        for (String pressure : node.pressures()) {
            detail.getChildren().add(Parts.fact(t("why"), KubeWords.pressure(pressure), KuboCard.AMBER));
        }
        gauge(t("memory"), node.memoryUsed(), asked.memory(), node.memory(), KubeWords::bytes);
        gauge(t("processor"), node.cpuUsed(), asked.cpu(), node.cpu(), KubeWords::cpu);
        detail.getChildren().add(Parts.fact("pods", node.most() <= 0 ? String.valueOf(pods.size())
                : t("{0} of {1}", pods.size(), node.most()), null));
        if (!node.roles().isEmpty()) {
            detail.getChildren().add(Parts.fact(t("role"), node.roles(), null));
        }
        detail.getChildren().add(Parts.fact(t("version"), node.version(), null));
        List<Kube.Pod> heavy = pods.stream().filter(one -> one.memory() >= 0)
                .sorted(java.util.Comparator.comparingLong(Kube.Pod::memory).reversed()).limit(8).toList();
        if (!heavy.isEmpty()) {
            detail.getChildren().add(section(t("takes the memory"), ""));
            long most = Math.max(1, heavy.get(0).memory());
            for (Kube.Pod pod : heavy) {
                Label size = Parts.quiet(KubeWords.bytes(pod.memory()));
                size.setMinWidth(64);
                size.setAlignment(Pos.CENTER_RIGHT);
                HBox row = new HBox(10, Parts.words(pod.name(), pod.namespace(), "fetch-value"),
                        Parts.bar(pod.memory() / (double) most, KuboCard.GREEN, 60), size,
                        KuboCard.smallQuiet(t("see"), () -> pick(strandOf(pod), pod.namespace() + "/" + pod.name(),
                                "")));
                row.setAlignment(Pos.CENTER_LEFT);
                detail.getChildren().add(row);
            }
        }
        warned(cluster.events(node));
    }

    /** What is used of what there is, and what is asked for, which is what fills it as far as placing goes. */
    private void gauge(String name, long used, long asked, long all,
                       java.util.function.LongFunction<String> words) {
        double full = all <= 0 ? 0 : asked / (double) all;
        if (used >= 0) {
            double share = all <= 0 ? 0 : used / (double) all;
            detail.getChildren().add(Parts.fact(name, t("{0} used of {1}", words.apply(used), words.apply(all)),
                    share >= 0.75 ? KubeWords.level(share) : null, Parts.bar(share, KubeWords.level(share), 60)));
        }
        detail.getChildren().add(Parts.fact(used >= 0 ? "" : name, t("{0} asked for", words.apply(asked))
                + (used >= 0 ? "" : "  /  " + words.apply(all)), full >= 0.95 ? KuboCard.AMBER : null,
                Parts.bar(full, Heart.LILAC, 60)));
    }

    // Logs

    /** The pod picked, or the pods of the workload picked: those that wrote something first. */
    private List<Kube.Pod> writers() {
        Kube.Pod pod = pod();
        Kube.Strand strand = strand();
        return pod != null ? List.of(pod) : strand == null ? List.of() : strand.pods().stream()
                .filter(one -> !one.node().isEmpty()).limit(KubeCommands.MOST_LOGS).toList();
    }

    /** What is picked ended by itself: what it wrote before is what is looked for. */
    private boolean crashed() {
        return !writers().isEmpty() && writers().stream().allMatch(one -> one.last() != null
                && one.health() == Kube.Health.FAILING);
    }

    private void readLogs(boolean before) {
        List<Kube.Pod> pods = writers();
        String of = podKey.isEmpty() ? strandKey : podKey;
        logsOf = of;
        logsBefore = before;
        boardTile.setTag(of.isEmpty() ? "" : of.substring(of.lastIndexOf('/') + 1));
        logs.clear(pods.size() > 1, before, pods.stream().anyMatch(one -> one.last() != null
                || one.restarts() > 0), pods.isEmpty() ? Parts.muted(t("nothing picked")) : waiting(t("reading")));
        if (!pods.isEmpty()) {
            fetchLogs(of, pods, before, null);
        }
    }

    private void followLogs() {
        if (view == View.LOGS && shown && !logsBefore && !logsReading && logs.last() != null && getScene() != null
                && com.kubo.command.Attention.holds(attention) && logsPace.rested()) {
            List<Kube.Pod> pods = writers();
            if (!pods.isEmpty()) {
                fetchLogs(logsOf, pods, false, logs.last());
            }
        }
    }

    private void fetchLogs(String of, List<Kube.Pod> pods, boolean before, Instant since) {
        if (service == null) {
            return;
        }
        logsReading = true;
        logsPace.begins();
        worker.execute(() -> {
            List<KubeLog.Line> read = null;
            String trouble = null;
            try {
                read = service.logs(pods.get(0).namespace(), pods.stream().map(Kube.Pod::name).toList(), before,
                        since);
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            List<KubeLog.Line> answer = read;
            String said = trouble;
            Platform.runLater(() -> {
                logsReading = false;
                logsPace.ends();
                if (closed || !of.equals(logsOf) || before != logsBefore) {
                    return;
                }
                if (answer != null) {
                    // Read again after a pause: only what its pods wrote, not what kubectl says of the others.
                    logs.add(since == null ? answer : answer.stream().filter(one -> !one.pod().isEmpty()).toList());
                } else if (since == null) {
                    logs.failed(said);
                }
            });
        });
    }

    // Doing

    private Consumer<String> closing(Consumer<String> card) {
        return ConfirmCard.closing(card, this::hideOverlay);
    }

    private void act(String doing, Supplier<CommandEntry> action, String done) {
        work(doing, action, done, trouble -> { });
    }

    /** @param after told null once it is done, or what went wrong */
    private void work(String doing, Supplier<CommandEntry> action, String done, Consumer<String> after) {
        if (acting || service == null) {
            return;
        }
        acting = true;
        begin(doing);
        drawDetail();
        worker.execute(() -> {
            String trouble;
            try {
                CommandEntry entry = action.get();
                String said = Kube.problem(entry.output() + "\n" + entry.error());
                trouble = entry.success() ? null : said.isEmpty() ? t("kubectl refused (code {0})", entry.exitCode())
                        : said;
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> {
                end();
                acting = false;
                after.accept(said);
                read(true);
                drawDetail();
                // The reading says how the cluster does: what was just done is said over it.
                Platform.runLater(() -> notice(said == null ? done : Parts.lower(said), said != null));
            });
        });
    }

    private void confirmRestart(Kube.Workload one, List<Kube.Service> served) {
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, t("restart {0}?", one.name()), "", null, t("restart"),
                false, done -> work(t("restarting {0}", one.name()), () -> service.restart(one),
                t("{0} is restarting", one.name()), closing(done)), this::hideOverlay);
        card.picture(ActionPreview.picture(restartScene(one, served)));
        showOverlay(card);
    }

    private void confirmBack(Kube.Workload one, Kube.Version version) {
        ConfirmCard card = new ConfirmCard(Glyph.Kind.PULSE, t("{0} back to version {1}?", one.name(),
                version.revision()), KubeWords.images(version.images()), null, t("go back"), false,
                done -> work(t("going back"), () -> service.goBack(one, version.revision()),
                        t("{0} goes back to version {1}", one.name(), version.revision()), closing(done)),
                this::hideOverlay);
        card.picture(ActionPreview.picture(restartScene(one, cluster.serving(one)).called(t("go back"))));
        showOverlay(card);
    }

    private void confirmDelete(Kube.Pod pod) {
        boolean alone = pod.owner().isEmpty();
        ConfirmCard card = new ConfirmCard(alone ? Glyph.Kind.TRASH : Glyph.Kind.PULSE, alone
                ? t("delete {0}?", pod.name()) : t("replace {0}?", pod.name()), "", alone ? pod.name() : null,
                alone ? t("delete") : Words.context("pod", "replace it"),
                alone, done -> work(alone ? t("deleting") : t("replacing"), () -> service.deletePod(pod), alone
                ? t("{0} is deleted", pod.name()) : t("{0} is being replaced", pod.name()), closing(done)),
                this::hideOverlay);
        card.picture(ActionPreview.picture(podScene(pod)));
        showOverlay(card);
    }

    /** The pods a node gives to the others when it is emptied: those every node runs stay where they are. */
    private static List<Kube.Pod> moved(List<Kube.Pod> pods) {
        return pods.stream().filter(one -> !one.owner().startsWith("daemonset/") && !one.owner().startsWith("node/"))
                .toList();
    }

    private void confirmEmpty(Kube.Node node, List<Kube.Pod> moved) {
        // Kubernetes moves none of them while one has nothing to make it again.
        List<String> alone = moved.stream().filter(one -> one.owner().isEmpty()).map(Kube.Pod::name).toList();
        ConfirmCard card = new ConfirmCard(Glyph.Kind.POWER, t("empty {0}?", node.name()), alone.isEmpty() ? ""
                : t("nothing makes {0} again: the node will close, not empty", String.join(", ", alone)), null,
                t("empty it"), false, done -> work(t("emptying {0}", node.name()), () -> service.empty(node),
                t("{0} is empty", node.name()), closing(done)), this::hideOverlay);
        if (alone.isEmpty()) {
            card.picture(ActionPreview.picture(emptyScene(node.name(), moved.size())));
        }
        showOverlay(card);
    }

    private void memory(Kube.Strand strand) {
        Kube.Workload one = strand.workload();
        Kube.Pod dead = strand.pods().stream().filter(pod -> pod.last() != null && pod.last().outOfMemory())
                .findFirst().orElse(null);
        long used = strand.pods().stream().mapToLong(Kube.Pod::memory).max().orElse(-1);
        showOverlay(new MemoryCard(one, dead == null ? "" : dead.last().container(), used, cluster.mostFree(),
                (container, asked, most, done) -> work(t("changing its memory"), () -> service.memory(one, container,
                        asked, most), t("{0} starts again with it", one.name()), trouble -> {
                    done.accept(trouble);
                    if (trouble == null) {
                        hideOverlay();
                    }
                }), this::hideOverlay));
    }

    /**
     * A rollout restart, as Kubernetes plays it: a deployment starts each new pod before it lets an old one go,
     * so something answers throughout; one told to recreate stops them all first; the others go one by one.
     */
    private static ActionPreview.Scene restartScene(Kube.Workload one, List<Kube.Service> served) {
        ActionPreview.Verb verb = one.rolls() ? ActionPreview.Verb.ROLL : one.kind().equals("deployment")
                ? ActionPreview.Verb.RESTART : ActionPreview.Verb.RESTART_EACH;
        // Those of a stateful set have a number, and go from the last to the first.
        List<String> pods = one.kind().equals("statefulset") ? java.util.stream.IntStream.range(0, one.desired())
                .mapToObj(i -> "pod " + (one.desired() - 1 - i)).toList() : List.of();
        return ActionPreview.Scene.of(verb, one.name(), Glyph.Kind.BOX).units(one.desired(), KubeWords::copies)
                .named(pods).running(one.ready() > 0).at(served.isEmpty() ? "" : served.get(0).name());
    }

    /** A pod with an owner is made again by it, while the others of the same owner run on; one without is gone. */
    private ActionPreview.Scene podScene(Kube.Pod pod) {
        boolean alone = pod.owner().isEmpty();
        int others = alone ? 0 : (int) strands.stream().filter(one -> one.pods().contains(pod)).limit(1)
                .flatMap(one -> one.pods().stream()).filter(one -> !one.equals(pod) && one.ready() > 0).count();
        return ActionPreview.Scene.of(alone ? ActionPreview.Verb.REMOVE : ActionPreview.Verb.RECREATE, pod.name(),
                Glyph.Kind.BOX).running(pod.ready() > 0).beside(others == 0 ? "" : KubeWords.pods(others))
                .says(alone ? t("deleted for good, nothing makes it again") : "")
                .deleting(List.of(t("its log"), t("what it wrote inside")));
    }

    /** A node emptied: its pods are ended there and made again elsewhere, without what they had written inside. */
    static ActionPreview.Scene emptyScene(String node, int pods) {
        return ActionPreview.Scene.of(ActionPreview.Verb.RECREATE, node, Glyph.Kind.SERVER).units(pods, KubeWords::pods)
                .called(t("empty it")).says(pods == 1 ? t("starts again on another node, cut meanwhile")
                        : t("start again on other nodes, cut meanwhile"))
                .deleting(pods == 1 ? List.of(t("its log"), t("what it wrote inside"))
                        : List.of(t("their logs"), t("what they wrote inside")));
    }

    private void copy(String text) {
        ClipboardContent content = new ClipboardContent();
        content.putString(text);
        Clipboard.getSystemClipboard().setContent(content);
        notice(t("copied"), false);
    }

    // Pieces

    private Button verb(String words, Runnable act) {
        Button button = action(words, act);
        button.setDisable(acting);
        return button;
    }

    private static Button on(Button button, Supplier<ActionPreview.Scene> scene) {
        ActionPreview.on(button, scene);
        return button;
    }

    private static Node verbs(List<Node> buttons) {
        FlowPane row = new FlowPane(16, 6, buttons.toArray(Node[]::new));
        row.setPadding(new Insets(0, 0, 6, 0));
        return row;
    }

    private static Node section(String name, String after) {
        Label title = new Label(name);
        title.getStyleClass().add("db-section");
        Region rule = Parts.rule();
        HBox.setHgrow(rule, Priority.ALWAYS);
        rule.setMaxWidth(Double.MAX_VALUE);
        HBox row = new HBox(10, title, Parts.quiet(after), rule);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 0, 0, 0));
        return row;
    }

    // Previews

    /** Only for the previews: a cluster read, with this picked: a workload's key, a pod or a node. */
    public void showForPreview(Kube.Cluster read, String strand, String pod, String node) {
        loom.still();
        apply(read);
        if (!strand.isEmpty() || !pod.isEmpty() || !node.isEmpty()) {
            pick(strand, pod, node);
        }
        draw();
    }

    /** Only for the previews: what a pod said last and the versions of a deployment, as if they were read. */
    public void knownForPreview(String pod, List<String> words, String deployment, List<Kube.Version> known) {
        lastWords.put(pod, words);
        versions.put(deployment, known);
        drawDetail();
    }

    /** Only for the previews: this drawing. */
    public void viewForPreview(String name) {
        view(View.valueOf(name));
    }

    /** Only for the previews: the card that changes the memory of what is picked. */
    public void memoryForPreview() {
        memory(strand());
    }
}
