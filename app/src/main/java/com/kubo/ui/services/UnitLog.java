package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.command.Attention;
import com.kubo.command.Pace;
import com.kubo.model.services.JournalEntry;
import com.kubo.model.services.ServiceUnit;
import com.kubo.services.JournalText;
import com.kubo.services.ServiceControl;
import com.kubo.services.ServiceJournal;
import com.kubo.services.ServiceReader;
import com.kubo.tasks.TaskWords;
import com.kubo.ui.Attentive;
import com.kubo.ui.CureBar;
import com.kubo.ui.LogCard;
import com.kubo.ui.LogList;
import com.kubo.ui.Parts;
import com.kubo.ui.Pulse;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.concurrent.ExecutorService;

/**
 * What a service wrote last in the journal, and the files systemd starts it with. From the first reading on, only what was
 * written since is asked for.
 */
final class UnitLog extends VBox {

    /** What it needs of the screen it is in. */
    interface Hands {

        /** Whether this account may read as root what is closed to it. */
        boolean may();

        /** Whether root is on: everything is read that way then. */
        boolean rootOn();

        void withRoot(Runnable action);

        void say(boolean good, String words);

        void show(Region card);

        void hide();

        /** What it wrote was read, which may tell why it does not run. */
        void read();
    }

    private static final int LINES = 200;

    private final Region host;
    private final ServiceReader reader;
    private final ServiceControl control;
    private final ExecutorService worker;
    private final Hands hands;

    private final LogList list;
    private final VBox fileLines = new VBox(1);
    private final ScrollPane fileScroll = Parts.scroll(fileLines);
    /** What keeps the lines from being all there is: a closed journal, no answer, older files not looked at. */
    private final CureBar bar = new CureBar();
    private final Label empty = new Label();
    private final Pulse pulse = new Pulse();
    private final Button journalTab = ServicesScope.action(t("journal"), event -> showFile(false));
    private final Button fileTab = ServicesScope.action(t("service file"), event -> showFile(true));
    private final Button editButton = ServicesScope.action(t("edit"), null);
    private final Button settingsButton = ServicesScope.action(t("settings"), null);
    private final Button troubleButton = ServicesScope.action(t("errors"), event -> toggleTrouble());
    private final Button followButton = ServicesScope.action(t("follow"), event -> toggleFollow());
    private final Button largeButton = ServicesScope.action(t("enlarge"), event -> enlarge());
    private final Timeline followPoll = new Timeline(new KeyFrame(Duration.seconds(4), event -> {
        if (this.following && !this.showingFile && Attention.holds(ServicesScope.ATTENTION) && this.pace.rested()) {
            readJournal();
        }
    }));
    private final Pace pace = Attentive.pace(this);

    private ServiceUnit unit;
    private String file;
    private LogCard large;
    private boolean onlyTrouble;
    private boolean showingFile;
    /** The journal as it was last read, and whether part of it was closed to this account. */
    private List<JournalEntry> entries = List.of();
    private boolean shut;
    /** False until it answered: not read is not empty. */
    private boolean read;
    private int wantedLines = LINES;
    private JournalText held;
    private boolean heldAsRoot;
    private int heldLines;
    /** Older lines were asked for, beyond those the server gives at once. */
    private boolean further;
    /** Why the last reading got no answer; null when it got one. */
    private String lost;
    private boolean following;
    private boolean reading;
    /** Asked for while a reading was under way. */
    private boolean again;
    /** Somebody asked for it to be read as root, which it then is until root is turned off. */
    private boolean asRoot;
    private boolean closed;

    /** @param host what the journal is shown over when it is enlarged */
    UnitLog(Region host, ServiceReader reader, ServiceControl control, ExecutorService worker, Hands hands) {
        super(8);
        this.host = host;
        this.reader = reader;
        this.control = control;
        this.worker = worker;
        this.hands = hands;
        list = new LogList(count -> hands.say(true, count == 1 ? t("1 line copied") : t("{0} lines copied", count)));
        empty.getStyleClass().add("home-muted");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox tabs = new HBox(16, journalTab, fileTab, gap, editButton, settingsButton, troubleButton, followButton, largeButton);
        tabs.setAlignment(Pos.CENTER_LEFT);
        StackPane lines = new StackPane(list, fileScroll, empty);
        StackPane.setAlignment(empty, Pos.TOP_LEFT);
        lines.setMinHeight(0);
        VBox.setVgrow(lines, Priority.ALWAYS);
        pulse.setRunning(false);
        Parts.show(pulse, false);
        Parts.show(empty, false);
        getChildren().setAll(tabs, bar, pulse, lines);
        setMinHeight(0);
        followPoll.setCycleCount(Timeline.INDEFINITE);
        paint();
    }

