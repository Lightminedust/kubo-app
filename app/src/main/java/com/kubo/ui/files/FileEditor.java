package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.FileBrowser;
import com.kubo.files.FileCommands;
import com.kubo.model.files.FileText;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Framed;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.TextAlignment;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;

/**
 * Edits one text file of the server. The file is read whole, edited locally and written back in one go;
 * a save is refused when someone changed the file on the server meanwhile, unless the user overwrites it.
 */
public final class FileEditor extends StackPane {

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());
    private static final Font TEXT_FONT = Font.font("Consolas", 13);
    private static final Font GUTTER_FONT = Font.font("Consolas", 11);
    private static final Font SMALL_FONT = Font.font("Segoe UI", 9);
    // Must match ".editor-area .content" in the stylesheet.
    private static final double PADDING_TOP = 10;
    private static final Color GROUND = Color.web("#050508");
    private static final Color RULE = Color.web("#1c1c24");
    private static final Color MUTED = Color.web("#4a4a57");
    private static final Color TEXT = Color.web("#f4f4f7");
    private static final Color CHANGED = Color.web("#ff3fd8");
    private static final Color LINE = Color.web("#8d8d9b");

    private final FileBrowser browser;
    private final String path;
    private final String name;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-editor");
        thread.setDaemon(true);
        return thread;
    });

    private final TextArea area = new TextArea();
    /** What the file can also be shown as, when its name says: a tree, columns, or names and values. */
    private final java.util.Optional<com.kubo.ui.StructuredView.Format> format;
    private final StackPane viewHolder = new StackPane();
    private final javafx.scene.control.ToggleGroup modeGroup = new javafx.scene.control.ToggleGroup();
    private final javafx.scene.control.ToggleButton viewMode = new javafx.scene.control.ToggleButton(t("view"));
    private final javafx.scene.control.ToggleButton textMode = new javafx.scene.control.ToggleButton(t("text"));
    private HBox textBody;
    private Pane minimapPane;
    private final Canvas gutter = new Canvas();
    private final Canvas minimap = new Canvas();
    /** What changes the way the file is shown, and the search in it. */
    private final HBox tools = new HBox(12);
    private final Label sizeBadge = badge("—");
    private final Label endingBadge = badge("lf");
    private final Label encodingBadge = badge("utf-8");
    private final Label readOnlyBadge = badge("");
    private final Label statusLabel = label(t("reading…"), "editor-status");
    private final Label positionLabel = label(t("ln 1, col 1"), "editor-status");
    private final Label linesLabel = label("", "editor-status");
    private final TextField findField = new TextField();
    private final Button saveButton = new Button(t("save"));
    /** Turns a file opened to read into one being edited. */
    private final Button editButton = new Button(t("edit"));
    private final Label kicker = label("", "status-mode");
    /** True while the file is only being read. */
    private boolean reading;
    /** For a file read out of an archive: how its start, or its end, is read. Null for a file of the server. */
    private final java.util.function.Function<Boolean, FileText> source;
    /** True to read the end of a file of an archive, where a log says what happened last. */
    private boolean end;
    private final javafx.scene.control.ToggleGroup partGroup = new javafx.scene.control.ToggleGroup();
    private final javafx.scene.control.ToggleButton startPart = new javafx.scene.control.ToggleButton(t("start"));
    private final javafx.scene.control.ToggleButton endPart = new javafx.scene.control.ToggleButton(t("end"));
    private final Button reloadButton = new Button(t("reload"));
    private final HBox conflictBar;
    private final VBox messageCard = new VBox(8);
    private final GhostPage ghost = new GhostPage();
    private final StackPane dialogLayer = new StackPane();
    private final PauseTransition analysis = new PauseTransition(Duration.millis(140));
    private final AnimationTimer animation;
    private final double lineHeight;

    private FileText loaded;
    /** Where to go once the file is there, 0 for its beginning. */
    private int wantedLine;
    private String savedText = "";
    private String version = "";
    private boolean saving;
    /** The page is told what was written: what it gives back meanwhile is not typed over what is there. */
    private boolean keeping;
    private boolean loading;
    private boolean closeAfterSave;
    private double clock;
    private double savedFlash = -1;

    /** For a script: its text in colour, what it does beside it, proposals as it is typed. Null otherwise. */
    private ShellOverlay overlay;
    private ScriptPanel panel;
    private CompletionBox completion;
    private final Pane popupLayer = new Pane();
    private final StackPane areaStack = new StackPane();
    private final javafx.scene.control.ToggleButton panelToggle = new javafx.scene.control.ToggleButton(t("workbench"));
    private com.kubo.shell.ScriptReading scriptReading;
    /** True once asked to show the secrets written in the script. */
    private boolean secretsShown;
    /** The line a run of the script has reached, counted from 1; 0 when none runs. */
    private int runningLine;
    private final PauseTransition readingPause = new PauseTransition(Duration.millis(300));
    private final PauseTransition proposing = new PauseTransition(Duration.millis(90));
    private final HBox lineReading = new HBox(8);
    private final java.util.Map<String, java.util.List<RemoteEntry>> folders = new java.util.HashMap<>();
    private String home = "";
    /** Only for the previews, which have no server: the files beside this one. */
    private final java.util.Map<String, String> known = new java.util.LinkedHashMap<>();
    private boolean typedOne;
    private Runnable afterSave;
    private Runnable afterSaveFailed;

    /** For a configuration file: its kind, what it says, the workbench beside. Null otherwise. */
    private com.kubo.conf.ConfKind confKind;
    private com.kubo.conf.ConfReading confReading;
    private ConfPanel confPanel;
    /** For a file of Docker or Kubernetes: what it is shown as, and what helps to write it. Null otherwise. */
    private FilePage page;
    /** What the page asks before it is saved was answered. */
    private boolean agreed;
    private YamlHelp help;
    /** True once the text itself was asked for: the file does not go back to its drawing by itself. */
    private boolean asText;

    /** For a file of a cloned repository: what changed since it was committed, and by whom it was written. Null until git is asked. */
    private FileGit fileGit;
    /** The workbench was there before the side of git took its place. */
    private boolean benchWas;
    private final javafx.scene.control.ToggleButton gitToggle = new javafx.scene.control.ToggleButton("git");
    private final Label wroteLabel = label("", "editor-status");

    /** The margin's bars for a configuration file: what the reading and the server found wrong, by line. */
    private java.util.Map<Integer, Color> confBars = java.util.Map.of();

    private int[] lineStarts = {0};
    private int[] lineIndent = {0};
    private int[] lineLength = {0};
    private int changedFrom = -1;
    private int changedTo = -1;

    private Consumer<String> onSaved = saved -> {
    };
    private Consumer<String> onTitle = title -> {
    };
    private Runnable onClose = () -> {
    };

    /**
     * @param browser null to build the editor without a server (previews)
     */
    public FileEditor(FileBrowser browser, String path) {
        this(browser, path, false);
    }

    /**
     * @param reading true to open the file to read it: nothing can change until "edit" is pressed
     */
    public FileEditor(FileBrowser browser, String path, boolean reading) {
        this(browser, path, reading, null);
    }

    /**
     * A file of an archive, read straight out of it: it is only read, and its start or its end is asked for.
     *
     * @param source reads the file, its end when given true
     */
    public FileEditor(FileBrowser browser, String path, java.util.function.Function<Boolean, FileText> source) {
        this(browser, path, true, source);
    }

    private FileEditor(FileBrowser browser, String path, boolean reading,
                       java.util.function.Function<Boolean, FileText> source) {
        this.reading = reading;
        this.source = source;
        this.browser = browser;
        this.path = path;
        this.name = RemoteEntry.folder(path).name();
        this.format = com.kubo.ui.StructuredView.formatOf(name);
        this.lineHeight = AreaLines.of(TEXT_FONT).height();
        getStyleClass().add("editor-view");

        area.getStyleClass().add("editor-area");
        // The margin and the colours are drawn with TEXT_FONT: the area keeps that very font, whatever a sheet says.
        // Code keeps its columns in every look, and stays under the coloured copy laid over it.
        area.setStyle("-fx-font-family: \"Consolas\"; -fx-font-size: 13px;");
        area.setWrapText(false);
        area.setEditable(false);
        HBox.setHgrow(area, Priority.ALWAYS);

        Pane gutterPane = canvasPane(gutter, 62, this::drawGutter);
        minimapPane = canvasPane(minimap, 104, this::drawMinimap);
        areaStack.getChildren().add(area);
        HBox.setHgrow(areaStack, Priority.ALWAYS);
        HBox written = new HBox(gutterPane, areaStack, minimapPane);
        HBox.setHgrow(written, Priority.ALWAYS);
        Framed.on(written);
        textBody = new HBox(written);
        // Kubo itself has the text and its workbench edge to edge; elsewhere each has its pane.
        Worn.follow(textBody, style -> {
            boolean whole = style.frame() == Style.Frame.PANE;
            textBody.setPadding(whole ? Insets.EMPTY : new Insets(6, 24, 14, 24));
            textBody.setSpacing(whole ? 0 : 16);
            written.setPadding(whole ? Insets.EMPTY : new Insets(8, 6, 6, 4));
        });
        gutter.setOnMouseClicked(this::gutterClicked);
        viewHolder.setPadding(new Insets(4, 40, 8, 36));
        viewHolder.setVisible(false);
        viewHolder.setManaged(false);
        StackPane body = new StackPane(textBody, viewHolder, ghost);

        conflictBar = buildConflictBar();
        VBox top = new VBox(buildHeader(), buildInfoRow(), conflictBar);

        lineReading.setAlignment(Pos.CENTER_LEFT);
        lineReading.setMinWidth(0);
        HBox.setHgrow(lineReading, Priority.SOMETIMES);
        wroteLabel.setMinWidth(0);
        wroteLabel.setMaxWidth(520);
        wroteLabel.setCursor(javafx.scene.Cursor.HAND);
        wroteLabel.setOnMouseClicked(event -> {
            showGit(true);
            fileGit.openWriterOf(caretLine());
        });
        HBox said = new HBox(18, statusLabel, wroteLabel, lineReading);
        said.setAlignment(Pos.CENTER_LEFT);
        said.setMinWidth(0);
        statusLabel.setMinWidth(Region.USE_PREF_SIZE);
        HBox bar = new com.kubo.ui.FootBar(kicker, said, positionLabel, linesLabel);

        BorderPane layout = new BorderPane(body);
        layout.setTop(top);
        layout.setBottom(bar);

        messageCard.getStyleClass().add("chooser-card");
        messageCard.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        messageCard.setVisible(false);
        dialogLayer.setVisible(false);
        dialogLayer.getStyleClass().add("picker-scrim");
        popupLayer.setPickOnBounds(false);
        getChildren().addAll(layout, popupLayer, messageCard, dialogLayer);

        area.textProperty().addListener((observable, previous, text) -> {
            indexLines(text);
            analysis.playFromStart();
            refreshState();
            drawGutter();
            if (overlay != null) {
                overlay.setText(text);
                readingPause.playFromStart();
                if (panel != null) {
                    panel.runner().textChanged();
                }
                typedOne = previous != null && text.length() == previous.length() + 1;
                if (completion.showing() || typedOne) {
                    proposing.playFromStart();
                }
            }
        });
        readingPause.setOnFinished(event -> readScript());
        proposing.setOnFinished(event -> propose(false));
        analysis.setOnFinished(event -> analyzeChanges());
        area.caretPositionProperty().addListener((observable, previous, caret) -> {
            updatePosition();
            drawGutter();
            showLineReading();
            showWriter();
        });
        area.scrollTopProperty().addListener((observable, previous, scroll) -> {
            drawGutter();
            drawMinimap();
        });
        area.heightProperty().addListener((observable, previous, height) -> drawMinimap());
        minimap.setOnMousePressed(this::scrollFromMinimap);
        minimap.setOnMouseDragged(this::scrollFromMinimap);

        addEventFilter(KeyEvent.KEY_PRESSED, this::handleKey);

        animation = new AnimationTimer() {
            private long start = -1;

            @Override
            public void handle(long now) {
                if (start < 0) {
                    start = now;
                }
                clock = (now - start) / 1e9;
                drawMinimap();
                if (!loading && !saving && (savedFlash < 0 || clock - savedFlash > 1.2)) {
                    stop();
                    start = -1;
                    drawMinimap();
                }
            }
        };
        setLoading(true);
        refreshState();
    }

    public void setOnSaved(Consumer<String> onSaved) {
        this.onSaved = onSaved;
    }

    /**
     * Receives the window title, now and whenever it changes.
     */
    public void setOnTitle(Consumer<String> onTitle) {
        this.onTitle = onTitle;
        refreshState();
    }

    /**
     * Called when the editor asks its window to close, after the user decided about unsaved changes.
     */
    public void setOnClose(Runnable onClose) {
        this.onClose = onClose;
    }

    public void load() {
        if (browser == null) {
            return;
        }
        if (source == null && format.orElse(null) == com.kubo.ui.StructuredView.Format.SQLITE) {
            loadDatabase();
            return;
        }
        setLoading(true);
        boolean tail = end;
        worker.execute(() -> {
            FileText read = source != null ? source.apply(tail) : reading ? browser.readToLook(path)
                    : browser.read(path);
            FileText text = read.failed() && source == null ? com.kubo.ui.docker.DockerPages.blank(path, browser::look)
                    .or(() -> com.kubo.ui.github.file.GitPages.blank(path, browser::look)).orElse(read) : read;
            Platform.runLater(() -> show(text));
        });
    }

    public boolean isDirty() {
        return loaded != null && !loaded.failed() && (!area.getText().equals(savedText) || page != null && !page.beside().isEmpty());
    }

    /**
     * Asks what to do with unsaved changes before closing.
     */
    public void confirmClose() {
        if (!isDirty()) {
            onClose.run();
            return;
        }
        Button save = primary(t("save and close"), () -> {
            hideDialog();
            closeAfterSave = true;
            save(false);
        });
        Button discard = danger(t("discard"), () -> {
            hideDialog();
            onClose.run();
        });
        showDialog(t("unsaved changes"), name, save, discard);
    }

    public void shutdown() {
        animation.stop();
        analysis.stop();
        worker.shutdownNow();
    }

    /**
     * Shows a file read from the server; also used by previews.
     */
    void show(FileText text) {
        setLoading(false);
        loaded = text;
        conflictBar.setVisible(false);
        conflictBar.setManaged(false);
        if (text.failed()) {
            area.clear();
            savedText = "";
            area.setDisable(true);
            showMessage(t("cannot open this file"), text.error());
            setStatus(text.error().lines().findFirst().orElse(""), "editor-status-error");
            refreshState();
            com.kubo.ui.Missed.in(this, this::load);
            return;
        }
        boolean binary = text.readOnly() && text.text().isEmpty() && text.readOnlyReason().equals("Binary file");
        area.setDisable(binary);
        savedText = text.text();
        version = text.version();
        area.setText(text.text());
        area.positionCaret(0);
        area.setScrollTop(0);
        area.setEditable(!text.readOnly() && !reading);
        if (binary) {
            showMessage(t("binary file"), "");
        } else {
            messageCard.setVisible(false);
        }
        endingBadge.setText(text.crlf() ? "crlf" : "lf");
        readOnlyBadge.setText(text.readOnly() ? t("read only  ·  {0}", t(text.readOnlyReason())) : "");
        readOnlyBadge.setVisible(text.readOnly());
        readOnlyBadge.setManaged(text.readOnly());
        analyzeChanges();
        setStatus(t("opened {0}", CLOCK.format(Instant.now())), "editor-status");
        if (!binary && isScript(name, text.text())) {
            startScript(text.text());
        } else if (!binary && (confPanel != null || overlay == null)) {
            com.kubo.conf.ConfKind.of(path, text.text()).ifPresent(kind -> startConf(kind, text.text()));
        }
        if (!binary && confPanel == null && panel == null) {
            startPage(text.text());
        }
        if (fileGit != null && !binary) {
            fileGit.ask();
        }
        refreshState();
        // A file Kubo can show for what it holds opens that way: the text is one click away to edit it. A
        // configuration file opens in its workbench instead.
        boolean drawn = page != null || format.isPresent() && com.kubo.ui.StructuredView.worthShowing(format.get(), text.text());
        if (drawn && !binary && confPanel == null && wantedLine == 0 && !asText) {
            setViewing(true);
        } else {
            if (page != null) {
                setViewing(false);
            }
            Platform.runLater(area::requestFocus);
        }
        goToWanted();
    }

    /** What draws no pane of its own is given one, where the look has some. */
    private static Node inItsPane(Node view) {
        StackPane pane = new StackPane(view);
        pane.setMinSize(0, 0);
        Framed.on(pane);
        Worn.follow(pane, style -> pane.setPadding(style.frame() == Style.Frame.PANE ? Insets.EMPTY : new Insets(14, 18, 14, 18)));
        return pane;
    }

    /** Shows the file for what it holds, or as text to edit; the view is built from the text as it is now. */
    void setViewing(boolean viewing) {
        if (format.isEmpty() && page == null) {
            return;
        }
        (viewing ? viewMode : textMode).setSelected(true);
        asText = !viewing;
        if (viewing && page != null) {
            page.text(area.getText());
            viewHolder.getChildren().setAll(page.node());
        } else if (viewing) {
            viewHolder.getChildren().setAll(inItsPane(com.kubo.ui.StructuredView.viewOf(format.get(), area.getText(), path)));
        } else {
            viewHolder.getChildren().clear();
            Platform.runLater(() -> {
                area.requestFocus();
                if (page != null) {
                    toCaret();
                }
            });
        }
        viewHolder.setVisible(viewing);
        viewHolder.setManaged(viewing);
        textBody.setVisible(!viewing);
        textBody.setManaged(!viewing);
        findField.setVisible(!viewing);
        findField.setManaged(!viewing);
        if (page != null) {
            // Where the caret is means nothing beside a drawing.
            positionLabel.setVisible(!viewing);
            positionLabel.setManaged(!viewing);
            showLineReading();
        }
    }

    /**
     * Replaces the text as if typed, for previews.
     */
    void type(String text) {
        area.setText(text);
        analyzeChanges();
    }

    // Saving

    private void save(boolean overwrite) {
        if (loaded == null || loaded.failed() || loaded.readOnly() || saving || reading) {
            return;
        }
        if (browser == null) {
            return;
        }
        if (page != null) {
            // What was typed just before reaches the page a moment later: it is what is saved, and what is asked about.
            page.text(area.getText());
        }
        if (page != null && !agreed && page.asks(() -> {
            agreed = true;
            save(overwrite);
            agreed = false;
        })) {
            return;
        }
        String text = area.getText();
        String before = savedText;
        Optional<String> expected = overwrite || version.isEmpty() ? Optional.empty() : Optional.of(version);
        FilePage.Writer writer = page == null ? null : page.writer();
        java.util.List<FilePage.Beside> beside = page == null ? java.util.List.of() : page.beside();
        saving = true;
        setStatus(t("saving…"), "editor-status");
        refreshState();
        startAnimation();
        worker.execute(() -> {
            CommandEntry result = null;
            java.util.List<FileText> written = new java.util.ArrayList<>();
            String failed = "";
            for (FilePage.Beside one : beside) {
                result = writeBeside(one, overwrite);
                if (!result.success()) {
                    failed = RemoteEntry.folder(one.path()).name();
                    break;
                }
                written.add(new FileText(one.path(), one.text(), FileCommands.parseVersion(result).orElse(""), one.was() != null && one.was().crlf(),
                        "", ""));
            }
            if (result == null || result.success()) {
                result = writer != null ? writer.write(browser, text, before, loaded.crlf(), expected)
                        : browser.write(path, text, loaded.crlf(), expected);
            }
            CommandEntry last = result;
            String at = failed;
            Platform.runLater(() -> {
                if (page != null) {
                    written.forEach(page::written);
                }
                saved(text, last, at);
            });
        });
    }

    /** Writes a file that goes with this one. One that was not there is closed to the others before anything is in it, when it has to be. */
    private CommandEntry writeBeside(FilePage.Beside one, boolean overwrite) {
        if (one.was() == null && one.own()) {
            CommandEntry made = browser.createFile(one.path());
            if (!made.success()) {
                return made;
            }
            CommandEntry closed = browser.changeMode(one.path(), new com.kubo.model.files.PermissionMode(0600));
            if (!closed.success()) {
                return closed;
            }
        }
        return browser.write(one.path(), one.text(), one.was() != null && one.was().crlf(),
                overwrite || one.was() == null ? Optional.empty() : Optional.of(one.was().version()));
    }

    /** @param at the name of the other file that could not be written, empty when it is this one or none */
    private void saved(String text, CommandEntry result, String at) {
        saving = false;
        if (result.success()) {
            savedText = text;
            version = FileCommands.parseVersion(result).orElse(version);
            conflictBar.setVisible(false);
            conflictBar.setManaged(false);
            setStatus(t("saved {0}", CLOCK.format(Instant.now())), "editor-status-ok");
            savedFlash = clock;
            startAnimation();
            analyzeChanges();
            onSaved.accept(path);
            if (fileGit != null) {
                fileGit.ask();
            }
            if (page != null) {
                kept(text);
            }
            if (panel != null) {
                panel.check();
            }
            if (confPanel != null) {
                confPanel.saved(text);
            }
            Runnable then = afterSave;
            afterSave = null;
            afterSaveFailed = null;
            if (then != null) {
                then.run();
            }
            if (closeAfterSave) {
                onClose.run();
            }
        } else if (result.exitCode() == FileCommands.CHANGED_EXIT) {
            closeAfterSave = false;
            afterSave = null;
            failedSave();
            conflictBar.setVisible(true);
            conflictBar.setManaged(true);
            setStatus(at.isEmpty() ? t("not saved: changed on the server") : t("not saved: {0} changed on the server", at), "editor-status-error");
        } else {
            closeAfterSave = false;
            afterSave = null;
            failedSave();
            String why = FileCommands.problem(result).lines().findFirst().orElse("");
            setStatus(t("not saved: {0}", at.isEmpty() ? why : at + ", " + why), "editor-status-error");
            if (page != null) {
                page.refused(why);
            }
        }
        refreshState();
    }

    /** The page learns that this text is the one on the server, and then what was typed since. */
    private void kept(String text) {
        keeping = true;
        try {
            page.text(text);
            page.saved();
        } finally {
            keeping = false;
        }
        page.text(area.getText());
    }

    /** A save asked by a workbench did not happen: it is told. */
    private void failedSave() {
        Runnable failed = afterSaveFailed;
        afterSaveFailed = null;
        if (failed != null) {
            failed.run();
        }
    }

    private void reload() {
        if (isDirty()) {
            Button reload = danger(t("reload"), () -> {
                hideDialog();
                load();
            });
            showDialog(t("reload from the server?"), t("your changes to {0} will be lost.", name), reload);
        } else {
            load();
        }
    }

    /** Reads the start or the end of a file of an archive; the button pressed again stays pressed. */
    private void readPart(boolean tail) {
        (tail ? endPart : startPart).setSelected(true);
        if (tail == end && loaded != null && !loading) {
            return;
        }
        end = tail;
        load();
    }

    /** From reading to editing: the same text, now open to change. */
    private void startEditing() {
        if (loaded == null || loaded.failed() || loaded.readOnly()) {
            return;
        }
        reading = false;
        area.setEditable(true);
        refreshState();
        setViewing(false);
        if (overlay != null) {
            // Now that it can change, the workbench offers its fixes.
            readScript();
        }
    }

    /**
     * An SQLite database is not text: the server opens it read-only and says its schema and rows, which are drawn
     * the way an SQL file is.
     */
    private void loadDatabase() {
        setLoading(true);
        worker.execute(() -> {
            com.kubo.command.CommandEntry answer = browser.sqlite(path);
            Platform.runLater(() -> {
                setLoading(false);
                textBody.setVisible(false);
                textBody.setManaged(false);
                findField.setVisible(false);
                findField.setManaged(false);
                if (answer.output().contains(com.kubo.files.FileCommands.NO_SQLITE)) {
                    showMessage(t("no sqlite3 or python3 on the server"), "");
                    return;
                }
                if (!answer.success()) {
                    String why = answer.error().isBlank() ? t("exit {0}", answer.exitCode()) : answer.error().strip();
                    showMessage(t("cannot open this file"), why.lines().findFirst().orElse(""));
                    setStatus(why.lines().findFirst().orElse(""), "editor-status-error");
                    com.kubo.ui.Missed.in(this, this::load);
                    return;
                }
                viewHolder.getChildren().setAll(inItsPane(new com.kubo.ui.SchemaView(com.kubo.model.files.SqlSchema.fromSqlite(
                        answer.output(), com.kubo.files.FileCommands.COUNTS), "sqlite")));
                viewHolder.setVisible(true);
                viewHolder.setManaged(true);
                setStatus(t("opened {0}", CLOCK.format(Instant.now())), "editor-status");
                refreshState();
            });
        });
    }

    // State

    private void refreshState() {
        boolean dirty = isDirty();
        boolean editable = loaded != null && !loaded.failed() && !loaded.readOnly();
        saveButton.setDisable(!editable || !dirty || saving);
        saveButton.setText(page != null && page.writer() != null ? t("apply") : t("save"));
        saveButton.setVisible(!reading);
        saveButton.setManaged(!reading);
        boolean database = format.orElse(null) == com.kubo.ui.StructuredView.Format.SQLITE;
        editButton.setVisible(reading && !database && source == null);
        editButton.setManaged(reading && !database && source == null);
        editButton.setDisable(!editable);
        reloadButton.setDisable(loading || saving);
        boolean showsDirty = statusLabel.getStyleClass().contains("editor-status-dirty");
        boolean showsError = statusLabel.getStyleClass().contains("editor-status-error");
        if (dirty && !saving && !showsDirty && !showsError) {
            setStatus(t("● modified"), "editor-status-dirty");
        } else if (!dirty && showsDirty) {
            setStatus(com.kubo.i18n.Words.context("editor", "saved"), "editor-status");
        }
        onTitle.accept((dirty ? "● " : "") + name);
        showMode();
    }

    /** Read or edited, and how it stands, at the start of the foot. */
    private void showMode() {
        kicker.setText(reading ? t("read.scope") : t("edit.scope"));
        String mood = "idle";
        for (String style : statusLabel.getStyleClass()) {
            mood = switch (style) {
                case "editor-status-dirty" -> "busy";
                case "editor-status-ok" -> "ok";
                case "editor-status-error" -> "error";
                default -> mood;
            };
        }
        kicker.getStyleClass().setAll("label", "status-mode", "status-mode-" + mood);
    }

    private void setStatus(String text, String styleClass) {
        statusLabel.getStyleClass().setAll("label", "editor-status", styleClass);
        statusLabel.setText(text);
        showMode();
    }

    private void setLoading(boolean value) {
        loading = value;
        ghost.run(value, t("reading"), path);
        if (value) {
            setStatus(t("reading…"), "editor-status");
            messageCard.setVisible(false);
            startAnimation();
        }
    }

    private void startAnimation() {
        animation.start();
    }

    private void showMessage(String title, String text) {
        Label note = label(text, "lede");
        note.setWrapText(true);
        note.setMaxWidth(420);
        messageCard.getChildren().setAll(label(name, "series"), label(title, "host-key-host"), note);
        messageCard.setVisible(true);
    }

    private void showDialog(String title, String text, Button... actions) {
        Label note = label(text, "card-note");
        note.setWrapText(true);
        note.setMaxWidth(360);
        Button cancel = new Button(t("cancel"));
        cancel.getStyleClass().add("ghost-button");
        cancel.setOnAction(event -> {
            closeAfterSave = false;
            hideDialog();
        });
        HBox buttons = new HBox(16, actions);
        buttons.getChildren().add(cancel);
        buttons.setAlignment(Pos.CENTER_LEFT);
        VBox card = new VBox(12, label(title, "card-title"), note, buttons);
        card.getStyleClass().add("float-card");
        card.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
        dialogLayer.getChildren().setAll(card);
        dialogLayer.setVisible(true);
        Platform.runLater(() -> actions[0].requestFocus());
    }

    private void hideDialog() {
        dialogLayer.setVisible(false);
        dialogLayer.getChildren().clear();
        area.requestFocus();
    }

    // Keys and find

    private void handleKey(KeyEvent event) {
        if (help != null && area.isFocused() && help.key(event)) {
            event.consume();
            return;
        }
        if (completion != null && completion.showing() && area.isFocused()) {
            switch (event.getCode()) {
                case DOWN -> {
                    completion.move(1);
                    event.consume();
                    return;
                }
                case UP -> {
                    completion.move(-1);
                    event.consume();
                    return;
                }
                case TAB, ENTER -> {
                    if (completion.take()) {
                        event.consume();
                        return;
                    }
                }
                case ESCAPE -> {
                    completion.hide();
                    event.consume();
                    return;
                }
                case LEFT, RIGHT, HOME, END, PAGE_UP, PAGE_DOWN -> completion.hide();
                default -> {
                }
            }
        }
        if (overlay != null && area.isFocused() && area.isEditable()) {
            if (event.isControlDown() && event.getCode() == KeyCode.SPACE) {
                propose(true);
                event.consume();
                return;
            }
            if (event.getCode() == KeyCode.ENTER && !event.isShortcutDown() && !event.isShiftDown()) {
                newLine();
                event.consume();
                return;
            }
        }
        if (event.getCode() == KeyCode.ESCAPE) {
            if (dialogLayer.isVisible()) {
                closeAfterSave = false;
                hideDialog();
            } else if (findField.isFocused()) {
                area.requestFocus();
            } else if (page != null && viewHolder.isVisible()) {
                // What is typed in is left first, and what is looked at only then.
                if (event.getTarget() instanceof javafx.scene.control.TextInputControl) {
                    page.node().requestFocus();
                } else {
                    page.back();
                }
            }
            event.consume();
        } else if (event.isShortcutDown() && event.getCode() == KeyCode.S) {
            save(false);
            event.consume();
        } else if (event.isShortcutDown() && event.getCode() == KeyCode.F) {
            String selected = area.getSelectedText();
            if (!selected.isEmpty() && selected.indexOf('\n') < 0) {
                findField.setText(selected);
            }
            findField.requestFocus();
            findField.selectAll();
            event.consume();
        } else if (event.getCode() == KeyCode.F3) {
            find(event.isShiftDown());
            event.consume();
        }
    }

    private void find(boolean backwards) {
        String query = findField.getText().toLowerCase(Locale.ROOT);
        findField.getStyleClass().remove("find-missing");
        if (query.isEmpty()) {
            return;
        }
        String text = area.getText().toLowerCase(Locale.ROOT);
        int index = backwards
                ? text.lastIndexOf(query, area.getSelection().getStart() - 1)
                : text.indexOf(query, area.getSelection().getEnd());
        if (index < 0) {
            index = backwards ? text.lastIndexOf(query) : text.indexOf(query);
        }
        if (index < 0) {
            findField.getStyleClass().add("find-missing");
            return;
        }
        area.selectRange(index, index + query.length());
        double y = PADDING_TOP + lineOf(index) * lineHeight;
        if (y < area.getScrollTop() + lineHeight || y > area.getScrollTop() + area.getHeight() - lineHeight * 3) {
            area.setScrollTop(clampScroll(y - area.getHeight() / 3));
        }
    }

    // Lines

    private void indexLines(String text) {
        int count = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        int[] starts = new int[count];
        int line = 1;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                starts[line++] = i + 1;
            }
        }
        lineStarts = starts;
        linesLabel.setText(count == 1 ? t("1 line") : t("{0} lines", count));
        updatePosition();
    }

    /**
     * The changed region (from the first to the last differing character) and each line's shape for the minimap.
     */
    private void analyzeChanges() {
        String text = area.getText();
        int lines = lineStarts.length;
        int[] indent = new int[lines];
        int[] length = new int[lines];
        for (int i = 0; i < lines; i++) {
            int start = lineStarts[i];
            int end = i + 1 < lines ? lineStarts[i + 1] - 1 : text.length();
            int spaces = 0;
            while (start + spaces < end && spaces < 60 && (text.charAt(start + spaces) == ' ' || text.charAt(start + spaces) == '\t')) {
                spaces++;
            }
            indent[i] = spaces;
            length[i] = end - start - spaces;
        }
        lineIndent = indent;
        lineLength = length;

        if (text.equals(savedText)) {
            changedFrom = -1;
            changedTo = -1;
        } else {
            int prefix = 0;
            int max = Math.min(text.length(), savedText.length());
            while (prefix < max && text.charAt(prefix) == savedText.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < max - prefix
                    && text.charAt(text.length() - 1 - suffix) == savedText.charAt(savedText.length() - 1 - suffix)) {
                suffix++;
            }
            changedFrom = lineOf(prefix);
            changedTo = Math.max(changedFrom, lineOf(Math.max(prefix, text.length() - suffix)));
        }
        sizeBadge.setText(Format.bytes(FileCommands.encode(text, loaded != null && loaded.crlf()).length));
        if (fileGit != null) {
            fileGit.textChanged();
            showGitState();
        }
        drawGutter();
        drawMinimap();
    }

    private int lineOf(int position) {
        int index = Arrays.binarySearch(lineStarts, position);
        return index >= 0 ? index : Math.max(0, -index - 2);
    }

    private void updatePosition() {
        int caret = Math.min(area.getCaretPosition(), area.getLength());
        int line = lineOf(caret);
        positionLabel.setText(t("ln {0}, col {1}", line + 1, caret - lineStarts[line] + 1));
    }

    // Drawing

    private void drawGutter() {
        double width = gutter.getWidth();
        double height = gutter.getHeight();
        if (width < 1 || height < 1) {
            return;
        }
        Brush gc = Brush.of(gutter);
        gc.setGlobalAlpha(1);
        gc.setFill(GROUND);
        gc.fillRect(0, 0, width, height);
        gc.setStroke(RULE);
        gc.strokeLine(width - 0.5, 0, width - 0.5, height);
        if (loaded == null || loaded.failed()) {
            return;
        }
        double top = area.getScrollTop();
        int caretLine = lineOf(Math.min(area.getCaretPosition(), area.getLength()));
        int first = Math.max(0, (int) Math.floor((top - PADDING_TOP) / lineHeight));
        gc.setFont(GUTTER_FONT);
        gc.setTextAlign(TextAlignment.RIGHT);
        gc.setTextBaseline(VPos.CENTER);
        for (int i = first; i < lineStarts.length; i++) {
            double y = PADDING_TOP + i * lineHeight - top;
            if (y > height) {
                break;
            }
            if (i >= changedFrom && i <= changedTo) {
                gc.setFill(CHANGED);
                gc.fillRect(width - 4, y + 1, 2, lineHeight - 2);
            }
            if (fileGit != null) {
                markCommitted(gc, i + 1, width - 10, y);
            }
            gc.setFill(i == caretLine ? TEXT : MUTED);
            gc.fillText(String.valueOf(i + 1), width - 14, y + lineHeight / 2);
            if (scriptReading != null) {
                markLine(gc, i + 1, y);
            } else if (confReading != null) {
                markConfLine(gc, i + 1, y);
            } else if (help != null && help.bar(i + 1) != null) {
                gc.setFill(help.bar(i + 1));
                gc.fillRect(0, y + 2, 2, lineHeight - 4);
            }
        }
    }

    /**
     * Every line as a particle bar: its indent, its length, magenta where it changed; the frame shows what the
     * editor shows, and a light runs down while saving.
     */
    private void drawMinimap() {
        double width = minimap.getWidth();
        double height = minimap.getHeight();
        if (width < 1 || height < 1) {
            return;
        }
        Brush gc = Brush.of(minimap);
        gc.setGlobalAlpha(1);
        gc.setFill(Color.web("#06060a"));
        gc.fillRect(0, 0, width, height);
        gc.setStroke(RULE);
        gc.strokeLine(0.5, 0, 0.5, height);
        if (loaded == null || loaded.failed()) {
            return;
        }
        int lines = Math.min(lineIndent.length, lineStarts.length);
        double pitch = Math.min(3, (height - 24) / Math.max(1, lines));
        for (int i = 0; i < lines; i++) {
            double y = 12 + i * pitch;
            if (y > height - 12) {
                break;
            }
            if (lineLength[i] <= 0) {
                continue;
            }
            boolean changed = i >= changedFrom && i <= changedTo;
            com.kubo.github.FileChanges.Hunk since = changed || fileGit == null ? null : fileGit.changes().on(i + 1);
            double x = 12 + lineIndent[i] * 1.6;
            double length = Math.min(lineLength[i], 80) * 1.05;
            gc.setFill(changed ? CHANGED : since != null && !since.in().isEmpty() ? sinceColour(since) : LINE);
            gc.setGlobalAlpha(changed || since != null && !since.in().isEmpty() ? 0.95 : 0.4 + 0.3 * hash(i));
            gc.fillRect(x, y, Math.max(1, Math.min(length, width - x - 8)), Math.max(0.8, pitch - (pitch >= 2 ? 1 : 0.2)));
        }

        double first = Math.max(0, (area.getScrollTop() - PADDING_TOP) / lineHeight);
        double shown = Math.max(1, area.getHeight() / lineHeight);
        double frameTop = 12 + first * pitch;
        double frameHeight = Math.max(6, Math.min(shown, lines) * pitch);
        gc.setGlobalAlpha(0.07);
        gc.setFill(BranchStyle.FOLDER);
        gc.fillRect(4, frameTop - 2, width - 8, frameHeight + 4);
        gc.setGlobalAlpha(0.85);
        gc.setStroke(BranchStyle.FOLDER);
        gc.setLineWidth(1);
        gc.strokeRect(4.5, frameTop - 1.5, width - 9, frameHeight + 3);

        double contentHeight = Math.min(height - 24, lines * pitch);
        if (saving) {
            double y = 12 + (clock * 0.8 % 1) * contentHeight;
            glow(gc, width / 2, y, BranchStyle.CODE);
        } else if (savedFlash >= 0 && clock - savedFlash < 1.2) {
            double t = (clock - savedFlash) / 1.2;
            gc.setGlobalAlpha((1 - t) * 0.35);
            gc.setFill(BranchStyle.CODE);
            gc.fillRect(2, 12, width - 4, contentHeight * Math.min(1, t * 2.5));
        }
        gc.setGlobalAlpha(1);
    }

    private static void glow(Brush gc, double x, double y, Color color) {
        gc.setFill(color);
        gc.setGlobalAlpha(0.25);
        gc.fillOval(x - 9, y - 9, 18, 18);
        gc.setGlobalAlpha(0.95);
        gc.fillOval(x - 2, y - 2, 4, 4);
        gc.setGlobalAlpha(0.5);
        gc.fillRect(8, y - 0.5, gc.getCanvas().getWidth() - 16, 1);
    }

    private void scrollFromMinimap(MouseEvent event) {
        int lines = lineStarts.length;
        double pitch = Math.min(3, (minimap.getHeight() - 24) / Math.max(1, lines));
        double line = (event.getY() - 12) / pitch;
        area.setScrollTop(clampScroll(PADDING_TOP + line * lineHeight - area.getHeight() / 2));
    }

    // Scripts

    /** A shell script, by its name or by its first line. */
    static boolean isScript(String name, String text) {
        if (name.endsWith(".sh") || name.endsWith(".bash")) {
            return true;
        }
        String first = text == null ? "" : text.lines().findFirst().orElse("");
        return first.startsWith("#!") && first.matches("#!\\s*\\S*(/|env\\s+)(ba|da|z|k)?sh\\b.*");
    }

    /** The workbench for a script: colours, the margin's signs, the panel beside, proposals. Once. */
    private void startScript(String text) {
        if (overlay == null) {
            overlay = new ShellOverlay(area, TEXT_FONT);
            areaStack.getChildren().add(overlay);
            completion = new CompletionBox(this::takeProposal);
            popupLayer.getChildren().add(completion);
            panel = new ScriptPanel(scriptHost(), browser, worker, path);
            Framed.on(panel);
            textBody.getChildren().add(panel);
            panelToggle.setVisible(true);
            panelToggle.setManaged(true);
            // Narrow, the text keeps the room: the panel already draws the whole script.
            Runnable fit = () -> {
                boolean room = textBody.getWidth() - (panel.isVisible() ? ScriptPanel.WIDTH : 0) > 860;
                minimapPane.setVisible(room);
                minimapPane.setManaged(room);
            };
            textBody.widthProperty().addListener((observable, before, now) -> fit.run());
            panel.visibleProperty().addListener((observable, before, now) -> fit.run());
            fit.run();
            area.focusedProperty().addListener((observable, before, now) -> {
                if (!now) {
                    completion.hide();
                }
            });
        }
        overlay.setText(text);
        readScript();
        if (browser != null) {
            panel.check();
            worker.execute(() -> {
                String found = browser.account().map(com.kubo.model.files.Account::home).orElse("");
                Platform.runLater(() -> home = found);
            });
        }
    }

    private ScriptPanel.Host scriptHost() {
        return new ScriptPanel.Host() {
            @Override
            public String text() {
                return area.getText();
            }

            @Override
            public int caret() {
                return area.getCaretPosition();
            }

            @Override
            public void goToLine(int line) {
                FileEditor.this.goToLine(line);
            }

            @Override
            public void replace(int from, int to, String text) {
                if (!area.isEditable()) {
                    return;
                }
                area.replaceText(Math.max(0, from), Math.min(area.getLength(), to), text);
                area.requestFocus();
            }

            @Override
            public boolean dirty() {
                return isDirty();
            }

            @Override
            public void save(Runnable then) {
                afterSave = then;
                FileEditor.this.save(false);
                if (!saving) {
                    afterSave = null;
                }
            }

            @Override
            public void checked() {
                markScript();
            }

            @Override
            public boolean editable() {
                return area.isEditable();
            }

            @Override
            public void revealSecrets(boolean shown) {
                secretsShown = shown;
                hideSecrets();
            }

            @Override
            public void runningLine(int line) {
                runningLine = line;
                drawGutter();
            }
        };
    }

    /** The secrets of the text put out of sight in its picture, unless asked to show them. */
    private void hideSecrets() {
        if (overlay == null || scriptReading == null && confReading == null) {
            return;
        }
        java.util.List<int[]> ranges = new java.util.ArrayList<>();
        if (!secretsShown) {
            for (com.kubo.shell.ShellSecrets.Secret secret : confReading != null ? confReading.secrets()
                    : scriptReading.secrets()) {
                ranges.add(new int[]{secret.start(), secret.end()});
            }
        }
        overlay.setHidden(ranges);
    }

    /** Reads the script again, as it is now. */
    private void readScript() {
        if (page != null) {
            page.text(area.getText());
            told();
            return;
        }
        if (confPanel != null) {
            readConf();
            return;
        }
        if (overlay == null) {
            return;
        }
        scriptReading = com.kubo.shell.ScriptReading.read(area.getText(), name);
        hideSecrets();
        panel.update(scriptReading);
        markScript();
        showLineReading();
    }

    /** The words the shell, shellcheck and Kubo found wrong, underlined; the margin drawn again. */
    private void markScript() {
        if (overlay == null) {
            return;
        }
        java.util.List<ShellOverlay.Mark> marks = new java.util.ArrayList<>();
        com.kubo.shell.ScriptCheck.Result check = panel.lastCheck();
        if (check != null) {
            check.syntax().forEach(problem -> marks.add(new ShellOverlay.Mark(problem.line(), 0,
                    com.kubo.ui.KuboCard.RED)));
            check.lint().forEach(problem -> marks.add(new ShellOverlay.Mark(problem.line(), problem.column(),
                    problem.level().equals("error") ? com.kubo.ui.KuboCard.RED : com.kubo.ui.KuboCard.AMBER)));
        }
        if (scriptReading != null) {
            for (com.kubo.shell.ScriptReading.Finding finding : scriptReading.findings()) {
                if (finding.kind() == com.kubo.shell.ScriptReading.Finding.Kind.RM_UNQUOTED
                        || finding.kind() == com.kubo.shell.ScriptReading.Finding.Kind.RM_EMPTY) {
                    marks.add(new ShellOverlay.Mark(finding.line(), 0, com.kubo.ui.KuboCard.RED));
                }
            }
        }
        overlay.setMarks(marks);
        drawGutter();
    }

    /** In the margin, a line's sign: what it does, in its colour; a bar where something is wrong. */
    private void markLine(Brush gc, int line, double y) {
        com.kubo.shell.ScriptReading.Act.Kind kind = scriptReading.lines().get(line);
        if (ScriptLook.marked(kind)) {
            com.kubo.ui.Flow.sign(gc, ScriptLook.glyph(kind), 6, y + (lineHeight - 10) / 2, 10,
                    ScriptLook.colour(kind));
        }
        javafx.scene.paint.Color bar = null;
        com.kubo.shell.ScriptCheck.Result check = panel.lastCheck();
        if (check != null && check.syntax().stream().anyMatch(problem -> problem.line() == line)) {
            bar = com.kubo.ui.KuboCard.RED;
        } else if (scriptReading.findingLines().contains(line) && line > 1
                || check != null && check.lint().stream().anyMatch(problem -> problem.line() == line)) {
            bar = com.kubo.ui.KuboCard.AMBER;
        }
        if (bar != null) {
            gc.setFill(bar);
            gc.fillRect(0, y + 2, 2, lineHeight - 4);
        }
        if (line == runningLine) {
            // The line a run has reached: a cyan block at the edge, like the terminal's cursor.
            gc.setFill(com.kubo.ui.KuboCard.CYAN);
            gc.fillRect(0, y + 1, 4, lineHeight - 2);
        }
    }

    private void gutterClicked(MouseEvent event) {
        if (loaded == null || loaded.failed()) {
            return;
        }
        int line = (int) Math.floor((event.getY() + area.getScrollTop() - PADDING_TOP) / lineHeight);
        if (line >= 0 && line < lineStarts.length) {
            goToLine(line + 1);
            if (fileGit != null && event.getX() > gutter.getWidth() - 13 && fileGit.changes().on(line + 1) != null) {
                showGit(true);
            }
        }
    }

    // In a cloned repository

    /** @param git what is asked about the file, null for nothing */
    void setGit(com.kubo.github.GitService git) {
        if (git == null || source != null || format.orElse(null) == com.kubo.ui.StructuredView.Format.SQLITE) {
            return;
        }
        startGit(git);
        if (loaded != null && !loaded.failed()) {
            fileGit.ask();
        }
    }

    FileGit startGit(com.kubo.github.GitService git) {
        fileGit = new FileGit(new FileGit.Host() {
            @Override
            public String text() {
                return area.getText();
            }

            @Override
            public void edit(Runnable then) {
                if (loaded == null || loaded.failed() || loaded.readOnly()) {
                    return;
                }
                if (reading) {
                    startEditing();
                }
                then.run();
            }

            @Override
            public void replace(String text) {
                double top = area.getScrollTop();
                area.replaceText(0, area.getLength(), text);
                Platform.runLater(() -> area.setScrollTop(clampScroll(top)));
            }

            @Override
            public void goTo(int line) {
                goToLine(line);
            }

            @Override
            public void save(Runnable then) {
                if (!isDirty()) {
                    then.run();
                    return;
                }
                afterSave = then;
                FileEditor.this.save(false);
            }

            @Override
            public void told() {
                showGitState();
                showWriter();
                drawGutter();
                drawMinimap();
            }

            @Override
            public void committed() {
                onSaved.accept(path);
            }
        }, git, path, worker);
        fileGit.setLine(this::caretLine);
        fileGit.setVisible(false);
        fileGit.setManaged(false);
        Framed.on(fileGit);
        textBody.getChildren().add(fileGit);
        gitToggle.setOnAction(event -> showGit(gitToggle.isSelected()));
        textBody.widthProperty().addListener((observable, before, now) -> fitGit());
        return fileGit;
    }

    /** The side of git takes the place of the workbench, which comes back when it is put away. */
    void showGit(boolean shown) {
        if (fileGit == null || !fileGit.told()) {
            return;
        }
        gitToggle.setSelected(shown);
        if (shown && viewHolder.isVisible()) {
            setViewing(false);
        }
        Node side = panel != null ? panel : confPanel;
        if (side != null && shown != fileGit.isVisible()) {
            if (shown) {
                benchWas = panelToggle.isSelected();
            }
            panelToggle.setSelected(!shown && benchWas);
            side.setVisible(panelToggle.isSelected());
            side.setManaged(panelToggle.isSelected());
        }
        fileGit.setVisible(shown);
        fileGit.setManaged(shown);
        fitGit();
    }

    private void fitGit() {
        if (panel == null && confPanel == null) {
            boolean room = textBody.getWidth() - (fileGit.isVisible() ? FileGit.WIDTH : 0) > 700;
            minimapPane.setVisible(room);
            minimapPane.setManaged(room);
        }
    }

    private void showGitState() {
        gitToggle.setVisible(fileGit.told());
        gitToggle.setManaged(fileGit.told());
        gitToggle.setText(fileGit.summary());
        if (!fileGit.told()) {
            fileGit.setVisible(false);
            fileGit.setManaged(false);
        }
    }

    private void showWriter() {
        // After the last line break there is a line that nobody wrote.
        boolean none = area.getCaretPosition() == area.getLength() && (area.getLength() == 0 || area.getText().endsWith("\n"));
        String who = fileGit == null || none || viewHolder.isVisible() ? null : fileGit.wrote(caretLine());
        wroteLabel.setText(who == null ? "" : who);
        wroteLabel.setVisible(who != null);
        wroteLabel.setManaged(who != null);
    }

    private int caretLine() {
        return lineOf(Math.min(area.getCaretPosition(), area.getLength())) + 1;
    }

    private static Color sinceColour(com.kubo.github.FileChanges.Hunk hunk) {
        return hunk.out().isEmpty() ? com.kubo.ui.MapSigns.GREEN : com.kubo.ui.MapSigns.AMBER;
    }

    /** In the margin: a line written since the last commit, one that changed, and where some were taken out. */
    private void markCommitted(Brush gc, int line, double x, double y) {
        com.kubo.github.FileChanges.Hunk hunk = fileGit.changes().on(line);
        if (hunk == null) {
            return;
        }
        if (hunk.in().isEmpty()) {
            gc.setFill(com.kubo.ui.FineSigns.FAULT);
            gc.fillRect(x - 1, y - 1, 8, 2);
        } else {
            gc.setFill(sinceColour(hunk));
            gc.fillRect(x, y, 3, lineHeight);
        }
    }

    /**
     * A scroll the text can really take: past its end the text area stops moving but keeps the asked value, and
     * the margin and the colours, drawn from that value, would slide away from the lines.
     */
    private double clampScroll(double wanted) {
        double most = Math.max(0, PADDING_TOP * 2 + lineStarts.length * lineHeight - area.getHeight());
        return Math.max(0, Math.min(wanted, most));
    }

    /** Goes to this line as soon as the file is there, counted from 1. */
    void openAt(int line) {
        wantedLine = line;
        if (loaded != null) {
            goToWanted();
        }
    }

    private void goToWanted() {
        if (wantedLine > 0 && !loaded.failed()) {
            int line = wantedLine;
            wantedLine = 0;
            // Where a line is is known once the text is laid out.
            Platform.runLater(() -> Platform.runLater(() -> goToLine(line)));
        }
    }

    /** The caret at the start of a line, counted from 1, the line chosen and shown. */
    void goToLine(int line) {
        int index = Math.max(0, Math.min(lineStarts.length - 1, line - 1));
        int start = lineStarts[index];
        int end = index + 1 < lineStarts.length ? lineStarts[index + 1] - 1 : area.getLength();
        area.selectRange(end, start);
        toCaret();
        area.requestFocus();
    }

    /** Scrolls to the line of the caret when it is not in sight. */
    private void toCaret() {
        double y = PADDING_TOP + lineOf(Math.min(area.getCaretPosition(), area.getLength())) * lineHeight;
        if (y < area.getScrollTop() + lineHeight || y > area.getScrollTop() + area.getHeight() - lineHeight * 3) {
            area.setScrollTop(clampScroll(y - area.getHeight() / 3));
        }
    }

    /** Under the text, what the caret's line does: its action, its command, what it acts on. */
    private void showLineReading() {
        lineReading.getChildren().clear();
        if (page != null && viewHolder.isVisible()) {
            return;
        }
        if (help != null) {
            lineReading.getChildren().setAll(help.line(lineOf(Math.min(area.getCaretPosition(), area.getLength())) + 1));
            return;
        }
        if (confReading != null) {
            showConfLine();
            return;
        }
        if (scriptReading == null) {
            return;
        }
        int line = lineOf(Math.min(area.getCaretPosition(), area.getLength())) + 1;
        java.util.List<com.kubo.shell.ScriptReading.Act> acts = scriptReading.actsOn(line);
        com.kubo.shell.ScriptReading.Act strongest = null;
        for (com.kubo.shell.ScriptReading.Act act : acts) {
            if (strongest == null || act.kind().ordinal() < strongest.kind().ordinal()) {
                strongest = act;
            }
        }
        if (strongest == null || !ScriptLook.marked(strongest.kind())) {
            return;
        }
        String word = ScriptLook.word(strongest.kind());
        Label tag = com.kubo.ui.KuboCard.pill(word.toUpperCase(Locale.ROOT), ScriptLook.colour(strongest.kind()));
        String targets = String.join("  ·  ", strongest.targets());
        Label what = label(com.kubo.shell.ShellSecrets.mask((strongest.sudo() ? "sudo " : "") + strongest.command()
                + (targets.isEmpty() ? "" : "  " + targets)), "editor-status");
        what.setMinWidth(0);
        what.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        lineReading.getChildren().addAll(tag, what);
    }

    /** A new line keeps the indentation of the one before, one step more after "then", "do", "{". */
    private void newLine() {
        String text = area.getText();
        int caret = area.getCaretPosition();
        int start = text.lastIndexOf('\n', Math.max(0, caret - 1)) + 1;
        if (caret == 0) {
            start = 0;
        }
        String line = text.substring(start, caret);
        int k = 0;
        while (k < line.length() && (line.charAt(k) == ' ' || line.charAt(k) == '\t')) {
            k++;
        }
        String indent = line.substring(0, k);
        String code = line.strip();
        if (confKind != null) {
            if (code.endsWith("{")) {
                indent += indent.contains("\t") ? "\t" : "    ";
            }
            area.replaceSelection("\n" + indent);
            return;
        }
        if (code.endsWith("then") || code.endsWith("do") || code.endsWith("{") || code.endsWith("else")
                || code.matches(".*\\bin$") || code.endsWith(")") && code.matches("[^()]*\\)$")
                && !code.startsWith("(")) {
            indent += indent.contains("\t") ? "\t" : "  ";
        }
        area.replaceSelection("\n" + indent);
    }

    // Proposals

    /**
     * Proposes what fits where the caret is. Typed one character at a time, it shows only when something fits
     * well; asked with Ctrl+Space, it shows whatever fits.
     */
    private void propose(boolean asked) {
        propose(asked, false);
    }

    private void propose(boolean asked, boolean anyway) {
        if (overlay == null || !anyway && (!area.isFocused() || !area.isEditable())) {
            return;
        }
        if (help != null) {
            help.propose(asked, typedOne);
            return;
        }
        if (confKind != null) {
            proposeConf(asked);
            return;
        }
        String text = area.getText();
        int caret = area.getCaretPosition();
        if (area.getSelection().getLength() > 0) {
            completion.hide();
            return;
        }
        com.kubo.shell.ShellCompletion.Ask ask = com.kubo.shell.ShellCompletion.at(text, caret);
        boolean shown = completion.showing();
        String prefix = ask.prefix();
        boolean worth = switch (ask.context()) {
            case COMMAND -> prefix.length() >= 2;
            case OPTION -> prefix.length() >= 1;
            case WORD -> prefix.length() >= 1;
            case VARIABLE -> prefix.length() >= 1;
            case PATH -> true;
            case NONE -> false;
        };
        if (!asked && !shown && !(worth && typedOne)) {
            return;
        }
        if (!asked && shown && ask.context() == com.kubo.shell.ShellCompletion.Context.NONE) {
            completion.hide();
            return;
        }
        javafx.geometry.Point2D at = popupLayer.sceneToLocal(overlay.localToScene(overlay.caretPoint()));
        if (ask.context() == com.kubo.shell.ShellCompletion.Context.PATH) {
            String folder = com.kubo.shell.ShellCompletion.folderToList(ask.folder(), home,
                    path.substring(0, Math.max(1, path.lastIndexOf('/'))), scriptReading);
            java.util.List<RemoteEntry> known = folders.get(folder);
            if (folder.isEmpty() || known == null && browser == null) {
                completion.hide();
                return;
            }
            if (known == null) {
                completion.waitFor(t("reading {0}…", folder), at.getX(), at.getY());
                worker.execute(() -> {
                    com.kubo.model.files.DirectoryListing listing = browser.list(folder);
                    java.util.List<RemoteEntry> entries = listing.failed() ? java.util.List.of() : listing.entries();
                    Platform.runLater(() -> {
                        folders.put(folder, entries);
                        if (completion.showing()) {
                            propose(true);
                        }
                    });
                });
                return;
            }
            java.util.List<String> folderNames = new java.util.ArrayList<>();
            java.util.List<String> fileNames = new java.util.ArrayList<>();
            for (RemoteEntry entry : known) {
                (entry.type() == RemoteEntry.Type.DIRECTORY ? folderNames : fileNames).add(entry.name());
            }
            completion.show(com.kubo.shell.ShellCompletion.paths(ask, folderNames, fileNames), at.getX(), at.getY());
            return;
        }
        com.kubo.shell.ScriptCheck.Result check = panel.lastCheck();
        java.util.List<com.kubo.shell.ShellCompletion.Item> items = com.kubo.shell.ShellCompletion.items(ask,
                scriptReading, check == null ? java.util.Set.of() : check.commands());
        if (!asked && items.size() == 1 && items.get(0).insert().equals(prefix)) {
            completion.hide();
            return;
        }
        completion.show(items, at.getX(), at.getY());
    }

    /** Puts a proposal in place of the word being typed; a folder proposes its own names next. */
    private void takeProposal(com.kubo.shell.ShellCompletion.Item item) {
        if (confKind != null) {
            takeConfProposal(item);
            return;
        }
        String text = area.getText();
        int caret = area.getCaretPosition();
        com.kubo.shell.ShellCompletion.Ask ask = com.kubo.shell.ShellCompletion.at(text, caret);
        int lineStart = text.lastIndexOf('\n', Math.max(0, ask.from() - 1)) + 1;
        int k = lineStart;
        while (k < text.length() && (text.charAt(k) == ' ' || text.charAt(k) == '\t')) {
            k++;
        }
        String insert = com.kubo.shell.ShellCompletion.indented(item.insert(), text.substring(lineStart, k));
        int mark = insert.indexOf(com.kubo.shell.ShellCompletion.CARET);
        insert = insert.replace(String.valueOf(com.kubo.shell.ShellCompletion.CARET), "");
        area.replaceText(ask.from(), caret, insert);
        area.positionCaret(ask.from() + (mark >= 0 ? mark : insert.length()));
        if (item.type() == com.kubo.shell.ShellCompletion.ItemKind.FOLDER) {
            Platform.runLater(() -> propose(true));
        }
    }


    // Files of Docker, Kubernetes, git and GitHub

    /** Such a file is drawn in place of its text, and its text is written with the same knowledge. */
    private void startPage(String text) {
        FilePage its = com.kubo.ui.docker.DockerPages.of(path, text, pageHost());
        its = its == null ? com.kubo.ui.github.file.GitPages.of(path, text, pageHost()) : its;
        if (its == null) {
            return;
        }
        page = its;
        if (overlay == null) {
            overlay = new ShellOverlay(area, TEXT_FONT, page.insight().look().cutter(), ScriptLook.WORD);
            areaStack.getChildren().add(overlay);
            help = new YamlHelp(area, overlay, popupLayer, page::insight);
            completion = help.box();
            viewMode.setText(t("drawing"));
            Node modes = viewMode.getParent();
            modes.setVisible(true);
            modes.setManaged(true);
            viewHolder.setPadding(new Insets(14, 28, 14, 28));
            area.focusedProperty().addListener((observable, before, now) -> {
                if (!now) {
                    completion.hide();
                }
            });
        }
        overlay.setText(text);
        told();
    }

    /** What is wrong in it was looked for again. */
    private void told() {
        overlay.setMarks(help.marks());
        drawGutter();
        showLineReading();
    }

    private FilePage.Editor pageHost() {
        return new FilePage.Editor() {
            @Override
            public boolean writable() {
                return loaded != null && !loaded.readOnly() && source == null;
            }

            @Override
            public void write(String text) {
                if (keeping) {
                    return;
                }
                if (reading) {
                    reading = false;
                    area.setEditable(true);
                }
                // Only what is another: the caret is then where it was changed, for whoever looks at the text next.
                String now = area.getText();
                int most = Math.min(now.length(), text.length());
                int from = 0;
                while (from < most && now.charAt(from) == text.charAt(from)) {
                    from++;
                }
                int same = 0;
                while (same < most - from && now.charAt(now.length() - 1 - same) == text.charAt(text.length() - 1 - same)) {
                    same++;
                }
                if (!now.equals(text)) {
                    area.replaceText(from, now.length() - same, text.substring(from, text.length() - same));
                }
            }

            @Override
            public void changed() {
                if (help != null) {
                    told();
                }
                refreshState();
            }

            @Override
            public void text(int line) {
                setViewing(false);
                if (line > 0) {
                    Platform.runLater(() -> goToLine(line));
                }
            }

            @Override
            public void save() {
                FileEditor.this.save(false);
            }

            @Override
            public void show(Node card) {
                dialogLayer.getChildren().setAll(card);
                dialogLayer.setVisible(true);
            }

            @Override
            public void hide() {
                hideDialog();
            }

            @Override
            public void names(Consumer<java.util.List<String>> got) {
                if (browser == null) {
                    got.accept(known.keySet().stream().filter(one -> RemoteEntry.parentOf(one).equals(RemoteEntry.parentOf(path)))
                            .map(one -> RemoteEntry.folder(one).name()).toList());
                    return;
                }
                if (source != null) {
                    return;
                }
                worker.execute(() -> {
                    com.kubo.model.files.DirectoryListing its = browser.list(RemoteEntry.parentOf(path).orElse("/"));
                    java.util.List<String> names = its.entries().stream().map(RemoteEntry::name).toList();
                    Platform.runLater(() -> got.accept(names));
                });
            }

            @Override
            public void read(String other, Consumer<FileText> got) {
                if (browser == null) {
                    got.accept(known.get(other) == null ? FileText.failed(other, "") : new FileText(other, known.get(other), "1:1:1", false, "", ""));
                    return;
                }
                worker.execute(() -> {
                    FileText its = browser.read(other);
                    Platform.runLater(() -> got.accept(its));
                });
            }

            @Override
            public Runnable docker(String folder) {
                return source != null ? null : () -> {
                    if (browser != null) {
                        com.kubo.ui.containers.ContainersWindow.openStack(browser.connection(), browser.commands(), browser.root(), folder);
                    }
                };
            }

            @Override
            public void look(String command, Consumer<String> got) {
                if (browser == null) {
                    got.accept(known.getOrDefault("$", ""));
                    return;
                }
                worker.execute(() -> {
                    String said = browser.look(command);
                    Platform.runLater(() -> got.accept(said));
                });
            }

            @Override
            public void act(String command, Consumer<String> done) {
                if (browser == null) {
                    done.accept(null);
                    return;
                }
                worker.execute(() -> {
                    CommandEntry its = browser.confAction(command);
                    Platform.runLater(() -> done.accept(its.success() ? null : its.error().strip()));
                });
            }
        };
    }

    // Configuration files

    /** The workbench for a configuration file: colours, the margin's signs, the panel beside, proposals. Once. */
    private void startConf(com.kubo.conf.ConfKind kind, String text) {
        if (overlay == null) {
            confKind = kind;
            overlay = new ShellOverlay(area, TEXT_FONT, ConfLook.cutter(kind), ScriptLook.WORD);
            areaStack.getChildren().add(overlay);
            completion = new CompletionBox(this::takeProposal);
            popupLayer.getChildren().add(completion);
            confPanel = new ConfPanel(confHost(), browser, worker, path, kind);
            Framed.on(confPanel);
            textBody.getChildren().add(confPanel);
            panelToggle.setVisible(true);
            panelToggle.setManaged(true);
            // Narrow, the text keeps the room: the panel already draws the whole file.
            Runnable fit = () -> {
                boolean room = textBody.getWidth() - (confPanel.isVisible() ? ConfPanel.WIDTH : 0) > 860;
                minimapPane.setVisible(room);
                minimapPane.setManaged(room);
            };
            textBody.widthProperty().addListener((observable, before, now) -> fit.run());
            confPanel.visibleProperty().addListener((observable, before, now) -> fit.run());
            fit.run();
            area.focusedProperty().addListener((observable, before, now) -> {
                if (!now) {
                    completion.hide();
                }
            });
        }
        overlay.setText(text);
        readConf();
        if (browser != null) {
            confPanel.check();
        }
    }

    private ConfPanel.Host confHost() {
        return new ConfPanel.Host() {
            @Override
            public String text() {
                return area.getText();
            }

            @Override
            public int caret() {
                return area.getCaretPosition();
            }

            @Override
            public void goToLine(int line) {
                FileEditor.this.goToLine(line);
            }

            @Override
            public void replace(int from, int to, String text) {
                if (!area.isEditable()) {
                    return;
                }
                area.replaceText(Math.max(0, from), Math.min(area.getLength(), to), text);
                area.requestFocus();
            }

            @Override
            public boolean dirty() {
                return isDirty();
            }

            @Override
            public void save(Consumer<Boolean> then) {
                afterSave = () -> then.accept(true);
                afterSaveFailed = () -> then.accept(false);
                FileEditor.this.save(false);
                if (!saving) {
                    afterSave = null;
                    afterSaveFailed = null;
                    then.accept(false);
                }
            }

            @Override
            public String savedText() {
                return savedText;
            }

            @Override
            public void writeBack(String text, Consumer<Boolean> done) {
                FileEditor.this.writeBack(text, done);
            }

            @Override
            public void checked() {
                markConf();
            }

            @Override
            public boolean editable() {
                return area.isEditable();
            }

            @Override
            public void revealSecrets(boolean shown) {
                secretsShown = shown;
                hideSecrets();
            }
        };
    }

    /**
     * Writes a text over the file on the server, the text being edited left as it is: it shows unsaved again. Used
     * to put the previous version back when a program refuses the new one.
     */
    private void writeBack(String text, Consumer<Boolean> done) {
        if (browser == null || loaded == null || loaded.failed()) {
            done.accept(false);
            return;
        }
        saving = true;
        setStatus(t("putting the previous version back…"), "editor-status");
        refreshState();
        startAnimation();
        worker.execute(() -> {
            CommandEntry result = browser.write(path, text, loaded.crlf(), Optional.of(version));
            Platform.runLater(() -> {
                saving = false;
                if (result.success()) {
                    savedText = text;
                    version = FileCommands.parseVersion(result).orElse(version);
                    setStatus(t("previous version back {0}", CLOCK.format(Instant.now())), "editor-status-error");
                    analyzeChanges();
                } else {
                    setStatus(t("not put back: {0}", FileCommands.problem(result).lines().findFirst().orElse("")),
                            "editor-status-error");
                }
                refreshState();
                done.accept(result.success());
            });
        });
    }

    /** Reads the configuration file again, as it is now. */
    private void readConf() {
        if (confPanel == null) {
            return;
        }
        confReading = com.kubo.conf.ConfReading.read(confKind, path, area.getText());
        hideSecrets();
        confPanel.update(confReading);
        markConf();
        showLineReading();
    }

    /** The lines the reading and the server found wrong: underlined, and a bar in the margin. */
    private void markConf() {
        if (overlay == null || confReading == null) {
            return;
        }
        java.util.Map<Integer, Color> bars = new java.util.HashMap<>();
        java.util.List<ShellOverlay.Mark> marks = new java.util.ArrayList<>();
        for (com.kubo.conf.ConfReading.Finding finding : confReading.findings()) {
            if (finding.line() <= 0 || finding.kind() == com.kubo.conf.ConfReading.Kind.CRLF) {
                continue;
            }
            switch (finding.level()) {
                case RISK -> {
                    bars.put(finding.line(), com.kubo.ui.KuboCard.RED);
                    marks.add(new ShellOverlay.Mark(finding.line(), 0, com.kubo.ui.KuboCard.RED));
                }
                case WARN -> bars.putIfAbsent(finding.line(), com.kubo.ui.KuboCard.AMBER);
                case NOTE -> {
                }
            }
        }
        confPanel.liveMarks().forEach((line, colour) -> {
            if (colour.equals(com.kubo.ui.KuboCard.RED)) {
                bars.put(line, colour);
                marks.add(new ShellOverlay.Mark(line, 0, colour));
            } else {
                bars.putIfAbsent(line, colour);
            }
        });
        confBars = bars;
        overlay.setMarks(marks);
        drawGutter();
    }

    /** In the margin, a line's sign: what it opens or names, in its colour; a bar where something is wrong. */
    private void markConfLine(Brush gc, int line, double y) {
        com.kubo.conf.ConfReading.Sign sign = confReading.signs().get(line);
        if (sign != null && ConfLook.marked(sign)) {
            com.kubo.ui.Flow.sign(gc, ConfLook.glyph(sign), 6, y + (lineHeight - 10) / 2, 10, ConfLook.colour(sign));
        }
        Color bar = confBars.get(line);
        if (bar != null) {
            gc.setFill(bar);
            gc.fillRect(0, y + 2, 2, lineHeight - 4);
        }
    }

    /** Under the text, what the caret's line does: a door, a name, where it sends, what it reads. */
    private void showConfLine() {
        int line = lineOf(Math.min(area.getCaretPosition(), area.getLength())) + 1;
        com.kubo.conf.ConfReading.Say say = confReading.says().get(line);
        if (say == null) {
            return;
        }
        Label tag = com.kubo.ui.KuboCard.pill(ConfLook.word(say.sign()).toUpperCase(Locale.ROOT),
                ConfLook.colour(say.sign()));
        Label what = label(com.kubo.shell.ShellSecrets.mask(secretsShown ? say.detail()
                : confReading.masked(say.detail())), "editor-status");
        what.setMinWidth(0);
        what.setTextOverrun(javafx.scene.control.OverrunStyle.ELLIPSIS);
        lineReading.getChildren().addAll(tag, what);
    }

    /** Proposes the keys, sections and values that fit where the caret is. */
    private void proposeConf(boolean asked) {
        String text = area.getText();
        int caret = area.getCaretPosition();
        if (area.getSelection().getLength() > 0) {
            completion.hide();
            return;
        }
        com.kubo.conf.ConfWords.Ask ask = com.kubo.conf.ConfWords.at(confKind, text, caret);
        boolean shown = completion.showing();
        if (ask == null) {
            completion.hide();
            return;
        }
        boolean worth = ask.bracket() || (ask.key() ? ask.prefix().length() >= 2 : ask.prefix().length() >= 1);
        if (!asked && !shown && !(worth && typedOne)) {
            return;
        }
        java.util.List<com.kubo.shell.ShellCompletion.Item> items = com.kubo.conf.ConfWords.complete(confKind, text,
                caret);
        if (items.isEmpty() || !asked && items.size() == 1 && items.get(0).label().equals(ask.prefix())) {
            completion.hide();
            return;
        }
        javafx.geometry.Point2D at = popupLayer.sceneToLocal(overlay.localToScene(overlay.caretPoint()));
        completion.show(items, at.getX(), at.getY());
    }

    /** Puts a key, a section or a value in place of the word being typed; a key then proposes its values. */
    private void takeConfProposal(com.kubo.shell.ShellCompletion.Item item) {
        String text = area.getText();
        int caret = area.getCaretPosition();
        com.kubo.conf.ConfWords.Ask ask = com.kubo.conf.ConfWords.at(confKind, text, caret);
        if (ask == null) {
            return;
        }
        int lineStart = text.lastIndexOf('\n', Math.max(0, ask.from() - 1)) + 1;
        int k = lineStart;
        while (k < text.length() && (text.charAt(k) == ' ' || text.charAt(k) == '\t')) {
            k++;
        }
        String insert = com.kubo.shell.ShellCompletion.indented(item.insert(), text.substring(lineStart, k));
        String after = text.substring(caret);
        // What already follows is not written twice: the "]" of a section, the "=" of a key.
        boolean skip = insert.endsWith("]") && after.startsWith("]") || insert.endsWith("=") && after.startsWith("=");
        if (skip) {
            insert = insert.substring(0, insert.length() - 1);
        }
        int mark = insert.indexOf(com.kubo.shell.ShellCompletion.CARET);
        insert = insert.replace(String.valueOf(com.kubo.shell.ShellCompletion.CARET), "");
        area.replaceText(ask.from(), caret, insert);
        area.positionCaret(ask.from() + (mark >= 0 ? mark : insert.length() + (skip ? 1 : 0)));
        if (ask.key() && !ask.bracket() && !com.kubo.conf.ConfWords.values(confKind,
                item.label()).isEmpty()) {
            Platform.runLater(() -> propose(true));
        }
    }

    // Building blocks

    private HBox buildHeader() {
        showMode();
        Label title = label(name, "term-window");
        title.setMinWidth(Region.USE_PREF_SIZE);
        Label pathLabel = label(path, "mono-muted");

        findField.getStyleClass().add("find-field");
        findField.setPromptText(t("find  (ctrl+f)"));
        findField.setOnAction(event -> find(false));
        findField.textProperty().addListener((observable, previous, text) -> findField.getStyleClass().remove("find-missing"));

        reloadButton.getStyleClass().add("head-button");
        reloadButton.setOnAction(event -> reload());
        saveButton.getStyleClass().addAll("head-button", "head-button-main");
        saveButton.setOnAction(event -> save(false));
        com.kubo.ui.Tips.later(saveButton, "ctrl+s");

        editButton.getStyleClass().addAll("head-button", "head-button-main");
        editButton.setOnAction(event -> startEditing());
        panelToggle.getStyleClass().add("kfilter");
        panelToggle.setFocusTraversable(false);
        panelToggle.setSelected(true);
        panelToggle.setVisible(false);
        panelToggle.setManaged(false);
        gitToggle.getStyleClass().add("kfilter");
        gitToggle.setFocusTraversable(false);
        gitToggle.setVisible(false);
        gitToggle.setManaged(false);
        panelToggle.setOnAction(event -> {
            if (fileGit != null && fileGit.isVisible()) {
                benchWas = true;
                showGit(false);
                return;
            }
            Node side = panel != null ? panel : confPanel;
            if (side != null) {
                side.setVisible(panelToggle.isSelected());
                side.setManaged(panelToggle.isSelected());
            }
        });
        tools.setAlignment(Pos.CENTER_LEFT);
        tools.getChildren().addAll(panelToggle, gitToggle);
        if (source != null) {
            // Out of an archive, a file is read from its start or from its end, a few megabytes at most.
            for (javafx.scene.control.ToggleButton part : new javafx.scene.control.ToggleButton[]{startPart, endPart}) {
                part.getStyleClass().add("kfilter");
                part.setFocusTraversable(false);
                part.setToggleGroup(partGroup);
            }
            startPart.setSelected(true);
            startPart.setOnAction(event -> readPart(false));
            endPart.setOnAction(event -> readPart(true));
            HBox parts = new HBox(4, startPart, endPart);
            parts.setAlignment(Pos.CENTER_LEFT);
            tools.getChildren().add(parts);
        }
        if (format.orElse(null) != com.kubo.ui.StructuredView.Format.SQLITE) {
            for (javafx.scene.control.ToggleButton mode : new javafx.scene.control.ToggleButton[]{viewMode, textMode}) {
                mode.getStyleClass().add("kfilter");
                mode.setFocusTraversable(false);
                mode.setToggleGroup(modeGroup);
            }
            textMode.setSelected(true);
            viewMode.setOnAction(event -> setViewing(true));
            textMode.setOnAction(event -> setViewing(false));
            HBox modes = new HBox(4, viewMode, textMode);
            modes.setAlignment(Pos.CENTER_LEFT);
            modes.setVisible(format.isPresent());
            modes.setManaged(format.isPresent());
            tools.getChildren().add(modes);
        }
        tools.getChildren().add(findField);
        return new com.kubo.ui.HeadBar(new com.kubo.ui.ScreenSigns.Sign("file", com.kubo.ui.Glyph.Kind.FILE, com.kubo.ui.MapSigns.CYAN), title,
                pathLabel, reloadButton, editButton, saveButton);
    }

    private HBox buildInfoRow() {
        readOnlyBadge.getStyleClass().add("badge-alert");
        readOnlyBadge.setVisible(false);
        readOnlyBadge.setManaged(false);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox row = new HBox(8, sizeBadge, encodingBadge, endingBadge, readOnlyBadge, spacer, tools);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinHeight(40);
        row.setPadding(new Insets(4, 28, 4, 24));
        return row;
    }

    private HBox buildConflictBar() {
        Label text = label(t("changed on the server since opened"), "card-problem");
        text.setWrapText(true);
        HBox.setHgrow(text, Priority.ALWAYS);
        Button overwrite = danger(t("overwrite with mine"), () -> save(true));
        Button reload = new Button(t("reload theirs"));
        reload.getStyleClass().add("ghost-button");
        reload.setOnAction(event -> reload());
        HBox bar = new HBox(18, text, reload, overwrite);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.getStyleClass().add("conflict-bar");
        bar.setVisible(false);
        bar.setManaged(false);
        return bar;
    }

    private static Pane canvasPane(Canvas canvas, double width, Runnable redraw) {
        Pane pane = new Pane(canvas) {
            @Override
            protected void layoutChildren() {
                canvas.setWidth(getWidth());
                canvas.setHeight(getHeight());
                redraw.run();
            }
        };
        pane.setPrefWidth(width);
        pane.setMinWidth(width);
        return pane;
    }

    private static double hash(int value) {
        int mixed = value * 0x9E3779B1;
        mixed ^= mixed >>> 15;
        return (mixed & 0xffff) / 65535.0;
    }

    private static Button primary(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().addAll("primary-button", "compact-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Button danger(String text, Runnable action) {
        Button button = new Button(text);
        button.getStyleClass().add("danger-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private static Label badge(String text) {
        return label(text, "badge");
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.getStyleClass().add(styleClass);
        return label;
    }

    /**
     * For previews: the nodes whose layout must settle before a snapshot.
     */
    Node area() {
        return area;
    }

    /**
     * For previews: a script's workbench as it is once read and checked, on one of its tabs, the caret on a line.
     */
    void settleScript(com.kubo.shell.ScriptCheck.Result check, int tab, int caretLine) {
        if (overlay == null) {
            return;
        }
        readingPause.stop();
        readScript();
        panel.showCheck(check);
        panel.showTab(tab);
        area.positionCaret(lineStarts[Math.max(0, Math.min(lineStarts.length - 1, caretLine - 1))]);
        showLineReading();
        applyCss();
        layout();
        overlay.paintNow();
        drawGutter();
    }

    /**
     * For previews: a configuration file's workbench as it is once read and checked, on one of its tabs, the caret
     * on a line.
     */
    void settleConf(com.kubo.conf.ConfCheck.Result check, int tab, int caretLine) {
        if (confPanel == null) {
            return;
        }
        readingPause.stop();
        readConf();
        if (check != null) {
            confPanel.showCheck(check);
        }
        confPanel.showTab(tab);
        area.positionCaret(lineStarts[Math.max(0, Math.min(lineStarts.length - 1, caretLine - 1))]);
        showLineReading();
        applyCss();
        layout();
        overlay.paintNow();
        drawGutter();
    }

    /** For previews: the configuration workbench's panel. */
    ConfPanel confPanel() {
        return confPanel;
    }

    /** For previews: a folder's names, as if read from the server. */
    void knowFolder(String folder, java.util.List<RemoteEntry> entries) {
        folders.put(folder, entries);
    }

    /** For previews: the text of a file Kubo knows, the caret after some of its words. */
    void settlePage(String after) {
        area.positionCaret(area.getText().indexOf(after) + after.length());
        applyCss();
        layout();
        overlay.paintNow();
        told();
    }

    /** For previews: what the file is drawn as, null for one that is only a text. */
    FilePage drawn() {
        return page;
    }

    /** For previews: another file of the server, as if it could be read. */
    void knowFile(String other, String text) {
        known.put(other, text);
    }

    /** For previews: the workbench's panel. */
    ScriptPanel scriptPanel() {
        return panel;
    }

    /** For previews: the proposals as they show with the caret at this place. */
    void proposeAt(int caret) {
        area.positionCaret(caret);
        typedOne = true;
        propose(true, true);
        applyCss();
        layout();
        overlay.paintNow();
    }

    /** For previews: the colours painted now, rather than at the next pulse. */
    void paintScript() {
        if (overlay != null) {
            applyCss();
            layout();
            overlay.paintNow();
            drawGutter();
        }
    }
}
