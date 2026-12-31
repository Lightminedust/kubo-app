package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.conf.ConfApply;
import com.kubo.conf.ConfCheck;
import com.kubo.conf.ConfKind;
import com.kubo.conf.ConfReading;
import com.kubo.conf.ConfReading.Finding;
import com.kubo.conf.ConfReading.Link;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfRecipes;
import com.kubo.conf.LineDiff;
import com.kubo.files.FileBrowser;
import com.kubo.shell.ShellSecrets;
import com.kubo.ui.ActionPreview;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Tips;
import com.kubo.ui.look.Worn;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;

/**
 * Beside a configuration file being edited: what it means, read as it is typed (its ways in, what it leads to,
 * what one line does to another); what is really there on the server, checked on request; blocks written right;
 * and the versions of this session, any one a click away. A change is applied the safe way: saved, tested by its
 * program, read again only if the test passes, the previous version put back otherwise.
 */
final class ConfPanel extends VBox {

    static final double WIDTH = ScriptPanel.WIDTH;
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss")
            .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter MINUTE = DateTimeFormatter.ofPattern("HH:mm")
            .withZone(ZoneId.systemDefault());

    /** What the panel asks of the editor. */
    interface Host {
        String text();

        int caret();

        void goToLine(int line);

        /** Puts a text in place of a range, as typing would: it can be undone. */
        void replace(int from, int to, String text);

        boolean dirty();

        /** Saves, then runs this once saved; given false when the save failed. */
        void save(java.util.function.Consumer<Boolean> then);

        /** The text as it is on the server: the last one opened or saved. */
        String savedText();

        /** Writes a text back over the file, the editor's own text left as it is, then unsaved. */
        void writeBack(String text, java.util.function.Consumer<Boolean> done);

        void checked();

        boolean editable();

        void revealSecrets(boolean shown);
    }

    /** A version of the text in this session. */
    record Version(String word, Instant at, String text) {
    }

    private final Host host;
    private final FileBrowser browser;
    private final ExecutorService worker;
    private final String path;
    private final String name;
    private final ConfKind kind;

    private final ToggleGroup tabs = new ToggleGroup();
    private final StackPane body = new StackPane();
    private final VBox reading = new VBox(16);
    private final VBox live = new VBox(16);
    private final VBox blocks = new VBox(4);
    private final VBox versionsBox = new VBox(8);
    private final ConfMap map;
    private final HBox context = new HBox(8);
    private final HBox state = new HBox(6);

    private ConfReading last;
    private ConfCheck.Result check;
    private String checkedText;
    private Instant checkedAt;
    private boolean checking;
    private boolean revealed;
    private boolean editable;
    private boolean applying;
    private ConfApply.Outcome outcome;
    private boolean restored;
    private Instant appliedAt;
    private String openRecipe = "";
    private int openVersion = -1;
    private final List<Version> versions = new ArrayList<>();
    private final Map<String, String> busy = new LinkedHashMap<>();