    void start() {
        followPoll.play();
    }

    void stop() {
        closed = true;
        followPoll.stop();
    }

    /** Root was turned on or off: what was closed may be open, and the other way round. */
    void rootChanged() {
        asRoot = false;
        readJournal();
    }

    /**
     * What changes how systemd starts it: its own file when it was written here, and the settings Kubo keeps beside it.
     *
     * @param edit null for one whose file belongs to a package
     */
    void setChanges(Runnable edit, Runnable settings, boolean hasSettings) {
        editButton.setOnAction(edit == null ? null : event -> edit.run());
        editButton.setUserData(edit);
        settingsButton.setOnAction(settings == null ? null : event -> settings.run());
        settingsButton.setUserData(settings);
        Parts.lit(settingsButton, hasSettings);
        paint();
    }

    /** Another service: what was there goes before the next one answers. The same one is only what it is now. */
    void show(ServiceUnit chosen) {
        boolean other = unit == null || chosen == null || !unit.name().equals(chosen.name());
        unit = chosen;
        if (!other) {
            return;
        }
        entries = List.of();
        shut = false;
        read = false;
        lost = null;
        held = null;
        further = false;
        wantedLines = LINES;
        onlyTrouble = false;
        file = null;
        list.setOnlyTrouble(false);
        list.show(chosen == null ? "" : chosen.shortName(), List.of());
        fileLines.getChildren().clear();
        bar.clear();
        drawFile();
        paint();
        drawEmpty();
        readJournal();
    }

    /** Its files as systemd reads them; null while they are not read. */
    void file(String text) {
        file = text;
        drawFile();
    }

    /** What it said last, in its own words: what may tell why it does not run. */
    List<String> written() {
        return entries.stream().map(JournalEntry::message).toList();
    }

    void showFile(boolean wanted) {
        showingFile = wanted;
        paint();
        drawBar();
        drawFile();
        drawEmpty();
    }

    private void toggleFollow() {
        following = !following;
        paint();
        if (following && !showingFile) {
            readJournal();
        }
    }

    private void toggleTrouble() {
        onlyTrouble = !onlyTrouble;
        list.setOnlyTrouble(onlyTrouble);
        paint();
        drawEmpty();
    }

    private void paint() {
        Parts.lit(journalTab, !showingFile);
        Parts.lit(fileTab, showingFile);
        Parts.lit(followButton, following);
        Parts.lit(troubleButton, onlyTrouble);
        followButton.setText(following ? t("following") : t("follow"));
        long troubles = list.troubles();
        troubleButton.setText(troubles == 0 ? t("errors") : t("errors {0}", troubles));
        Parts.show(editButton, showingFile && editButton.getUserData() != null);
        Parts.show(settingsButton, showingFile && settingsButton.getUserData() != null);
        Parts.show(troubleButton, !showingFile && (troubles > 0 || onlyTrouble));
        Parts.show(followButton, !showingFile);
        Parts.show(largeButton, !showingFile);
        Parts.show(list, !showingFile);
        Parts.show(fileScroll, showingFile);
    }

    /** What is said in place of lines, when there are none. */
    private void drawEmpty() {
        boolean none = !showingFile && read && list.getItems().isEmpty();
        empty.setText(onlyTrouble && list.size() > 0 ? t("no error") : shut ? "" : unreadBefore() != null ? t("nothing since")
                : t("nothing written"));
        Parts.show(empty, none && unit != null);
    }

    /** Above the lines, what keeps them from being all there is, and what to do about it. */
    private void drawBar() {
        String before = unreadBefore();
        if (showingFile) {
            bar.clear();
        } else if (lost != null) {
            bar.unread(lost, this::readJournal);
        } else if (shut) {
            bar.say(hands.may() ? t("needs root") : t("needs root or the adm group"), hands.may() ? t("read as root") : null,
                    this::readAsRoot);
        } else if (before != null) {
            bar.say(t("not read before {0}", before), t("read further back"), this::readFurther);
        } else {
            bar.clear();
        }
    }

    /** From the top: comments quiet, the names of the sections marked. */
    private void drawFile() {
        fileLines.getChildren().clear();
        if (!showingFile || unit == null) {
            return;
        }
        if (file == null) {
            fileLines.getChildren().add(Pulse.waiting(t("reading its service file")));
            return;
        }
        if (file.isBlank()) {
            fileLines.getChildren().add(Parts.muted(t("no file")));
            return;
        }
        for (String row : file.split("\\R", -1)) {
            String trimmed = row.strip();
            Label line = new Label(row.isEmpty() ? " " : row);
            line.getStyleClass().add(trimmed.startsWith("#") || trimmed.startsWith(";") ? "journal-detail" : trimmed
                    .startsWith("[") ? "fetch-key" : "journal-command");
            line.setMinWidth(0);
            line.setWrapText(true);
            line.setMinHeight(Region.USE_PREF_SIZE);
            fileLines.getChildren().add(line);
        }
        Platform.runLater(() -> fileScroll.setVvalue(0));
    }

