package com.kubo.ui.kubernetes;

import com.kubo.kubernetes.Kube;
import com.kubo.kubernetes.KubeCommands;
import com.kubo.kubernetes.KubeService;
import com.kubo.ui.ConfirmCard;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.ScreenFrame;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.util.Duration;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * A Kubernetes cluster: its workloads with one dot per copy they should run, lit when that copy is ready; their
 * pods and why one is not running; the machines under them; and the few things done to a cluster in a day.
 *
 * <p>Picking a workload shows its pods and the services that send it traffic, and lets it be restarted or run with
 * more or fewer copies. Picking a pod shows where it runs and how often it restarted, its last lines, and lets it be
 * deleted so its workload makes a fresh one.
 */
public final class KubeScope extends ScreenFrame {

    public static final String ATTENTION = "KUBERNETES";

    private static final Set<String> SYSTEM = Set.of("kube-system", "kube-public", "kube-node-lease");

    private enum Only { ALL, RUNNING, STARTING, FAILING }

    private enum Bottom { NODES, LOGS, SERVICES }

    /** What the screen needs from the window around it. */
    public interface Hands {
        void software();
    }

    private final KubeService service;
    private final Hands hands;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-kubernetes");
        thread.setDaemon(true);
        return thread;
    });
    private final Timeline poll = new Timeline(new KeyFrame(Duration.seconds(12), event -> quietRead()));

    private final TextField search = new TextField();
    private final ToggleButton system = new ToggleButton("system namespaces");
    private final Stat workloadsStat = new Stat("workloads", KuboCard.CYAN, () -> only(Only.ALL));
    private final Stat runningStat = new Stat("pods running", KuboCard.GREEN, () -> only(Only.RUNNING));
    private final Stat startingStat = new Stat("starting", KuboCard.AMBER, () -> only(Only.STARTING));
    private final Stat failingStat = new Stat("failing", KuboCard.RED, () -> only(Only.FAILING));
    private final Stat restartsStat = new Stat("restarts", KuboCard.VIOLET, () -> { });
    private final Stat nodesStat = new Stat("nodes ready", KuboCard.GREEN, () -> setBottom(Bottom.NODES));
    private final VBox workloadsBox = new VBox(2);
    private final VBox podsBox = new VBox(2);
    private final VBox detail = new VBox(8);
    private final VBox bottomBox = new VBox(2);
    private final VBox emptyBox = new VBox(12);
    private final Button nodesTab = action("nodes", () -> setBottom(Bottom.NODES));
    private final Button logsTab = action("logs", () -> setBottom(Bottom.LOGS));
    private final Button servicesTab = action("services", () -> setBottom(Bottom.SERVICES));
    private final HBox tiles;
    private HBox stats;
    private final Tile workloadsTile;
    private final Tile podsTile;
    private final Tile detailTile;
    private final Tile bottomTile;

    private Kube.Cluster cluster;
    private String problem;
    private boolean present = true;
    private boolean searched;
    private Kube.Workload workload;
    private Kube.Pod pod;
    private Only only = Only.ALL;
    private Bottom bottom = Bottom.NODES;
    private String logs;
    private boolean logsLoading;
    private int wanted = -1;
    private boolean reading;
    private boolean acting;
    private boolean closed;

    public KubeScope(KubeService service, Hands hands, String who) {
        super("kubernetes");
        this.service = service;
        this.hands = hands;
        setWho(who);
        setSoftware(hands::software);

        search.getStyleClass().add("kfind");
        search.setPromptText("a namespace or a name");
        search.setPrefColumnCount(20);
        search.setMinWidth(210);
        search.textProperty().addListener((observable, before, text) -> drawLists());
        system.getStyleClass().add("kfilter");
        system.setFocusTraversable(false);
        system.setOnAction(event -> drawLists());
        addActions(search, system, separator(), action("re-read", () -> read(false)),
                action("?", () -> showOverlay(help())));

        workloadsStat.setTip("deployments, statefulsets and daemonsets: click to show every pod");
        runningStat.setTip("pods running with every container ready: click to show only them");
        startingStat.setTip("pods on their way up, or not ready yet");
        failingStat.setTip("pods crashing, refused their image, or out of memory");
        restartsStat.setTip("how many times the containers of these pods were started again");
        stats = new HBox(10, workloadsStat, runningStat, startingStat, failingStat, restartsStat, nodesStat);

        workloadsTile = new Tile("workloads", Parts.column(workloadsBox, null)).accent("tile-cyan");
        podsTile = new Tile("pods", Parts.column(podsBox, null)).accent("tile-green");
        detail.setMinWidth(0);
        detailTile = new Tile("picked", Parts.scroll(detail)).accent("tile-violet");
        HBox bottomTabs = new HBox(16, nodesTab, logsTab, servicesTab);
        bottomTabs.setAlignment(Pos.CENTER_LEFT);
        bottomTile = new Tile("cluster", Parts.column(bottomBox, bottomTabs)).accent("tile-amber");
        for (Tile tile : new Tile[]{workloadsTile, podsTile, detailTile, bottomTile}) {
            tile.setMinHeight(170);
            VBox.setVgrow(tile, Priority.ALWAYS);
        }
        VBox left = new VBox(18, workloadsTile, podsTile);
        VBox right = new VBox(18, detailTile, bottomTile);
        HBox.setHgrow(left, Priority.ALWAYS);
        left.setMinWidth(480);
        right.setMinWidth(400);
        right.setPrefWidth(520);
        right.setMaxWidth(600);
        tiles = new HBox(18, left, right);
        VBox.setVgrow(tiles, Priority.ALWAYS);
        emptyBox.setMinHeight(Region.USE_PREF_SIZE);
        VBox page = new VBox(16, stats, emptyBox, tiles);
        page.getStyleClass().addAll("home-body", "tiles");
        setBody(page);
        poll.setCycleCount(Timeline.INDEFINITE);
        draw();
    }

    // Reading

    public void start() {
        if (service == null || closed) {
            return;
        }
        begin("looking for kubectl");
        worker.execute(() -> {
            boolean here;
            try {
                here = service.present();
            } catch (RuntimeException failed) {
                here = false;
            }
            boolean found = here;
            Platform.runLater(() -> {
                end();
                present = found;
                searched = true;
                if (found) {
                    read(false);
                    poll.play();
                } else {
                    draw();
                }
            });
        });
    }

    public void rootChanged() {
        if (service != null) {
            service.forgetRoot();
        }
        read(false);
    }

    public void shutdown() {
        closed = true;
        poll.stop();
        dispose();
        worker.shutdownNow();
    }

    private void quietRead() {
        if (!busy() && !acting && cluster != null && getScene() != null && getScene().getWindow() != null
                && getScene().getWindow().isFocused()) {
            read(true);
        }
    }

    private void read(boolean quiet) {
        if (service == null || reading || closed || !present) {
            return;
        }
        reading = true;
        if (!quiet) {
            begin("asking the cluster");
        }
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
                if (!quiet) {
                    end();
                }
                if (closed) {
                    return;
                }
                if (answer != null) {
                    cluster = answer;
                    problem = null;
                    keepPicks();
                } else if (!quiet || cluster == null) {
                    problem = said;
                    troubled(said);
                }
                draw();
            });
        });
    }

    /** After a reading, the workload and pod picked are found again in it, by name. */
    private void keepPicks() {
        if (workload != null) {
            String key = workload.key();
            workload = cluster.workloads().stream().filter(one -> one.key().equals(key)).findFirst().orElse(null);
        }
        if (pod != null) {
            String key = pod.namespace() + "/" + pod.name();
            pod = cluster.pods().stream().filter(one -> (one.namespace() + "/" + one.name()).equals(key))
                    .findFirst().orElse(null);
        }
    }

    private void loadLogs() {
        if (pod == null || service == null) {
            return;
        }
        Kube.Pod asked = pod;
        logs = null;
        logsLoading = true;
        drawBottom();
        worker.execute(() -> {
            String text;
            try {
                text = service.logs(asked);
            } catch (RuntimeException failed) {
                text = "kubo could not read them: " + failed.getMessage();
            }
            String read = text;
            Platform.runLater(() -> {
                if (asked.equals(pod)) {
                    logsLoading = false;
                    logs = read;
                    drawBottom();
                }
            });
        });
    }

    private void act(String doing, java.util.function.Supplier<com.kubo.command.CommandEntry> action, String done) {
        if (acting || service == null) {
            return;
        }
        acting = true;
        begin(doing);
        drawDetail();
        worker.execute(() -> {
            String trouble;
            try {
                var entry = action.get();
                trouble = entry.success() ? null : Kube.problem(entry.output() + "\n" + entry.error()).isEmpty()
                        ? "kubectl said no (exit " + entry.exitCode() + ")"
                        : Kube.problem(entry.output() + "\n" + entry.error());
            } catch (RuntimeException failed) {
                trouble = failed.getMessage();
            }
            String said = trouble;
            Platform.runLater(() -> {
                end();
                acting = false;
                notice(said == null ? done : Parts.lower(said), said != null);
                read(true);
                drawDetail();
            });
        });
    }

    // Drawing

    private void draw() {
        emptyBox.getChildren().clear();
        boolean missing = searched && !present;
        boolean failed = present && cluster == null && problem != null;
        Parts.show(emptyBox, missing || failed);
        Parts.show(tiles, !missing && !failed);
        Parts.show(stats, !missing && !failed);
        if (missing) {
            emptyBox.getChildren().add(Parts.empty(Glyph.Kind.BOX, KuboCard.CYAN, "no kubernetes here",
                    "kubo looked for kubectl, k3s and microk8s on this server and found none."));
        } else if (failed) {
            boolean root = service != null && service.needsRoot();
            emptyBox.getChildren().add(Parts.empty(root ? Glyph.Kind.LOCK : Glyph.Kind.CROSS,
                    root ? KuboCard.AMBER : KuboCard.RED, root ? "the cluster wants root"
                            : "the cluster did not answer",
                    root ? "this account cannot read the cluster's settings. with k3s only root can: turn root on "
                            + "with the button at the top right." : Parts.lower(problem)));
        }
        drawStats();
        drawLists();
        drawDetail();
        drawBottom();
        if (cluster != null) {
            setWho((cluster.context().isEmpty() ? "" : cluster.context() + "  ·  ") + cluster.nodes().size()
                    + (cluster.nodes().size() == 1 ? " node" : " nodes"));
            setFacts(cluster.metrics() ? "metrics on" : "no metrics-server", cluster.nodes().isEmpty() ? ""
                    : "kubernetes " + cluster.nodes().get(0).version());
            setTally(cluster.workloads().size() + " workloads  ·  " + cluster.pods().size() + " pods");
        }
    }

    private void drawStats() {
        if (cluster == null) {
            for (Stat stat : new Stat[]{workloadsStat, runningStat, startingStat, failingStat, restartsStat,
                    nodesStat}) {
                stat.set("—", true);
            }
            return;
        }
        List<Kube.Pod> pods = visiblePods(false);
        workloadsStat.set(visibleWorkloads().size());
        runningStat.set(pods.stream().filter(one -> one.health() == Kube.Health.RUNNING).count());
        startingStat.set(pods.stream().filter(one -> one.health() == Kube.Health.STARTING).count());
        failingStat.set(pods.stream().filter(one -> one.health() == Kube.Health.FAILING).count());
        restartsStat.set(pods.stream().mapToLong(Kube.Pod::restarts).sum());
        long ready = cluster.nodes().stream().filter(Kube.Node::ready).count();
        nodesStat.set(ready + " / " + cluster.nodes().size(), false);
        workloadsStat.setLit(only == Only.ALL);
        runningStat.setLit(only == Only.RUNNING);
        startingStat.setLit(only == Only.STARTING);
        failingStat.setLit(only == Only.FAILING);
    }

    private void only(Only which) {
        only = only == which && which != Only.ALL ? Only.ALL : which;
        if (which != Only.ALL) {
            workload = null;
        }
        drawStats();
        drawLists();
    }

    private void drawLists() {
        drawStats();
        workloadsBox.getChildren().clear();
        podsBox.getChildren().clear();
        if (cluster == null) {
            return;
        }
        List<Kube.Workload> workloads = visibleWorkloads();
        workloadsTile.setTag(String.valueOf(workloads.size()));
        for (Kube.Workload one : workloads) {
            workloadsBox.getChildren().add(workloadRow(one));
        }
        if (workloads.isEmpty()) {
            workloadsBox.getChildren().add(Parts.muted("no workload matches"));
        }
        List<Kube.Pod> pods = visiblePods(true);
        podsTile.setTitle(workload != null ? "pods  ·  " + workload.name() : only == Only.ALL ? "pods"
                : "pods  ·  " + only.name().toLowerCase(Locale.ROOT));
        podsTile.setTag(String.valueOf(pods.size()));
        for (Kube.Pod one : pods) {
            podsBox.getChildren().add(podRow(one));
        }
        if (pods.isEmpty()) {
            podsBox.getChildren().add(Parts.headline(Glyph.Kind.CHECK, KuboCard.GREEN, only == Only.FAILING
                    ? "nothing is failing" : "no pod here"));
        }
    }

    private List<Kube.Workload> visibleWorkloads() {
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        return cluster.workloads().stream()
                .filter(one -> system.isSelected() || !SYSTEM.contains(one.namespace()))
                .filter(one -> text.isEmpty() || (one.namespace() + "/" + one.name()).contains(text))
                .sorted(Comparator.comparing((Kube.Workload one) -> one.healthy())
                        .thenComparing(Kube.Workload::namespace).thenComparing(Kube.Workload::name))
                .toList();
    }

    private List<Kube.Pod> visiblePods(boolean picked) {
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        return cluster.pods().stream()
                .filter(one -> system.isSelected() || !SYSTEM.contains(one.namespace()))
                .filter(one -> text.isEmpty() || (one.namespace() + "/" + one.name()).contains(text)
                        || one.owner().contains(text))
                .filter(one -> !picked || workload == null || one.namespace().equals(workload.namespace())
                        && one.owner().equals(workload.kind() + "/" + workload.name()))
                .filter(one -> !picked || only == Only.ALL || only == Only.RUNNING && one.health() == Kube.Health.RUNNING
                        || only == Only.STARTING && one.health() == Kube.Health.STARTING
                        || only == Only.FAILING && one.health() == Kube.Health.FAILING)
                .sorted(Comparator.comparing((Kube.Pod one) -> one.health().ordinal() == 2 ? 0 : 1)
                        .thenComparing(Kube.Pod::namespace).thenComparing(Kube.Pod::name))
                .toList();
    }

    private Node workloadRow(Kube.Workload one) {
        Color colour = colour(one);
        VBox words = Parts.words(one.name(), one.namespace() + "  ·  " + one.kind() + "  ·  "
                + (one.images().isEmpty() ? "" : shortImage(one.images().get(0))), "kaddress");
        Label count = Parts.quiet(one.ready() + " / " + one.desired());
        count.setMinWidth(46);
        count.setAlignment(Pos.CENTER_RIGHT);
        HBox row = Parts.row(Glyph.of(Glyph.Kind.BOX, 15, KuboCard.terminal(colour)), words, copies(one), count);
        if (one.equals(workload)) {
            Parts.picked(row, colour);
        }
        row.setOnMouseClicked(event -> {
            workload = one.equals(workload) ? null : one;
            pod = null;
            only = Only.ALL;
            wanted = -1;
            drawLists();
            drawDetail();
        });
        return row;
    }

    /** One dot per copy the workload should run: full when that copy is ready, a ring when it is not. */
    private static Node copies(Kube.Workload one) {
        HBox dots = new HBox(4);
        dots.setAlignment(Pos.CENTER_LEFT);
        int shown = Math.min(one.desired(), 10);
        for (int i = 0; i < shown; i++) {
            Circle dot = new Circle(4);
            if (i < one.ready()) {
                dot.setFill(KuboCard.GREEN);
            } else {
                dot.setFill(Color.TRANSPARENT);
                dot.setStroke(KuboCard.AMBER);
                dot.setStrokeWidth(1.4);
            }
            dots.getChildren().add(dot);
        }
        if (one.desired() > 10) {
            dots.getChildren().add(Parts.quiet("+" + (one.desired() - 10)));
        }
        if (one.desired() == 0) {
            dots.getChildren().add(Parts.quiet("stopped"));
        }
        dots.setMinWidth(Region.USE_PREF_SIZE);
        return dots;
    }

    private Node podRow(Kube.Pod one) {
        Color colour = colour(one.health());
        VBox words = Parts.words(one.name(), one.namespace() + "  ·  " + (one.node().isEmpty() ? "no node yet"
                : one.node()) + "  ·  " + Parts.ago(one.created()), "fetch-value");
        HBox row = Parts.row(Parts.dot(colour), words);
        if (!one.reason().isEmpty() && one.health() != Kube.Health.RUNNING) {
            row.getChildren().add(KuboCard.pill(one.reason().toLowerCase(Locale.ROOT), colour));
        }
        Label restarts = Parts.quiet(one.restarts() == 0 ? "" : "↻ " + one.restarts());
        restarts.setStyle("-fx-text-fill: " + KuboCard.hex(one.restarts() >= 5 ? KuboCard.RED : KuboCard.AMBER)
                + ";");
        restarts.setMinWidth(36);
        Label ready = Parts.quiet(one.ready() + "/" + one.containers());
        ready.setMinWidth(30);
        Label use = Parts.quiet(one.cpu().isEmpty() ? "" : one.cpu() + "  " + one.memory());
        use.setMinWidth(86);
        row.getChildren().addAll(restarts, ready, use);
        if (one.equals(pod)) {
            Parts.picked(row, colour);
        }
        row.setOnMouseClicked(event -> {
            pod = one.equals(pod) ? null : one;
            drawLists();
            drawDetail();
            if (pod != null && bottom == Bottom.LOGS) {
                loadLogs();
            }
        });
        return row;
    }

    private void drawDetail() {
        detail.getChildren().clear();
        if (pod != null) {
            drawPod(pod);
            return;
        }
        if (workload != null) {
            drawWorkload(workload);
            return;
        }
        detailTile.setTitle("picked");
        detailTile.setTag("");
        detail.getChildren().add(Parts.muted(cluster == null ? "" : "pick a workload or a pod"));
    }

    private void drawWorkload(Kube.Workload one) {
        Color colour = colour(one);
        detailTile.setTitle(one.kind());
        detailTile.setTag(one.namespace());
        detail.getChildren().add(Parts.head(colour, one.name(), one.desired() == 0 ? "stopped"
                : one.ready() + " of " + one.desired() + " ready"));
        detail.getChildren().add(Parts.fact("namespace", one.namespace(), null));
        detail.getChildren().add(Parts.fact("copies", one.desired() + " wanted  ·  " + one.ready() + " ready  ·  "
                + one.updated() + " up to date", one.healthy() ? null : KuboCard.AMBER));
        for (String image : one.images()) {
            detail.getChildren().add(Parts.fact("image", image, null));
        }
        detail.getChildren().add(Parts.fact("created", Parts.ago(one.created()), null));
        List<Kube.Service> serving = cluster == null ? List.of() : cluster.services().stream()
                .filter(service -> service.serves(one)).toList();
        if (serving.isEmpty()) {
            detail.getChildren().add(Parts.fact("reached by", "no service: nothing sends it traffic",
                    KuboCard.GREY));
        }
        for (Kube.Service service : serving) {
            detail.getChildren().add(Parts.fact("reached by", service.name() + "  ·  "
                    + service.type().toLowerCase(Locale.ROOT) + "  ·  " + service.ports()
                    + (service.external().isEmpty() ? "" : "  ·  " + service.external()),
                    service.type().equals("ClusterIP") ? null : KuboCard.CYAN));
        }
        detail.getChildren().add(Parts.rule());
        Button restart = action("restart", () -> confirmRestart(one));
        HBox actions = new HBox(14, restart);
        actions.setAlignment(Pos.CENTER_LEFT);
        if (one.scalable()) {
            int count = wanted >= 0 ? wanted : one.desired();
            Button less = action("−", () -> {
                wanted = Math.max(0, count - 1);
                drawDetail();
            });
            Button more = action("+", () -> {
                wanted = Math.min(KubeCommands.MOST_REPLICAS, count + 1);
                drawDetail();
            });
            less.setDisable(count <= 0);
            more.setDisable(count >= KubeCommands.MOST_REPLICAS);
            Label shown = new Label(String.valueOf(count));
            shown.getStyleClass().add("fetch-host");
            shown.setMinWidth(24);
            shown.setAlignment(Pos.CENTER);
            actions.getChildren().addAll(separator(), Parts.quiet("copies"), less, shown, more);
            if (count != one.desired()) {
                Button apply = action("apply", () -> {
                    wanted = -1;
                    act("asking for " + count + " copies of " + one.name(), () -> service.scale(one, count),
                            one.name() + " runs " + count + (count == 1 ? " copy" : " copies"));
                });
                apply.getStyleClass().add("apps-lit");
                actions.getChildren().add(apply);
            }
        }
        actions.getChildren().forEach(node -> node.setDisable(node.isDisable() || acting));
        detail.getChildren().add(actions);
    }

    private void drawPod(Kube.Pod one) {
        Color colour = colour(one.health());
        detailTile.setTitle("pod");
        detailTile.setTag(one.namespace());
        detail.getChildren().add(Parts.head(colour, one.name(), one.health().word()
                + (one.reason().isEmpty() || one.health() == Kube.Health.RUNNING ? ""
                : "  ·  " + one.reason().toLowerCase(Locale.ROOT))));
        Kube.Workload owner = owner(one);
        detail.getChildren().add(Parts.fact("belongs to", one.owner().isEmpty() ? "nothing: deleted, it is gone"
                : one.owner(), one.owner().isEmpty() ? KuboCard.AMBER : null, owner == null ? new Node[0]
                : new Node[]{KuboCard.smallQuiet("open", () -> {
                    workload = owner;
                    pod = null;
                    drawLists();
                    drawDetail();
                })}));
        detail.getChildren().add(Parts.fact("runs on", one.node().isEmpty() ? "no node yet" : one.node(), null));
        detail.getChildren().add(Parts.fact("containers", one.ready() + " of " + one.containers() + " ready",
                one.ready() < one.containers() ? KuboCard.AMBER : null));
        detail.getChildren().add(Parts.fact("restarts", String.valueOf(one.restarts()), one.restarts() >= 5
                ? KuboCard.RED : one.restarts() > 0 ? KuboCard.AMBER : null));
        detail.getChildren().add(Parts.fact("started", Parts.ago(one.created()), null));
        if (!one.cpu().isEmpty()) {
            detail.getChildren().add(Parts.fact("uses", one.cpu() + " of cpu  ·  " + one.memory(), null));
        }
        detail.getChildren().add(Parts.rule());
        Button logsButton = action("its logs", () -> setBottom(Bottom.LOGS));
        Button delete = action("delete it", () -> confirmDelete(one));
        delete.getStyleClass().add(one.owner().isEmpty() ? "port-danger" : "apps-warn");
        HBox actions = new HBox(14, logsButton, delete);
        actions.setAlignment(Pos.CENTER_LEFT);
        actions.getChildren().forEach(node -> node.setDisable(acting));
        detail.getChildren().add(actions);
    }

    private Kube.Workload owner(Kube.Pod one) {
        if (cluster == null || one.owner().isEmpty()) {
            return null;
        }
        return cluster.workloads().stream().filter(candidate -> candidate.namespace().equals(one.namespace())
                && (candidate.kind() + "/" + candidate.name()).equals(one.owner())).findFirst().orElse(null);
    }

    private void confirmRestart(Kube.Workload one) {
        showOverlay(new ConfirmCard("restart " + one.name() + "?", "its pods are replaced one after the other, the "
                + "way a new rollout replaces them: it keeps answering while they change.", null, "restart", false,
                done -> {
                    hideOverlay();
                    act("restarting " + one.name(), () -> service.restart(one), one.name() + " is restarting");
                    done.accept(null);
                }, this::hideOverlay));
    }

    private void confirmDelete(Kube.Pod one) {
        boolean orphan = one.owner().isEmpty();
        showOverlay(new ConfirmCard("delete " + one.name() + "?", orphan ? "nothing manages this pod: once "
                + "deleted it is gone for good." : "its " + one.owner().split("/")[0] + " makes a new one in its "
                + "place. what it held only in memory is lost.", orphan ? one.name() : null, "delete it", orphan,
                done -> {
                    hideOverlay();
                    act("deleting " + one.name(), () -> service.deletePod(one), one.name() + " is deleted");
                    pod = null;
                    done.accept(null);
                }, this::hideOverlay));
    }

    // The tile at the bottom right

    private void setBottom(Bottom which) {
        bottom = which;
        if (which == Bottom.LOGS && pod != null) {
            loadLogs();
        }
        drawBottom();
    }

    private void drawBottom() {
        light(bottom == Bottom.NODES ? nodesTab : bottom == Bottom.LOGS ? logsTab : servicesTab, nodesTab, logsTab,
                servicesTab);
        bottomBox.getChildren().clear();
        if (cluster == null) {
            bottomTile.setTag("");
            return;
        }
        switch (bottom) {
            case NODES -> drawNodes();
            case LOGS -> drawLogs();
            case SERVICES -> drawServices();
        }
    }

    private void drawNodes() {
        bottomTile.setTitle("nodes");
        bottomTile.setTag(String.valueOf(cluster.nodes().size()));
        for (Kube.Node node : cluster.nodes()) {
            Color colour = node.ready() ? KuboCard.GREEN : KuboCard.RED;
            VBox words = Parts.words(node.name(), node.roles() + "  ·  " + node.version() + "  ·  "
                    + (node.ready() ? "ready" : "not ready"), "kaddress");
            VBox meters = new VBox(4, meter("cpu", node.cpuPercent(), node.cpu()),
                    meter("ram", node.memoryPercent(), node.memory()));
            meters.setMinWidth(Region.USE_PREF_SIZE);
            bottomBox.getChildren().add(Parts.row(Glyph.of(Glyph.Kind.SERVER, 15, KuboCard.terminal(colour)), words, meters));
        }
        if (!cluster.metrics()) {
            bottomBox.getChildren().add(Parts.muted("what each node uses shows once metrics-server runs in the "
                    + "cluster"));
        }
    }

    private static Node meter(String name, int percent, String words) {
        Label key = Parts.quiet(name);
        key.setMinWidth(24);
        Color colour = percent >= 90 ? KuboCard.RED : percent >= 70 ? KuboCard.AMBER : KuboCard.CYAN;
        Label value = Parts.quiet(percent < 0 ? words : percent + "%  ·  " + words);
        HBox row = new HBox(8, key, Parts.bar(percent < 0 ? 0 : percent / 100.0, colour, 90), value);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    private void drawLogs() {
        bottomTile.setTitle(pod == null ? "logs" : "logs  ·  " + pod.name());
        bottomTile.setTag("");
        if (pod == null) {
            bottomBox.getChildren().add(Parts.muted("pick a pod to read its last lines"));
            return;
        }
        if (logsLoading || logs == null) {
            bottomBox.getChildren().add(com.kubo.ui.Pulse.waiting("reading its last lines"));
            return;
        }
        String[] lines = logs.split("\\R");
        bottomTile.setTag(lines.length + " lines");
        int start = Math.max(0, lines.length - 200);
        for (int i = start; i < lines.length; i++) {
            Label line = new Label(lines[i].isEmpty() ? " " : lines[i]);
            line.getStyleClass().add("mono");
            line.setMinWidth(0);
            String lower = lines[i].toLowerCase(Locale.ROOT);
            if (lower.contains("error") || lower.contains("fatal") || lower.contains("panic")) {
                line.setStyle("-fx-text-fill: #ff5a6e;");
            } else if (lower.contains("warn")) {
                line.setStyle("-fx-text-fill: #ffb347;");
            }
            bottomBox.getChildren().add(line);
        }
        if (logs.isBlank()) {
            bottomBox.getChildren().add(Parts.muted("it has written nothing"));
        }
    }

    private void drawServices() {
        bottomTile.setTitle("services");
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        List<Kube.Service> shown = cluster.services().stream()
                .filter(one -> system.isSelected() || !SYSTEM.contains(one.namespace()))
                .filter(one -> text.isEmpty() || (one.namespace() + "/" + one.name()).contains(text)).toList();
        bottomTile.setTag(String.valueOf(shown.size()));
        for (Kube.Service one : shown) {
            boolean open = !one.type().equals("ClusterIP");
            VBox words = Parts.words(one.name(), one.namespace() + "  ·  " + one.type().toLowerCase(Locale.ROOT)
                    + "  ·  " + one.clusterIp(), "fetch-value");
            HBox row = Parts.row(Glyph.of(Glyph.Kind.PORT, 14, open ? KuboCard.LIGHT : KuboCard.GREY), words,
                    Parts.quiet(one.ports()));
            if (!one.external().isEmpty()) {
                row.getChildren().add(KuboCard.pill(one.external(), KuboCard.CYAN));
            }
            bottomBox.getChildren().add(row);
        }
    }

    // Pieces

    private static Color colour(Kube.Workload one) {
        return one.desired() == 0 ? KuboCard.GREY : one.ready() == 0 ? KuboCard.RED : one.healthy() ? KuboCard.GREEN
                : KuboCard.AMBER;
    }

    private static Color colour(Kube.Health health) {
        return switch (health) {
            case RUNNING -> KuboCard.GREEN;
            case STARTING -> KuboCard.AMBER;
            case FAILING -> KuboCard.RED;
            case DONE -> KuboCard.GREY;
        };
    }

    private static String shortImage(String image) {
        int slash = image.lastIndexOf('/');
        return slash < 0 ? image : image.substring(slash + 1);
    }

    private KuboCard help() {
        KuboCard card = new KuboCard(Glyph.Kind.BOX, KuboCard.CYAN, "reading the cluster", "what kubo asks kubectl",
                this::hideOverlay);
        card.setPrefWidth(600);
        card.section("the dots", null, KuboCard.line("one dot per copy a workload should run: green when that copy "
                + "is ready, an amber ring when it is not yet. a workload with no ready copy is red."));
        card.section("the pods", null, KuboCard.line("green runs with every container ready, amber is on its way, "
                + "red crashes, cannot pull its image or ran out of memory. ↻ counts the restarts."));
        card.section("what the buttons send", "every kubectl command kubo sends is in the log.", KuboCard.line(
                "restart is kubectl rollout restart, copies is kubectl scale, delete is kubectl delete pod. kubo "
                        + "never deletes a workload."));
        card.primary("close", this::hideOverlay);
        return card;
    }

    // Previews

    public void showForPreview(Kube.Cluster read, String workloadName, String podName, String logLines) {
        searched = true;
        cluster = read;
        workload = read.workloads().stream().filter(one -> one.name().equals(workloadName)).findFirst()
                .orElse(null);
        pod = read.pods().stream().filter(one -> one.name().equals(podName)).findFirst().orElse(null);
        if (logLines != null) {
            bottom = Bottom.LOGS;
            logs = logLines;
        }
        draw();
    }

    public void showMissingForPreview() {
        searched = true;
        present = false;
        draw();
    }
}