    ConfPanel(Host host, FileBrowser browser, ExecutorService worker, String path, ConfKind kind) {
        this.host = host;
        this.browser = browser;
        this.worker = worker;
        this.path = path;
        this.name = path.substring(path.lastIndexOf('/') + 1);
        this.kind = kind;
        getStyleClass().add("script-panel");
        setPrefWidth(WIDTH);
        setMinWidth(WIDTH);
        setMaxWidth(WIDTH);
        map = new ConfMap(host::goToLine);

        HBox bar = new HBox(4);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(12, 14, 10, 16));
        String[] names = {t("reading"), com.kubo.i18n.Words.context("conf", "live"), t("blocks"), t("versions")};
        Node[] pages = {scroll(reading), scroll(live), scroll(blocks), scroll(versionsBox)};
        for (int k = 0; k < names.length; k++) {
            ToggleButton tab = new ToggleButton(names[k]);
            tab.getStyleClass().add("kfilter");
            tab.setFocusTraversable(false);
            tab.setToggleGroup(tabs);
            Node page = pages[k];
            int index = k;
            tab.setOnAction(event -> {
                tab.setSelected(true);
                body.getChildren().setAll(page);
                if (index == 3) {
                    rebuildVersions();
                }
            });
            bar.getChildren().add(tab);
            if (k == 0) {
                tab.setSelected(true);
                body.getChildren().setAll(page);
            }
        }
        VBox.setVgrow(body, Priority.ALWAYS);
        for (VBox page : new VBox[]{reading, live, versionsBox}) {
            page.setPadding(new Insets(4, 16, 18, 16));
        }
        blocks.setPadding(new Insets(4, 16, 18, 16));
        getChildren().addAll(bar, context(), body);
        editable = host.editable();
        rebuildBlocks();
    }

    private HBox context() {
        Label file = ScriptPanel.lineLabel(name);
        file.getStyleClass().add("script-strong");
        file.setMinWidth(30);
        file.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
        Tips.later(file, path);
        Label badge = KuboCard.pill(kind.word().toUpperCase(Locale.ROOT), KuboCard.VIOLET);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        state.setAlignment(Pos.CENTER_RIGHT);
        state.getStyleClass().add("script-link");
        state.setMinWidth(Region.USE_PREF_SIZE);
        state.setOnMouseClicked(event -> showTab(1));
        context.getChildren().setAll(badge, file, gap, state);
        context.setAlignment(Pos.CENTER_LEFT);
        context.setPadding(new Insets(0, 16, 8, 16));
        return context;
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane pane = new ScrollPane(content);
        pane.setFitToWidth(true);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        pane.getStyleClass().add("script-scroll");
        return pane;
    }

    /** Shows the tab with this index: 0 reading, 1 live, 2 blocks, 3 versions. */
    void showTab(int index) {
        ((ToggleButton) tabs.getToggles().get(index)).fire();
    }

    ConfReading reading() {
        return last;
    }

    ConfCheck.Result lastCheck() {
        return check;
    }

    /** For previews: a check already made. */
    void showCheck(ConfCheck.Result result) {
        check = result;
        checkedText = host.text();
        checkedAt = Instant.now();
        rebuild();
        host.checked();
    }

    /** For previews: one block's fields open. */
    void openBlock(String id) {
        openRecipe = id;
        rebuildBlocks();
    }

    /** For previews: an apply that came back. */
    void showOutcome(ConfApply.Outcome result, boolean putBack) {
        outcome = result;
        restored = putBack;
        appliedAt = Instant.now();
        rebuild();
    }

    /** For previews: a version of the session, and the one opened. */
    void addVersion(String word, String text, int open) {
        versions.add(new Version(word, Instant.now(), text));
        openVersion = open;
        rebuildVersions();
    }

    // Reading

    void update(ConfReading now) {
        last = now;
        if (versions.isEmpty()) {
            versions.add(new Version("opened", Instant.now(), host.savedText()));
        }
        if (host.editable() != editable) {
            editable = host.editable();
            rebuildBlocks();
        }
        rebuild();
    }

    /** The file was saved: a version of the session. */
    void saved(String text) {
        if (versions.isEmpty() || !versions.get(versions.size() - 1).text().equals(text)) {
            versions.add(new Version("saved", Instant.now(), text));
        }
        rebuildVersions();
        if (!applying) {
            check();
        }
    }

    /** The lines the server check found wrong: a thing named that is missing, a line a test points at. */
    Map<Integer, Color> liveMarks() {
        Map<Integer, Color> marks = new java.util.HashMap<>();
        if (last == null || check == null || !check.read()) {
            return marks;
        }
        for (Link link : last.links()) {
            State s = state(link);
            if (s.bad()) {
                for (int line : link.lines()) {
                    marks.merge(line, s.colour(), (a, b) -> a.equals(KuboCard.RED) ? a : b);
                }
            }
        }
        if (check.engine().status() > 0) {
            for (String line : check.engine().test()) {
                int at = lineIn(line);
                if (at > 0) {
                    marks.put(at, KuboCard.RED);
                }
            }
        }
        return marks;
    }

    /** Asks the server about the file as it is in the editor. Once at a time. */
    void check() {
        if (browser == null || checking || last == null) {
            return;
        }
        checking = true;
        String text = host.text();
        ConfReading asked = last;
        rebuild();
        worker.execute(() -> {
            ConfCheck.Result result = browser.checkConf(asked, path, text);
            Platform.runLater(() -> {
                checking = false;
                check = result;
                checkedText = text;
                checkedAt = Instant.now();
                rebuild();
                host.checked();
            });
        });
    }

    private void rebuild() {
        rebuildReading();
        rebuildLive();
        rebuildState();
    }

    private void rebuildState() {
        state.getChildren().clear();
        if (checking) {
            state.getChildren().add(ScriptPanel.status("..", KuboCard.CYAN));
            return;
        }
        if (check == null || !check.read()) {
            return;
        }
        ConfCheck.Engine engine = check.engine();
        String program = program();
        if (program.isEmpty()) {
            boolean bad = problems() > 0;
            state.getChildren().add(ScriptPanel.status(bad ? "WARN" : "OK", bad ? KuboCard.AMBER : KuboCard.GREEN));
            return;
        }
        if (!engine.there()) {
            state.getChildren().addAll(ScriptPanel.status("--", KuboCard.GREY), ScriptPanel.quiet(program));
            return;
        }
        boolean on = engine.running();
        state.getChildren().add(ScriptPanel.status(on ? "ON" : "OFF", on ? KuboCard.GREEN : KuboCard.GREY));
        if (!program.equals(name)) {
            state.getChildren().add(ScriptPanel.quiet(program));
        }
    }

    /** The program the file belongs to, as named on the server. */
    private String program() {
        return switch (kind) {
            case NGINX -> "nginx";
            case SSHD -> "sshd";
            case SYSTEMD -> last == null ? name : unitName();
            case WIREGUARD -> name.replaceFirst("\\.conf$", "");
            default -> "";
        };
    }

    private String unitName() {
        return path.matches(".*\\.d/[^/]+\\.conf$")
                ? path.substring(0, path.lastIndexOf('/')).replaceFirst("^.*/", "").replaceFirst("\\.d$", "") : name;
    }

    private void rebuildReading() {
        reading.getChildren().clear();
        if (last == null) {
            return;
        }
        ConfReading r = last;
        String text = host.text();
        int lineCount = (int) text.chars().filter(c -> c == '\n').count() + (text.endsWith("\n") ? 0 : 1);

        FlowPane verdict = new FlowPane(6, 6);
        for (String verb : r.verbs()) {
            verdict.getChildren().add(KuboCard.pill(com.kubo.i18n.Words.context("conf", verb)
                    .toUpperCase(Locale.ROOT), ConfLook.verb(verb)));
        }
        Label shape = ScriptPanel.quiet(t("{0} lines", lineCount) + "  ·  " + kind.word());
        VBox head = new VBox(8);
        if (!verdict.getChildren().isEmpty()) {
            head.getChildren().add(verdict);
        }
        head.getChildren().add(shape);
        if (!r.facts().isEmpty()) {
            VBox facts = new VBox(4);
            for (String[] fact : r.facts()) {
                Label key = ScriptPanel.quiet(com.kubo.i18n.Words.context("conf", fact[0]));
                key.setMinWidth(84);
                key.setPrefWidth(84);
                key.setWrapText(false);
                Label value = ScriptPanel.lineLabel(ShellSecrets.mask(fact[1]));
                value.setTextOverrun(OverrunStyle.ELLIPSIS);
                HBox row = new HBox(8, key, value);
                row.setAlignment(Pos.CENTER_LEFT);
                facts.getChildren().add(row);
            }
            head.getChildren().add(facts);
        }
        reading.getChildren().add(head);

        showMap(r, lineCount);
        if (!map.isEmpty()) {
            reading.getChildren().add(section(t("how it connects"), map));
        }
        reading.getChildren().add(section(t("findings"), findings(r, text)));
    }

    // The map

    private void showMap(ConfReading r, int lineCount) {
        List<ConfMap.Door> doors = new ArrayList<>();
        for (ConfReading.Door door : r.doors()) {
            doors.add(door(door));
        }
        List<ConfMap.Block> drawn = new ArrayList<>();
        for (ConfReading.Block block : r.blocks()) {
            Color colour = switch (block.kind()) {
                case "server" -> KuboCard.CYAN;
                case "location", "upstream" -> KuboCard.VIOLET;
                case "Match" -> KuboCard.AMBER;
                default -> KuboCard.GREY;
            };
            drawn.add(new ConfMap.Block(block.line(), block.end(), block.depth(), colour));
        }
        List<ConfMap.Target> targets = new ArrayList<>();
        List<Link> links = new ArrayList<>(r.links());
        links.sort(java.util.Comparator.comparingInt(link -> groupOrder(link.kind())));
        for (Link link : links) {
            State s = state(link);
            String shown = ShellSecrets.mask(link.kind() == LinkKind.PEER
                    ? (link.note().isEmpty() ? shortKey(link.value()) : link.note()) : link.value());
            if (!link.via().isEmpty() && link.kind() != LinkKind.NETWORK) {
                shown = shown + "  ← " + link.via();
            } else if (!link.via().isEmpty()) {
                shown = link.via() + "  " + shown;
            }
            targets.add(new ConfMap.Target(ConfLook.group(link.kind()), shown, s.note(), ConfLook.colour(link.kind()),
                    s.colour(), ConfLook.glyph(link.kind()), link.lines(), s.quiet()));
        }
        map.show(doors, drawn, targets, r.signs(), lineCount);
    }

    private static int groupOrder(LinkKind kind) {
        return switch (kind) {
            case ADDRESS, SOCKET, UPSTREAM -> 0;
            case REDIRECT -> 1;
            case PEER -> 2;
            case NETWORK -> 3;
            case FOLDER -> 4;
            case PATH -> 5;
            case CERT, KEY -> 6;
            case PROGRAM -> 7;
            case ACCOUNT -> 8;
            case UNIT -> 9;
            case INCLUDE -> 10;
            case LOG -> 11;
        };
    }

    private ConfMap.Door door(ConfReading.Door door) {
        return switch (door.kind()) {
            case PORT, SOCKET -> {
                Color colour = KuboCard.CYAN;
                String detail = door.detail();
                boolean quiet = false;
                if (check != null && check.read() && !door.ports().isEmpty() && !check.listeners().isEmpty()) {
                    int open = 0;
                    String by = "";
                    for (String port : door.ports()) {
                        String[] p = port.split(":");
                        String proto = p[0];
                        int number = parseInt(p[p.length - 1]);
                        String address = port.substring(proto.length() + 1, port.lastIndexOf(':'));
                        List<ConfCheck.Listener> who = check.listening(proto, address, number);
                        if (!who.isEmpty()) {
                            open++;
                            by = who.get(0).process();
                        }
                    }
                    colour = open == door.ports().size() ? KuboCard.GREEN : open == 0 ? KuboCard.RED : KuboCard.AMBER;
                    detail = detail + (open == 0 ? "  · " + t("closed") : by.isEmpty() ? "" : "  · " + by);
                }
                if (check != null && kind == ConfKind.NGINX && check.engine().enabled().isEmpty() && loadedOnlyByLink()
                        && check.engine().there()) {
                    colour = KuboCard.GREY;
                    quiet = true;
                    detail = door.detail() + "  · " + t("not loaded");
                }
                yield new ConfMap.Door(door.label(), detail, door.line(), colour, Glyph.Kind.PORT, quiet);
            }
            case NAME -> new ConfMap.Door(door.label(), door.detail(), door.line(), KuboCard.CYAN, Glyph.Kind.GLOBE,
                    false);
            case BOOT -> new ConfMap.Door(door.label(), t("at boot"), door.line(), KuboCard.CYAN, Glyph.Kind.POWER,
                    false);
            case SCHEDULE -> new ConfMap.Door(door.label(), door.detail(), door.line(), KuboCard.VIOLET,
                    Glyph.Kind.CLOCK, false);
            case WATCH -> new ConfMap.Door(door.label(), door.detail(), door.line(), KuboCard.CYAN, Glyph.Kind.EYE,
                    false);
            case MANUAL -> new ConfMap.Door(t("by hand"), door.label(), door.line(), KuboCard.GREY,
                    Glyph.Kind.TERMINAL, true);
            case CHANGES -> new ConfMap.Door(door.label(), t("changes it"), door.line(), KuboCard.AMBER,
                    Glyph.Kind.WRENCH, false);
        };
    }

    /** True for an nginx file loaded only when linked in sites-enabled. */
    private boolean loadedOnlyByLink() {
        return path.startsWith("/etc/nginx/sites-available/");
    }

    /** What the server said of a thing the file names. */
    private record State(String note, Color colour, boolean quiet, boolean bad) {
    }

    private State state(Link link) {
        Color quiet = Flow.QUIET;
        if (check == null || !check.read()) {
            return new State(link.note(), quiet, false, false);
        }
        String value = link.value();
        if (value.contains("$") || value.contains("%")) {
            return new State(t("variable"), quiet, true, false);
        }
        return switch (link.kind()) {
            case ADDRESS -> address(link);
            case SOCKET, FOLDER, PATH, KEY, LOG -> path(link, value);
            case CERT -> {
                ConfCheck.Cert cert = check.certs().get(value);
                if (cert == null || cert.end() <= 0) {
                    yield path(link, value);
                }
                if ("no".equals(cert.match())) {
                    yield new State(t("key does not match"), KuboCard.RED, false, true);
                }
                long days = (cert.end() - check.now()) / 86400;
                if (cert.end() < check.now()) {
                    yield new State(t("expired"), KuboCard.RED, false, true);
                }
                yield days < 14 ? new State(t("{0} days left", days), KuboCard.AMBER, false, true)
                        : new State(t("{0} days", days), KuboCard.GREEN, false, false);
            }
            case INCLUDE -> {
                String seen = check.paths().getOrDefault(value, "");
                if (seen.startsWith("g")) {
                    int count = parseInt(seen.substring(1));
                    yield count == 0 ? new State(t("matches nothing"), KuboCard.AMBER, false, true)
                            : new State(count == 1 ? t("1 file") : t("{0} files", count), KuboCard.GREEN, false, false);
                }
                yield path(link, value);
            }
            case PROGRAM -> {
                if (value.startsWith("/")) {
                    yield path(link, value);
                }
                String where = check.programs().get(value);
                yield where != null ? new State(t("there"), KuboCard.GREEN, false, false)
                        : new State(t("absent"), KuboCard.RED, false, true);
            }
            case ACCOUNT -> {
                String seen = check.accounts().get(value);
                if (seen == null) {
                    yield new State(link.note(), quiet, false, false);
                }
                yield seen.equals("-") ? new State(t("no such account"), KuboCard.RED, false, true)
                        : new State(seen.equals("g") ? t("group") : t("there"), KuboCard.GREEN, false, false);
            }
            case UNIT -> {
                Map<String, String> props = check.units().get(value);
                if (props == null) {
                    yield new State(check.systemd() ? link.note() : t("no systemd"), quiet, true, false);
                }
                if ("not-found".equals(props.get("LoadState"))) {
                    yield new State(t("unknown to systemd"), KuboCard.RED, false, true);
                }
                String active = props.getOrDefault("ActiveState", "");
                yield switch (active) {
                    case "active" -> new State(t("active"), KuboCard.GREEN, false, false);
                    case "failed" -> new State(t("failed"), KuboCard.RED, false, true);
                    case "activating", "reloading" -> new State(t("starting"), KuboCard.AMBER, false, false);
                    default -> new State(t("inactive"), quiet, false, false);
                };
            }
            case PEER -> {
                if (!check.root()) {
                    yield new State(t("needs root"), quiet, true, false);
                }
                ConfCheck.Peer peer = check.engine().peers().stream().filter(p -> p.key().equals(value))
                        .findFirst().orElse(null);
                if (peer == null) {
                    yield new State(check.engine().running() ? t("not loaded") : t("down"), KuboCard.AMBER, false,
                            check.engine().running());
                }
                if (peer.handshake() <= 0) {
                    yield new State(t("no handshake"), quiet, false, false);
                }
                long age = Math.max(0, check.now() - peer.handshake());
                yield new State(ago(age), age < 180 ? KuboCard.GREEN : KuboCard.AMBER, false, false);
            }
            case UPSTREAM -> {
                String file = check.engine().upstreams().get(value);
                if (file != null) {
                    yield new State(file.substring(file.lastIndexOf('/') + 1), KuboCard.GREEN, false, false);
                }
                yield check.root() && check.engine().there() ? new State(t("defined nowhere"), KuboCard.RED, false, true)
                        : new State(t("needs root"), quiet, true, false);
            }
            case NETWORK, REDIRECT -> new State(link.note(), quiet, false, false);
        };
    }

    private State address(Link link) {
        String value = link.value();
        int colon = value.lastIndexOf(':');
        int port = colon < 0 ? -1 : parseInt(value.substring(colon + 1));
        String host = colon < 0 ? value : value.substring(0, colon);
        String bare = host.replace("[", "").replace("]", "");
        boolean local = bare.equals("127.0.0.1") || bare.equals("localhost") || bare.equals("::1")
                || bare.equals("0.0.0.0") || bare.startsWith("127.");
        if (port <= 0 || !local) {
            return new State(link.note().isEmpty() ? t("elsewhere") : link.note(), Flow.QUIET, false, false);
        }
        if (check.listeners().isEmpty()) {
            return new State(t("not read"), Flow.QUIET, true, false);
        }
        List<ConfCheck.Listener> who = check.listening("tcp", bare, port);
        if (who.isEmpty() || !check.answers("tcp", bare, port)) {
            return new State(t("nothing listens"), KuboCard.RED, false, true);
        }
        String process = who.get(0).process();
        return new State(process.isEmpty() ? t("listening") : process, KuboCard.GREEN, false, false);
    }

    private State path(Link link, String value) {
        String seen = check.paths().getOrDefault(value.startsWith("unix:") ? value.substring(5) : value, "");
        String reach = check.reach().get(value);
        boolean optional = link.note().contains("optional");
        State found = switch (seen) {
            case "d", "f", "s" -> {
                if (link.kind() == LinkKind.SOCKET && !seen.equals("s")) {
                    yield new State(t("not a socket"), KuboCard.AMBER, false, true);
                }
                if (link.kind() == LinkKind.FOLDER && !seen.equals("d")) {
                    yield new State(t("not a folder"), KuboCard.AMBER, false, true);
                }
                yield new State(t("there"), KuboCard.GREEN, false, false);
            }
            case "-" -> link.kind() == LinkKind.LOG ? new State(t("made when written"), Flow.QUIET, true, false)
                    : optional ? new State(t("absent, optional"), Flow.QUIET, true, false)
                    : new State(t("absent"), KuboCard.RED, false, true);
            case "?" -> new State(t("needs root"), Flow.QUIET, true, false);
            default -> new State(link.note(), Flow.QUIET, false, false);
        };
        if ("no".equals(reach) && !found.bad()) {
            return new State(t("{0} cannot reach it", check.account()), KuboCard.AMBER, false, true);
        }
        return found;
    }

    private static String ago(long seconds) {
        if (seconds < 90) {
            return t("{0} s ago", seconds);
        }
        if (seconds < 5400) {
            return t("{0} min ago", seconds / 60);
        }
        if (seconds < 172800) {
            return t("{0} h ago", seconds / 3600);
        }
        return t("{0} d ago", seconds / 86400);
    }

    private static String shortKey(String key) {
        return key.length() > 8 ? key.substring(0, 8) + "…" : key;
    }

    private static int parseInt(String text) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    /** How many things the check found wrong. */
    private int problems() {
        if (last == null || check == null) {
            return 0;
        }
        int count = 0;
        for (Link link : last.links()) {
            if (state(link).bad()) {
                count++;
            }
        }
        return count;
    }

    // Findings

    private Node findings(ConfReading r, String text) {
        VBox box = new VBox(7);
        for (Finding finding : r.findings()) {
            box.getChildren().add(finding(finding));
        }
        if (r.findings().isEmpty()) {
            box.getChildren().add(statusLine("OK", KuboCard.GREEN, t("nothing risky read"), 0));
        }
        return box;
    }

    private Node finding(Finding f) {
        String words = words(f);
        Color colour = switch (f.level()) {
            case RISK -> KuboCard.RED;
            case WARN -> KuboCard.AMBER;
            case NOTE -> KuboCard.GREY;
        };
        String word = switch (f.level()) {
            case RISK -> "RISK";
            case WARN -> "WARN";
            case NOTE -> "NOTE";
        };
        HBox row = statusLine(word, colour, (f.line() > 0 && f.kind() != ConfReading.Kind.CRLF
                ? t("line {0}", f.line()) + "  " : "") + words, f.line());
        if (f.kind() == ConfReading.Kind.SECRET || f.kind() == ConfReading.Kind.SECRET_IN_UNIT) {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            row.getChildren().addAll(gap, KuboCard.smallQuiet(revealed ? t("hide") : t("show"), () -> {
                revealed = !revealed;
                host.revealSecrets(revealed);
                rebuildReading();
            }));
            return row;
        }
        if (f.fix() != null && host.editable() && fixAllowed(f)) {
            Region gap = new Region();
            HBox.setHgrow(gap, Priority.ALWAYS);
            ConfReading.Fix fix = f.fix();
            row.getChildren().addAll(gap, KuboCard.small(fixWord(fix.word()), () -> {
                String before = host.text();
                String after = fix.change().apply(before);
                replaceChanged(before, after);
            }));
        }
        return row;
    }

    /** A fix that would lock Kubo out of this server is not offered: passwords off while Kubo signs in with one. */
    private boolean fixAllowed(Finding f) {
        if (f.kind() == ConfReading.Kind.PASSWORDS_ON && browser != null) {
            return browser.signedIn().byKey();
        }
        return true;
    }

    private static String fixWord(String word) {
        return switch (word) {
            case "add ;" -> t("add ;");
            case "to LF" -> t("to LF");
            case "comment out" -> t("comment out");
            case "move up" -> t("move up");
            case "quote" -> t("quote");
            default -> word;
        };
    }

    /** Only the lines that changed are replaced: the caret and the undo stay meaningful. */
    private void replaceChanged(String before, String after) {
        int start = 0;
        while (start < before.length() && start < after.length() && before.charAt(start) == after.charAt(start)) {
            start++;
        }
        int endBefore = before.length();
        int endAfter = after.length();
        while (endBefore > start && endAfter > start && before.charAt(endBefore - 1) == after.charAt(endAfter - 1)) {
            endBefore--;
            endAfter--;
        }
        host.replace(start, endBefore, after.substring(start, endAfter));
    }

    private String words(Finding f) {
        String s = ShellSecrets.mask(f.subject());
        String o = ShellSecrets.mask(f.other());
        return switch (f.kind()) {
            case SECRET -> t("{0} in plain text", t(f.subject()));
            case CRLF -> t("Windows line endings");
            case UNCLOSED -> t("{0} opened here, never closed", s);
            case STRAY_CLOSE -> t("a } that closes nothing");
            case NO_SEMICOLON -> t("{0} without its ;", s);
            case SSL_NO_CERT -> t("port {0} in tls, no certificate", s);
            case NAME_TWICE -> t("{0} already answered line {1}, ignored here", s, f.otherLine());
            case DEFAULT_TWICE -> t("default_server again on port {0}, line {1} first", s, f.otherLine());
            case LOCATION_TWICE -> t("location {0} again, line {1}: nginx refuses", s, f.otherLine());
            case HEADERS_DROPPED -> t("{0} here drops {1} of line {2}", s, o, f.otherLine());
            case HTTP_OPEN -> t("{0} also in plain http, no redirect", s);
            case AUTOINDEX -> t("folders listed to visitors");
            case OLD_TLS -> t("old TLS: {0}", s);
            case UPSTREAM_ELSEWHERE -> {
                String file = check == null ? null : check.engine().upstreams().get(f.subject());
                yield file == null ? t("{0} defined in another file", s)
                        : t("{0} defined in {1}", s, file.substring(file.lastIndexOf('/') + 1));
            }
            case NO_EXECSTART -> t("no ExecStart");
            case MANY_EXECSTART -> t("ExecStart again, line {0} first", f.otherLine());
            case AS_ROOT -> t("runs as root");
            case NO_RESTART -> t("not restarted after a crash");
            case NO_INSTALL -> t("no [Install], never starts at boot");
            case SECRET_IN_UNIT -> t("{0} readable with systemctl show", s);
            case RELATIVE_PATH -> t("{0}: not an absolute path", s);
            case KEY_CASE -> t("{0} unknown, {1} meant", s, o);
            case FIRST_WINS -> t("{0} ignored: line {1} sets {2} first", s, f.otherLine(), o);
            case ROOT_LOGIN -> t("root signs in with a password");
            case PASSWORDS_ON -> t("passwords accepted");
            case PASSWORDS_DEFAULT -> t("passwords accepted by default");
            case EMPTY_PASSWORDS -> t("empty passwords accepted");
            case NOT_IN_MATCH -> t("{0} refused inside Match", s);
            case OVERLAP -> t("{0} also with {1}, this peer takes it", s, o);
            case ALL_TRAFFIC -> t("{0} takes all traffic", s);
            case SAME_PEER -> t("{0} twice, line {1} first", s, f.otherLine());
            case NO_PRIVATE_KEY -> t("no PrivateKey");
            case SAVE_CONFIG -> t("SaveConfig rewrites this file at each stop");
            case TWICE -> t("{0} set again line {1}", s, f.otherLine());
            case SPACES -> t("{0} has spaces, no quotes", s);
            case BAD_NAME -> t("{0} is not a valid name", s);
        };
    }

    // Live

    private void rebuildLive() {
        live.getChildren().clear();
        if (last == null) {
            return;
        }
        String text = host.text();
        HBox head = new HBox(8);
        head.setAlignment(Pos.CENTER_LEFT);
        Label said = ScriptPanel.quiet("");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Button checkButton = KuboCard.smallQuiet(t("check"), this::check);
        if (checking) {
            said.setText(t("checking on the server…"));
            checkButton.setDisable(true);
        } else if (check == null) {
            said.setText(t("not checked on the server"));
            checkButton.setDisable(browser == null);
        } else if (!check.read()) {
            said.setText(t("no answer from the server"));
        } else {
            said.setText(!text.equals(checkedText) ? t("changed since the check")
                    : t("checked {0}", CLOCK.format(checkedAt)));
            checkButton.setDisable(browser == null);
        }
        head.getChildren().addAll(said, gap, checkButton);
        live.getChildren().add(head);
        if (check == null || !check.read()) {
            live.getChildren().add(section(t("applying"), applyBox()));
            return;
        }
        VBox engine = engine();
        if (!engine.getChildren().isEmpty()) {
            live.getChildren().add(section(program().isEmpty() ? t("who reads it") : program(), engine));
        }
        Node problems = problemsBox();
        if (problems != null) {
            live.getChildren().add(section(t("what is missing"), problems));
        }
        live.getChildren().add(section(t("the file"), fileBox()));
        live.getChildren().add(section(t("applying"), applyBox()));
    }

    private VBox engine() {
        VBox box = new VBox(7);
        ConfCheck.Engine e = check.engine();
        switch (kind) {
            case NGINX -> nginx(box, e);
            case SYSTEMD -> systemd(box, e);
            case SSHD -> sshd(box, e);
            case WIREGUARD -> wireguard(box, e);
            default -> {
            }
        }
        readers(box);
        return box;
    }

    private void nginx(VBox box, ConfCheck.Engine e) {
        if (!e.there()) {
            box.getChildren().add(statusLine("--", KuboCard.GREY, t("nginx is not installed"), 0));
            return;
        }
        box.getChildren().add(statusLine(e.running() ? "ON" : "OFF", e.running() ? KuboCard.GREEN : KuboCard.GREY,
                e.running() ? t("nginx runs") : t("nginx is stopped"), 0));
        if (!e.enabled().isEmpty()) {
            box.getChildren().add(statusLine("ON", KuboCard.GREEN, t("loaded through {0}", String.join(", ",
                    e.enabled())), 0));
        } else if (ConfApply.enableable(path)) {
            HBox row = statusLine("OFF", KuboCard.AMBER, t("not in sites-enabled: nginx ignores it"), 0);
            if (canRoot()) {
                Button enable = action("enable", t("enable"), ConfApply.enable(path));
                ActionPreview.on(enable, () -> ActionPreview.Scene.of(ActionPreview.Verb.LINK, name, Glyph.Kind.SERVER));
                push(row, enable);
            } else {
                push(row, ScriptPanel.quiet(t("needs root")));
            }
            box.getChildren().add(row);
        } else if (!e.includedBy().isEmpty()) {
            box.getChildren().add(statusLine("LINK", KuboCard.CYAN, t("included by {0}", String.join(", ",
                    e.includedBy().stream().map(f -> f.substring(f.lastIndexOf('/') + 1)).toList())), 0));
        }
        if (check.changedSinceLoaded()) {
            box.getChildren().add(statusLine("WARN", KuboCard.AMBER, t("changed {0}, nginx read it {1}",
                    MINUTE.format(Instant.ofEpochSecond(check.mtime())),
                    MINUTE.format(Instant.ofEpochSecond(e.loaded()))), 0));
        } else if (e.loaded() > 0) {
            box.getChildren().add(statusLine("OK", KuboCard.GREEN, t("nginx read it at {0}",
                    MINUTE.format(Instant.ofEpochSecond(e.loaded()))), 0));
        }
        test(box, e, "nginx -t");
        for (ConfCheck.Elsewhere other : e.sameNames()) {
            box.getChildren().add(statusLine("WARN", KuboCard.AMBER, t("{0}:{1} also in {2}", other.name(),
                    other.port(), other.file()), 0));
        }
    }

    private void test(VBox box, ConfCheck.Engine e, String command) {
        if (e.status() < 0 && !e.note().isEmpty()) {
            box.getChildren().add(statusLine("--", KuboCard.GREY, command + "  ·  " + t(e.note()), 0));
            return;
        }
        if (e.status() < 0) {
            return;
        }
        if (e.status() == 0) {
            box.getChildren().add(statusLine("OK", KuboCard.GREEN, t("{0} passes", command), 0));
        }
        for (String line : e.test()) {
            String clean = line.replaceFirst("^nginx: ", "").strip();
            if (clean.isEmpty() || clean.contains("syntax is ok") || clean.contains("test is successful")) {
                continue;
            }
            boolean warn = clean.contains("[warn]");
            int at = lineIn(clean);
            box.getChildren().add(statusLine(warn ? "WARN" : e.status() == 0 ? "NOTE" : "FAIL",
                    warn ? KuboCard.AMBER : e.status() == 0 ? KuboCard.GREY : KuboCard.RED, clean, at));
        }
    }

    /** The line of this file a program's message points at, 0 when it points elsewhere. */
    private int lineIn(String message) {
        java.util.regex.Matcher colon = java.util.regex.Pattern.compile("(\\S+):(\\d+)\\b").matcher(message);
        while (colon.find()) {
            String file = colon.group(1);
            if (file.endsWith(name) || check != null && file.equals(check.real())
                    || check != null && check.engine().enabled().contains(file)) {
                return parseInt(colon.group(2));
            }
        }
        java.util.regex.Matcher line = java.util.regex.Pattern.compile("line (\\d+)").matcher(message);
        return line.find() && (message.contains(name) || kind != ConfKind.NGINX) ? parseInt(line.group(1)) : 0;
    }

    private void systemd(VBox box, ConfCheck.Engine e) {
        if (!check.systemd()) {
            box.getChildren().add(statusLine("--", KuboCard.GREY, t("systemd does not run here"), 0));
            return;
        }
        Map<String, String> p = e.effective();
        String unit = unitName();
        String active = p.getOrDefault("ActiveState", "");
        if ("not-found".equals(p.get("LoadState"))) {
            box.getChildren().add(statusLine("NEW", KuboCard.AMBER, t("systemd does not know it yet"), 0));
        } else {
            Color colour = switch (active) {
                case "active" -> KuboCard.GREEN;
                case "failed" -> KuboCard.RED;
                case "activating", "reloading" -> KuboCard.AMBER;
                default -> KuboCard.GREY;
            };
            String since = e.loaded() > 0 ? "  ·  " + t("since {0}", MINUTE.format(Instant.ofEpochSecond(e.loaded())))
                    : "";
            HBox row = statusLine(active.equals("active") ? "ON" : active.equals("failed") ? "FAIL" : "OFF", colour,
                    unit + "  " + p.getOrDefault("SubState", active) + since, 0);
            if (canRoot() && !unit.endsWith(".target")) {
                boolean running = active.equals("active");
                Button go = action("restart:" + unit, running ? t("restart") : t("start"),
                        (running ? "systemctl restart -- " : "systemctl start -- ")
                                + com.kubo.files.ShellQuote.quote(unit));
                String boot = p.getOrDefault("UnitFileState", "");
                ActionPreview.on(go, () -> ActionPreview.Scene.of(running ? ActionPreview.Verb.RESTART
                        : ActionPreview.Verb.START, unit, Glyph.Kind.BOX).running(running)
                        .back(boot.startsWith("enabled") ? Boolean.TRUE : boot.equals("disabled") ? Boolean.FALSE : null));
                push(row, go);
            }
            box.getChildren().add(row);
        }
        String file = p.getOrDefault("UnitFileState", "");
        if (!file.isEmpty()) {
            boolean on = file.startsWith("enabled") || file.equals("static") || file.equals("alias");
            HBox row = statusLine(on ? "BOOT" : "OFF", on ? KuboCard.CYAN : KuboCard.GREY,
                    t("at boot: {0}", file), 0);
            if (!on && file.equals("disabled") && canRoot()) {
                Button enable = action("enable:" + unit, t("at boot"), "systemctl enable -- "
                        + com.kubo.files.ShellQuote.quote(unit));
                ActionPreview.on(enable, () -> ActionPreview.Scene.of(ActionPreview.Verb.BOOT_ON, unit,
                        Glyph.Kind.BOX).running(active.equals("active")));
                push(row, enable);
            }
            box.getChildren().add(row);
        }
        if ("yes".equals(p.get("NeedDaemonReload"))) {
            box.getChildren().add(statusLine("WARN", KuboCard.AMBER, t("systemd still has the previous version"), 0));
        }
        if (e.loaded() > 0 && check.mtime() > e.loaded() + 1 && "active".equals(active)) {
            box.getChildren().add(statusLine("WARN", KuboCard.AMBER, t("changed after it started"), 0));
        }
        String next = p.getOrDefault("NextElapseUSecRealtime", "");
        if (!next.isBlank() && !next.equals("0") && !next.startsWith("n/a")) {
            box.getChildren().add(statusLine("NEXT", KuboCard.VIOLET, next, 0));
        }
        test(box, e, "systemd-analyze verify");
        if (!e.journal().isEmpty()) {
            VBox journal = new VBox(1);
            journal.getStyleClass().add("conf-diff");
            for (String line : e.journal()) {
                Label one = new Label(ShellSecrets.mask(line.replaceFirst("^\\S+\\s+\\S+\\s+", "")));
                one.getStyleClass().addAll("conf-diff-line", "script-quiet");
                one.setWrapText(true);
                journal.getChildren().add(one);
            }
            box.getChildren().add(journal);
        }
    }

    private void sshd(VBox box, ConfCheck.Engine e) {
        if (!e.there()) {
            box.getChildren().add(statusLine("--", KuboCard.GREY, t("sshd is not installed"), 0));
            return;
        }
        box.getChildren().add(statusLine(e.running() ? "ON" : "OFF", e.running() ? KuboCard.GREEN : KuboCard.GREY,
                e.running() ? t("sshd runs") : t("sshd is stopped"), 0));
        guard(box);
        // A value written here that sshd does not use: set first elsewhere, or by a file read before.
        if (!e.effective().isEmpty() && last != null) {
            java.util.Set<String> told = new java.util.HashSet<>();
            for (ConfReading.Setting s : last.settings()) {
                String key = s.key().toLowerCase(Locale.ROOT);
                if (!s.block().isEmpty() || key.equals("match") || key.equals("include") || !told.add(key)) {
                    continue;
                }
                String real = e.effective().get(key);
                if (real == null) {
                    continue;
                }
                String mine = s.value().strip();
                if (!first(real).equalsIgnoreCase(first(mine)) && !ConfApplyHelp.many(key)) {
                    String by = setBy(e.dropIns(), s.key());
                    box.getChildren().add(statusLine("SHDW", KuboCard.AMBER, by.isEmpty()
                            ? t("{0} {1} here, {2} in use", s.key(), mine, first(real))
                            : t("{0} {1} here, {2} in use, set by {3}", s.key(), mine, first(real), by), s.line()));
                }
            }
        }
        if (!e.dropIns().isEmpty()) {
            java.util.Set<String> files = new java.util.LinkedHashSet<>();
            e.dropIns().forEach(line -> files.add(line.substring(0, Math.max(0, line.indexOf(':')))
                    .replaceFirst("^.*/", "")));
            box.getChildren().add(statusLine("READ", KuboCard.GREY, t("also read: {0}", String.join(", ", files)), 0));
        }
        test(box, e, "sshd -t");
    }

    private static String first(String value) {
        String v = value.strip();
        int gap = v.indexOf('\n');
        v = gap < 0 ? v : v.substring(0, gap);
        return v.split("\\s+")[0];
    }

    private static String setBy(List<String> dropIns, String key) {
        for (String line : dropIns) {
            int colon = line.indexOf(':');
            if (colon > 0 && line.substring(colon + 1).strip().toLowerCase(Locale.ROOT)
                    .startsWith(key.toLowerCase(Locale.ROOT))) {
                return line.substring(0, colon).replaceFirst("^.*/", "");
            }
        }
        return "";
    }

    /** Whether Kubo's own connection would still be let in by the text in the editor. */
    private void guard(VBox box) {
        if (browser == null && !check.engine().session().containsKey("port")) {
            return;
        }
        ConfCheck.Session me = me();
        String how = me.user() + "  ·  " + (me.byKey() ? t("key") : t("password")) + "  ·  " + t("port {0}",
                ConfApply.serverPort(check.engine().session(), me));
        if (!check.engine().session().containsKey("port")) {
            box.getChildren().add(statusLine("--", KuboCard.GREY, t("Kubo's connection: {0}", how) + "  ·  "
                    + t("needs root"), 0));
            return;
        }
        List<String[]> refused = ConfApply.lockout(check.engine().session(), me);
        if (refused.isEmpty()) {
            box.getChildren().add(statusLine("PASS", KuboCard.GREEN, t("Kubo still gets in: {0}", how), 0));
            return;
        }
        box.getChildren().add(statusLine("LOCK", KuboCard.RED, t("Kubo would be shut out: {0}", how), 0));
        for (String[] why : refused) {
            box.getChildren().add(statusLine("", KuboCard.RED, t(why[0], why[1]) + (why[0].contains("{0}") ? ""
                    : "  ·  " + why[1]), 0));
        }
    }

    private boolean lockedOut() {
        if (kind != ConfKind.SSHD || check == null) {
            return false;
        }
        return !ConfApply.lockout(check.engine().session(), me()).isEmpty();
    }

    /** How Kubo signs in to this server; in previews, a deploy account with a key. */
    private ConfCheck.Session me() {
        return browser == null ? new ConfCheck.Session("deploy", 22, true) : browser.signedIn();
    }

    /** True when Kubo works as root here, or in previews. */
    private boolean canRoot() {
        return browser == null || browser.elevated();
    }

    private void wireguard(VBox box, ConfCheck.Engine e) {
        String iface = name.replaceFirst("\\.conf$", "");
        if (!e.there()) {
            box.getChildren().add(statusLine("--", KuboCard.GREY, t("WireGuard is not installed"), 0));
            return;
        }
        box.getChildren().add(statusLine(e.running() ? "UP" : "DOWN", e.running() ? KuboCard.GREEN : KuboCard.GREY,
                e.running() ? t("{0} is up", iface) : t("{0} is down", iface), 0));
        if (!e.link().isEmpty()) {
            boolean on = e.link().startsWith("enabled");
            box.getChildren().add(statusLine(on ? "BOOT" : "OFF", on ? KuboCard.CYAN : KuboCard.GREY,
                    t("at boot: {0}", e.link()), 0));
        }
        if (last != null) {
            for (Link link : last.links()) {
                if (link.kind() != LinkKind.PEER) {
                    continue;
                }
                State s = state(link);
                String label = link.note().isEmpty() ? shortKey(link.value()) : link.note();
                ConfCheck.Peer peer = e.peers().stream().filter(p -> p.key().equals(link.value())).findFirst()
                        .orElse(null);
                String more = peer == null ? "" : (peer.endpoint().isEmpty() ? "" : "  ·  " + peer.endpoint())
                        + "  ·  ↓" + size(peer.received()) + " ↑" + size(peer.sent());
                box.getChildren().add(statusLine(s.colour() == KuboCard.GREEN ? "UP" : "--",
                        s.colour() == Flow.QUIET ? KuboCard.GREY : s.colour(), label + "  ·  " + s.note() + more,
                        link.lines().get(0)));
            }
        }
        test(box, e, "wg-quick strip");
    }

    private static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return (bytes / 1024) + " kB";
        }
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1048576.0);
    }

    /** Units and containers that read this file, and whether they started before its last change. */
    private void readers(VBox box) {
        for (ConfCheck.Reader reader : check.readers()) {
            boolean before = reader.since() > 0 && check.mtime() > reader.since() + 1;
            String word = switch (reader.kind()) {
                case "unit" -> "UNIT";
                case "container" -> "CTNR";
                default -> "FILE";
            };
            Color colour = before ? KuboCard.AMBER : reader.state().equals("active")
                    || reader.state().equals("running") ? KuboCard.GREEN : KuboCard.GREY;
            String said = reader.name().replaceFirst("^.*/", "") + (reader.state().isEmpty() ? "" : "  "
                    + reader.state()) + (before ? "  ·  " + t("started before the change") : "");
            HBox row = statusLine(word, colour, said, 0);
            if ((canRoot() || reader.kind().equals("container")) && !ConfApply.restartShown(reader).isEmpty()) {
                Button go = action("reader:" + reader.name(), t("restart"), ConfApply.restart(reader));
                Tips.later(go, ConfApply.restartShown(reader));
                // Compose makes a container again when what it reads has changed.
                boolean compose = reader.kind().equals("compose");
                ActionPreview.on(go, () -> ActionPreview.Scene.of(compose ? ActionPreview.Verb.RECREATE
                                : ActionPreview.Verb.RESTART, reader.name().replaceFirst("^.*/", ""),
                        reader.kind().equals("unit") ? Glyph.Kind.BOX : Glyph.Kind.PACKAGE)
                        .deleting(compose ? List.of(t("their logs"), t("what they wrote inside")) : List.of()));
                push(row, go);
            }
            box.getChildren().add(row);
        }
    }

    /** Each thing named that the server lacks, with what makes it, when Kubo can. */
    private Node problemsBox() {
        if (last == null) {
            return null;
        }
        VBox box = new VBox(7);
        for (Link link : last.links()) {
            State s = state(link);
            if (!s.bad()) {
                continue;
            }
            HBox row = statusLine(s.colour() == KuboCard.RED ? "MISS" : "WARN", s.colour(),
                    ShellSecrets.mask(link.value()) + "  ·  " + s.note(), link.lines().get(0));
            if (link.kind() == LinkKind.FOLDER && "-".equals(check.paths().get(link.value()))) {
                Button make = KuboCard.small(t("create"), () -> { });
                make.setOnAction(event -> {
                    if (browser == null) {
                        return;
                    }
                    make.setDisable(true);
                    make.setText(t("creating…"));
                    worker.execute(() -> {
                        var result = browser.createFolder(link.value());
                        Platform.runLater(() -> {
                            if (!result.success()) {
                                make.setText(t("refused"));
                            }
                            check();
                        });
                    });
                });
                push(row, make);
            }
            box.getChildren().add(row);
        }
        return box.getChildren().isEmpty() ? null : box;
    }

    private Node fileBox() {
        VBox box = new VBox(7);
        if (check.mode().isEmpty()) {
            box.getChildren().add(statusLine("NEW", KuboCard.AMBER, t("not on the server yet"), 0));
            return box;
        }
        String rights = com.kubo.model.files.PermissionMode.parseOctal(check.mode())
                .map(m -> ScriptPanel.symbolic(m.bits())).orElse(check.mode());
        boolean writable = check.writable() || browser != null && browser.elevated();
        HBox row = statusLine(writable ? "RW" : "RO", writable ? KuboCard.GREEN : KuboCard.AMBER,
                rights + "  " + check.owner() + " " + check.group() + "  ·  " + t("changed {0}",
                        MINUTE.format(Instant.ofEpochSecond(check.mtime()))), 0);
        if (!writable) {
            push(row, ScriptPanel.quiet(t("needs root")));
        }
        box.getChildren().add(row);
        if (!check.real().isEmpty() && !check.real().equals(path)) {
            box.getChildren().add(statusLine("LINK", KuboCard.CYAN, t("link to {0}", check.real()), 0));
        }
        return box;
    }

    /** The safe way to put the change live, as a plan shown before the click. */
    private Node applyBox() {
        VBox box = new VBox(6);
        List<ConfApply.Step> plan = ConfApply.plan(kind, path);
        boolean reloads = ConfApply.reloads(kind);
        if (outcome != null) {
            box.getChildren().addAll(outcomeLines());
        }
        for (ConfApply.Step step : reloads ? plan : List.<ConfApply.Step>of()) {
            Label line = new Label(t(step.word()) + (step.command().isEmpty() ? "" : "   " + step.command()));
            line.getStyleClass().add("conf-step");
            HBox row = new HBox(8, ScriptPanel.status("  ", KuboCard.GREY), line);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(row);
        }
        HBox actions = new HBox(8);
        actions.setAlignment(Pos.CENTER_LEFT);
        if (applying) {
            Button working = KuboCard.small(t("applying…"), () -> { });
            working.setDisable(true);
            actions.getChildren().add(working);
        } else if (kind == ConfKind.SSHD && browser != null && (check == null || !host.text().equals(checkedText))) {
            Button first = KuboCard.small(t("check first"), this::check);
            first.setDisable(checking);
            actions.getChildren().add(first);
        } else if (lockedOut()) {
            actions.getChildren().add(statusLine("LOCK", KuboCard.RED, t("refused: Kubo would be shut out"), 0));
        } else if (browser == null) {
            actions.getChildren().add(KuboCard.small(reloads ? t("apply") : t("save"), () -> { }));
        } else if (!host.editable()) {
            actions.getChildren().add(ScriptPanel.quiet(t("read only")));
        } else if (reloads && !browser.elevated()) {
            Button save = KuboCard.smallQuiet(t("save"), () -> host.save(saved -> check()));
            actions.getChildren().addAll(save, ScriptPanel.quiet(t("reload needs root")));
        } else {
            Button go = KuboCard.small(reloads ? t("apply") : t("save"), this::apply);
            if (reloads) {
                ActionPreview.on(go, () -> ActionPreview.Scene.of(ActionPreview.Verb.RELOAD, kind == ConfKind.SYSTEMD
                        ? "systemd" : program(), kind == ConfKind.WIREGUARD ? Glyph.Kind.LINK : Glyph.Kind.SERVER)
                        .says(kind == ConfKind.SYSTEMD ? "" : t("checked first, then read again, never cut")));
            }
            actions.getChildren().add(go);
        }
        box.getChildren().add(actions);
        return box;
    }

    private List<Node> outcomeLines() {
        List<Node> out = new ArrayList<>();
        ConfApply.Outcome o = outcome;
        String at = appliedAt == null ? "" : CLOCK.format(appliedAt);
        if (!o.read()) {
            out.add(statusLine("FAIL", KuboCard.RED, t("no answer from the server") + "  " + at, 0));
            return out;
        }
        if (o.test() >= 0) {
            out.add(statusLine(o.test() == 0 ? "OK" : "FAIL", o.test() == 0 ? KuboCard.GREEN : KuboCard.RED,
                    o.test() == 0 ? t("test passed") + "  " + at : t("test refused it") + "  " + at, 0));
            if (o.test() != 0) {
                for (String line : o.testLines()) {
                    String clean = line.replaceFirst("^nginx: ", "").strip();
                    if (!clean.contains("test failed")) {
                        out.add(statusLine("", KuboCard.RED, clean, lineIn(clean)));
                    }
                }
            }
        }
        if (restored) {
            out.add(statusLine("BACK", KuboCard.AMBER, t("previous version back on the server, yours kept here"), 0));
        }
        if (o.reload() >= 0) {
            out.add(statusLine(o.reload() == 0 ? "OK" : "FAIL", o.reload() == 0 ? KuboCard.GREEN : KuboCard.RED,
                    o.reload() == 0 ? t("read again by {0}", program()) : t("reload failed"), 0));
            if (o.reload() != 0) {
                o.reloadLines().forEach(line -> out.add(statusLine("", KuboCard.RED, line, 0)));
            }
        } else if (o.notRunning()) {
            out.add(statusLine("--", KuboCard.GREY, t("{0} is not running: saved only", program()), 0));
        }
        if (o.running().equals("no")) {
            out.add(statusLine("FAIL", KuboCard.RED, t("{0} stopped", program()), 0));
        } else if (o.running().equals("yes")) {
            out.add(statusLine("OK", KuboCard.GREEN, t("{0} still runs", program()), 0));
        }
        return out;
    }

    /** Save, test, reload, verify; the previous version put back when the test refuses the new one. */
    private void apply() {
        if (applying || browser == null) {
            return;
        }
        applying = true;
        outcome = null;
        restored = false;
        String previous = host.savedText();
        rebuildLive();
        host.save(saved -> {
            if (!saved) {
                applying = false;
                rebuildLive();
                return;
            }
            if (!ConfApply.reloads(kind)) {
                applying = false;
                outcome = new ConfApply.Outcome(true, -1, List.of(), -1, List.of(), "", 0, false);
                appliedAt = Instant.now();
                check();
                return;
            }
            String applied = host.text();
            worker.execute(() -> {
                ConfApply.Outcome result = browser.applyConf(kind, path);
                Platform.runLater(() -> {
                    outcome = result;
                    appliedAt = Instant.now();
                    if (result.refused()) {
                        versions.add(new Version("refused", Instant.now(), applied));
                        host.writeBack(previous, back -> {
                            applying = false;
                            restored = back;
                            check();
                        });
                    } else {
                        applying = false;
                        if (result.passed()) {
                            versions.add(new Version("applied", Instant.now(), applied));
                        }
                        check();
                    }
                });
            });
        });
    }

    /** A button that runs a command once, its word changing while it works, the check made again after. */
    private Button action(String key, String word, String command) {
        Button button = KuboCard.small(busy.containsKey(key) ? busy.get(key) : word, () -> { });
        button.setDisable(busy.containsKey(key));
        button.setOnAction(event -> {
            if (busy.containsKey(key)) {
                return;
            }
            busy.put(key, t("working…"));
            button.setDisable(true);
            button.setText(t("working…"));
            worker.execute(() -> {
                var result = browser.confAction(command);
                Platform.runLater(() -> {
                    busy.remove(key);
                    if (!result.success()) {
                        busy.put(key, t("refused"));
                        Tips.later(button, ShellSecrets.mask(result.error().strip()));
                    }
                    check();
                });
            });
        });
        return button;
    }

    private static void push(HBox row, Node node) {
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        row.getChildren().addAll(gap, node);
    }

    // Blocks

    private void rebuildBlocks() {
        blocks.getChildren().clear();
        List<ConfRecipes.Recipe> all = ConfRecipes.all(kind, name);
        if (all.isEmpty()) {
            blocks.getChildren().add(ScriptPanel.quiet(t("no block for this kind of file")));
            return;
        }
        blocks.getChildren().add(blockSection(t("blocks for {0}", kind.word())));
        for (ConfRecipes.Recipe recipe : all) {
            blocks.getChildren().add(recipe.id().equals(openRecipe) ? opened(recipe) : row(recipe));
        }
    }

    private Label blockSection(String title) {
        Label head = new Label(title.toUpperCase(Locale.ROOT));
        head.getStyleClass().add("script-section");
        VBox.setMargin(head, new Insets(10, 0, 4, 0));
        return head;
    }

    private Glyph.Kind sign(ConfRecipes.Recipe recipe) {
        return switch (recipe.place()) {
            case END -> Glyph.Kind.PLUS;
            case TOP -> Glyph.Kind.SHIELD;
            case SECTION -> Glyph.Kind.WRENCH;
            case CARET -> Glyph.Kind.ARROWS;
        };
    }

    private HBox row(ConfRecipes.Recipe recipe) {
        HBox row = new HBox(10, Glyph.of(sign(recipe), 12, recipe.risky() ? KuboCard.AMBER : KuboCard.VIOLET),
                ScriptPanel.lineLabel(t(recipe.title())));
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("script-recipe", "script-link");
        row.setOnMouseClicked(event -> {
            openRecipe = recipe.id();
            rebuildBlocks();
        });
        return row;
    }

    private VBox opened(ConfRecipes.Recipe recipe) {
        Label title = ScriptPanel.lineLabel(t(recipe.title()));
        title.getStyleClass().add("script-strong");
        HBox head = new HBox(10, Glyph.of(sign(recipe), 12, recipe.risky() ? KuboCard.AMBER : KuboCard.VIOLET), title);
        head.setAlignment(Pos.CENTER_LEFT);
        head.getStyleClass().add("script-link");
        head.setOnMouseClicked(event -> {
            openRecipe = "";
            rebuildBlocks();
        });
        VBox box = new VBox(8, head);
        Map<String, TextField> fields = new LinkedHashMap<>();
        Label preview = ScriptPanel.lineLabel(recipe.text());
        preview.getStyleClass().add("script-command");
        preview.setWrapText(true);
        preview.setMinHeight(Region.USE_PREF_SIZE);
        preview.setMaxWidth(Double.MAX_VALUE);
        for (ConfRecipes.Field field : recipe.fields()) {
            TextField input = new TextField(field.value());
            input.getStyleClass().add("script-field");
            HBox.setHgrow(input, Priority.ALWAYS);
            Label label = ScriptPanel.quiet(t(field.label()));
            label.setMinWidth(96);
            label.setPrefWidth(96);
            HBox line = new HBox(8, label, input);
            line.setAlignment(Pos.CENTER_LEFT);
            fields.put(field.key(), input);
            input.textProperty().addListener((observable, before, now) -> preview.setText(recipe.text(values(fields))));
            box.getChildren().add(line);
        }
        box.getChildren().add(preview);
        if (recipe.risky()) {
            box.getChildren().add(statusLine("WARN", KuboCard.AMBER, t("checked against Kubo's connection before apply"),
                    0));
        }
        String where = switch (recipe.place()) {
            case END -> t("put at the end");
            case TOP -> t("put at the top");
            case CARET -> t("put under the caret");
            case SECTION -> t("put in [{0}]", recipe.section());
        };
        Button put = KuboCard.small(where, () -> {
            String text = host.text();
            int at = ConfRecipes.placeOf(recipe, kind, text, host.caret());
            String changed = ConfRecipes.insert(recipe, kind, text, at, recipe.text(values(fields)));
            String added = changed.substring(at, at + changed.length() - text.length());
            host.replace(at, at, added);
            host.goToLine(lineOf(changed, at) + (added.startsWith("\n") || added.startsWith("\r\n") ? 1 : 0));
            openRecipe = "";
            rebuildBlocks();
        });
        put.setDisable(!editable && browser != null);
        box.getChildren().add(put);
        box.getStyleClass().add("script-block");
        return box;
    }

    private static Map<String, String> values(Map<String, TextField> fields) {
        Map<String, String> values = new LinkedHashMap<>();
        fields.forEach((key, input) -> values.put(key, input.getText()));
        return values;
    }

    private static int lineOf(String text, int at) {
        int line = 1;
        for (int k = 0; k < at && k < text.length(); k++) {
            if (text.charAt(k) == '\n') {
                line++;
            }
        }
        return line;
    }

    // Versions

    private void rebuildVersions() {
        versionsBox.getChildren().clear();
        String now = host.text();
        if (versions.isEmpty()) {
            versionsBox.getChildren().add(ScriptPanel.quiet(t("no version yet")));
            return;
        }
        Label head = new Label(t("this session").toUpperCase(Locale.ROOT));
        head.getStyleClass().add("script-section");
        versionsBox.getChildren().add(head);
        for (int k = versions.size() - 1; k >= 0; k--) {
            Version version = versions.get(k);
            List<LineDiff.Line> diff = LineDiff.of(version.text(), now);
            int[] count = LineDiff.count(diff);
            boolean same = count[0] == 0 && count[1] == 0;
            Color colour = switch (version.word()) {
                case "applied" -> KuboCard.GREEN;
                case "refused" -> KuboCard.RED;
                case "saved" -> KuboCard.CYAN;
                default -> KuboCard.GREY;
            };
            String word = switch (version.word()) {
                case "applied" -> "LIVE";
                case "refused" -> "FAIL";
                case "saved" -> "SAVE";
                default -> "OPEN";
            };
            Label changes = ScriptPanel.quiet(same ? t("same as now") : "+" + count[0] + "  −" + count[1]);
            HBox row = new HBox(8, ScriptPanel.status(word, colour),
                    ScriptPanel.lineLabel(CLOCK.format(version.at()) + "  " + versionWord(version.word())),
                    new Region(), changes);
            HBox.setHgrow(row.getChildren().get(2), Priority.ALWAYS);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("script-link");
            int index = k;
            row.setOnMouseClicked(event -> {
                openVersion = openVersion == index ? -1 : index;
                rebuildVersions();
            });
            versionsBox.getChildren().add(row);
            if (openVersion == k && !same) {
                versionsBox.getChildren().add(diffView(diff));
                if (host.editable() || browser == null) {
                    Button back = KuboCard.small(t("take this version back"), () -> {
                        replaceChanged(host.text(), version.text());
                        openVersion = -1;
                        rebuildVersions();
                    });
                    versionsBox.getChildren().add(back);
                }
            }
        }
    }

    private static String versionWord(String word) {
        return switch (word) {
            case "applied" -> com.kubo.i18n.Words.context("conf", "applied");
            case "refused" -> com.kubo.i18n.Words.context("conf", "refused");
            case "saved" -> com.kubo.i18n.Words.context("conf", "saved");
            default -> com.kubo.i18n.Words.context("conf", "opened");
        };
    }

    /** The lines that differ, with two of context, as a terminal shows a diff. */
    private Node diffView(List<LineDiff.Line> diff) {
        VBox box = new VBox(1);
        box.getStyleClass().add("conf-diff");
        boolean[] keep = new boolean[diff.size()];
        for (int k = 0; k < diff.size(); k++) {
            if (diff.get(k).change() != LineDiff.Change.SAME) {
                for (int j = Math.max(0, k - 2); j <= Math.min(diff.size() - 1, k + 2); j++) {
                    keep[j] = true;
                }
            }
        }
        int shown = 0;
        boolean gap = false;
        for (int k = 0; k < diff.size(); k++) {
            if (!keep[k]) {
                gap = true;
                continue;
            }
            if (gap && shown > 0) {
                box.getChildren().add(ScriptPanel.quiet("…"));
            }
            gap = false;
            if (shown++ > 80) {
                box.getChildren().add(ScriptPanel.quiet(t("+{0} more", diff.size() - k)));
                break;
            }
            LineDiff.Line line = diff.get(k);
            String mark = switch (line.change()) {
                case IN -> "+ ";
                case OUT -> "− ";
                case SAME -> "  ";
            };
            Label one = new Label(mark + ShellSecrets.mask(line.text()));
            one.getStyleClass().add("conf-diff-line");
            one.setTextOverrun(OverrunStyle.ELLIPSIS);
            Color colour = switch (line.change()) {
                case IN -> KuboCard.GREEN;
                case OUT -> KuboCard.RED;
                case SAME -> Flow.QUIET;
            };
            Worn.style(one, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
            box.getChildren().add(one);
        }
        return box;
    }

    // Pieces

    private VBox section(String title, Node content) {
        Label head = new Label(title.toUpperCase(Locale.ROOT));
        head.getStyleClass().add("script-section");
        return new VBox(8, head, content);
    }

    private HBox statusLine(String word, Color colour, String text, int line) {
        Label words = ScriptPanel.lineLabel(text);
        words.setWrapText(true);
        HBox.setHgrow(words, Priority.ALWAYS);
        HBox row = word.isEmpty() ? new HBox(8, spacer(), words) : new HBox(8, ScriptPanel.status(word, colour), words);
        row.setAlignment(Pos.TOP_LEFT);
        if (line > 0) {
            row.getStyleClass().add("script-link");
            row.setOnMouseClicked(event -> host.goToLine(line));
        }
        return row;
    }

    private static Region spacer() {
        Region r = new Region();
        r.setMinWidth(54);
        r.setPrefWidth(54);
        return r;
    }

    /** sshd keywords given many times: their first value is not the whole story. */
    private static final class ConfApplyHelp {
        static boolean many(String key) {
            return java.util.Set.of("port", "listenaddress", "hostkey", "acceptenv", "allowusers", "denyusers",
                    "allowgroups", "denygroups", "subsystem", "authorizedkeysfile", "include", "setenv",
                    "hostcertificate", "permitlisten", "permitopen").contains(key);
        }
    }

    /** For previews: the same colours as the drawings. */
    private static final class Flow {
        static final Color QUIET = com.kubo.ui.Flow.QUIET;
    }

    /** Unused import keeper for Optional in older javac versions. */
    @SuppressWarnings("unused")
    private static Optional<String> none() {
        return Optional.empty();
    }
}