    // The journal over the whole screen

    void enlarge() {
        if (unit == null) {
            return;
        }
        if (showingFile) {
            showFile(false);
        }
        LogCard card = new LogCard(host, t("journal"), unit.shortName(), hands::hide, new LogCard.Hands() {
            @Override
            public void follow(boolean on) {
                if (following != on) {
                    toggleFollow();
                    showLarge();
                }
            }

            @Override
            public void readAsRoot() {
                UnitLog.this.readAsRoot();
            }

            @Override
            public void lines(int count) {
                wantedLines = count;
                readJournal();
            }

            @Override
            public void further() {
                readFurther();
            }
        });
        hands.show(card);
        large = card;
        if (read || lost != null) {
            showLarge();
        } else {
            card.reading();
        }
    }

    /** The card was closed. */
    void reduced() {
        large = null;
    }

    private void showLarge() {
        if (large == null || unit == null) {
            return;
        }
        if (read) {
            large.show(unit.shortName(), entries, shut, hands.may(), following, wantedLines, unreadBefore());
        }
        if (lost != null) {
            large.unread(lost);
        }
    }

    // Reading

    /** The moment before which the journal was not looked at, in words; null when nothing was left out. */
    private String unreadBefore() {
        OffsetDateTime before = held == null ? null : held.unreadBefore();
        return before == null ? null : TaskWords.moment(before.toInstant(), held.readAt().toInstant(), before.getOffset());
    }

    private void readFurther() {
        further = true;
        readJournal();
    }

    private void readAsRoot() {
        hands.withRoot(() -> {
            asRoot = true;
            readJournal();
        });
    }

    void readJournal() {
        if (unit == null || reader == null || closed || worker.isShutdown()) {
            return;
        }
        if (reading) {
            again = true;
            return;
        }
        String name = unit.name();
        int count = wantedLines;
        boolean root = (asRoot || hands.rootOn()) && hands.may() && !control.needsPassword();
        JournalText known = heldAsRoot == root && heldLines == count ? held : null;
        boolean older = further && known != null;
        further = false;
        boolean quiet = following && !entries.isEmpty() && !older && lost == null;
        if (!quiet) {
            pulse.setText(older ? t("reading further back") : t("reading its journal"));
            pulse.setRunning(true);
            Parts.show(pulse, !showingFile);
            Parts.show(empty, false);
            bar.clear();
        }
        reading = true;
        pace.begins();
        worker.execute(() -> {
            JournalText text = null;
            String trouble = null;
            try {
                ServiceJournal journal = root ? control.journal() : reader.journal();
                text = known == null ? journal.last(name, count) : older ? journal.further(name, count, known)
                        : journal.newer(name, count, known);
            } catch (RuntimeException e) {
                trouble = ServicesScope.reason(e);
            }
            JournalText answer = text;
            String why = trouble;
            Platform.runLater(() -> {
                reading = false;
                pace.ends();
                pulse.setRunning(false);
                Parts.show(pulse, false);
                boolean asked = again;
                again = false;
                if (closed || unit == null) {
                    return;
                }
                if (!unit.name().equals(name)) {
                    readJournal();
                    return;
                }
                if (answer != null) {
                    held = answer;
                    heldAsRoot = root;
                    heldLines = count;
                }
                fill(answer, why);
                if (count != wantedLines || further || asked) {
                    readJournal();
                }
            });
        });
    }

    /**
     * The newest line at the bottom, where a terminal puts it.
     *
     * <p>journalctl run by an account outside the adm and systemd-journal groups shows only that account's own lines: the
     * screen says so, and offers to read it as root.
     *
     * @param text null when the server did not answer, for the reason given: what was shown before stays
     */
    private void fill(JournalText text, String why) {
        lost = why;
        if (text != null) {
            read = true;
            JournalEntry.Read lines = JournalEntry.read(text.text());
            entries = lines.entries();
            shut = lines.closed();
            list.show(unit.shortName(), entries);
        }
        drawBar();
        paint();
        drawEmpty();
        showLarge();
        hands.read();
    }

    /** Only for the previews: what was read, without a server. "!" and why, when it did not answer. */
    void fillForPreview(String text) {
        if (text.startsWith("!")) {
            fill(null, text.substring(1));
            return;
        }
        held = JournalText.read(text.startsWith("@@") ? text : "@@plain\n" + text + "\n@@code 0\n@@end");
        fill(held, null);
    }
}
