package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.FileCommands;
import com.kubo.files.FolderSize;
import com.kubo.i18n.Words;
import com.kubo.model.files.Account;
import com.kubo.model.files.PermissionMode;
import com.kubo.model.files.Place;
import com.kubo.model.files.PlaceBook;
import com.kubo.model.files.RemoteEntry;
import com.kubo.model.media.MediaKind;
import com.kubo.ui.Flow;
import com.kubo.ui.FolderSign;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.canvas.Canvas;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;
import javafx.util.Duration;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;

/**
 * The right tile of the file manager: what the picked entry is, what it is for on this server, what the account may do
 * with it, and what is in it. Several entries picked together are told and acted on as one.
 *
 * <p>Counting a folder reads the server's disk: the folders only passed through are not counted, one is counted at a
 * time, and it is left as soon as another one is picked.
 */
final class DetailsPanel extends VBox {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy  HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());
    private static final Font NAME = Font.font("Consolas", FontWeight.BOLD, 15);
    private static final Font KEY_FONT = Font.font("Consolas", 12);

    /** How long a folder stays picked before it is counted. */
    private static final Duration PICKED = Duration.millis(700);
    /** Names given of several entries picked. */
    private static final int NAMED = 9;

    private final FilesView view;
    private final ExecutorService worker;
    private final BranchCanvas canvas;

    private final HBox head = new HBox(9);
    private final Label where = new Label();
    private final VBox uses = new VBox(3);
    private final VBox facts = new VBox(6);
    private final FlowPane actions = new FlowPane(4, 5);
    private final Glimpse glimpse;

    private final Label sizeValue = value("–");
    /** Counts a folder that was too long to count in passing. */
    private final Button countIt = KuboCard.smallQuiet(t("count it"), this::count);

    private final Map<String, FolderSize> measured = new HashMap<>();
    /** The one folder being counted, and what counts it once it stayed picked long enough. */
    private String measuring;
    private Future<?> counting;
    private final PauseTransition picked = new PauseTransition(PICKED);
    private RemoteEntry shown;
    private List<RemoteEntry> together = List.of();

    DetailsPanel(FilesView view, ExecutorService worker, BranchCanvas canvas) {
        this.view = view;
        this.worker = worker;
        this.canvas = canvas;
        head.setAlignment(Pos.CENTER_LEFT);
        where.getStyleClass().add("home-muted");
        where.setWrapText(true);
        where.setMnemonicParsing(false);
        where.setMinHeight(Region.USE_PREF_SIZE);
        for (Region part : new Region[]{head, uses, facts, actions}) {
            part.setMinHeight(Region.USE_PREF_SIZE);
        }
        glimpse = new Glimpse(view, worker);
        VBox.setVgrow(glimpse, Priority.ALWAYS);
        getChildren().addAll(new VBox(5, head, where), uses, facts, actions, glimpse);
        setSpacing(12);
        setMinWidth(0);
        setMinHeight(0);
        empty();
    }

    /** The parts filled again by hand, for the pictures of the preview. */
    Glimpse glimpse() {
        return glimpse;
    }

    /**
     * A message instead of an entry, such as while the home folder is being found.
     */
    void status(String title, String detail) {
        empty();
        name(title, "", null, null);
        where.setText(detail == null ? "" : Parts.lower(detail));
        Parts.show(where, !where.getText().isEmpty());
    }

    private void empty() {
        shown = null;
        together = List.of();
        head.getChildren().clear();
        where.setText("");
        for (javafx.scene.layout.Pane part : new javafx.scene.layout.Pane[]{uses, facts, actions}) {
            part.getChildren().clear();
            Parts.show(part, false);
        }
        glimpse.clear();
    }

    /** What is known of the folders changed, or what the account may do: told again as it is now. */
    void again() {
        if (together.size() > 1) {
            showTogether(together);
        } else if (shown != null) {
            show(shown);
        }
    }

    // One entry

    void show(RemoteEntry entry) {
        if (!entry.path().equals(measuring)) {
            stopMeasuring();
        }
        boolean same = shown != null && shown.path().equals(entry.path());
        shown = entry;
        together = List.of();
        Archives archives = view.archives();
        boolean inside = archives.inside(entry.path());
        boolean opens = entry.isDirectory() || archives.opens(entry);
        String whole = ActionCard.displayName(entry);
        int ending = Math.min(RowWords.ending(entry), whole.length());
        name(whole.substring(0, ending), whole.substring(ending), entry, opens ? entry.isDirectory()
                ? FolderSign.State.CLOSED : FolderSign.State.PACKED : null);
        RemoteEntry holder = inside ? archives.knownHolder(entry.path()) : null;
        where.setText(holder == null ? entry.path() : t("in {0}", holder.name()));
        Parts.show(where, true);

        uses.getChildren().setAll(inside ? List.of() : used(entry));
        Parts.show(uses, !uses.getChildren().isEmpty());
        facts.getChildren().setAll(facts(entry, inside));
        Parts.show(facts, true);
        actions.getChildren().setAll(actions(entry, inside));
        Parts.show(actions, true);

        size(entry, inside);
        if (!same) {
            glimpse.clear();
        }
        if (!inside && !entry.isDirectory() && mayRead(entry)) {
            glimpse.of(entry);
        }
    }

    private void name(String stem, String ending, RemoteEntry entry, FolderSign.State sign) {
        head.getChildren().clear();
        Color colour = entry == null ? BranchStyle.TEXT
                : entry.isDirectory() && !entry.readable() ? BranchStyle.ALERT : BranchStyle.color(entry);
        if (sign != null) {
            Canvas drawn = new Canvas(FolderSign.WIDE * 1.3 + 4, FolderSign.TALL * 1.3 + 4);
            Worn.still(drawn, gc -> FolderSign.draw(gc, 1, drawn.getHeight() / 2, 1.3, colour, BranchStyle.BACKGROUND, sign, 1));
            head.getChildren().add(drawn);
        }
        TextFlow flow = new TextFlow(written(stem, BranchStyle.TEXT), written(ending, colour));
        flow.setMinWidth(0);
        HBox.setHgrow(flow, Priority.ALWAYS);
        head.getChildren().add(flow);
    }

    private static Text written(String text, Color colour) {
        Text part = new Text(text);
        part.setFont(NAME);
        Worn.style(part, "-fx-font-family: \"" + NAME.getFamily() + "\"; -fx-font-size: 15px; -fx-font-weight: bold; -fx-fill: " + KuboCard.hex(colour) + ";");
        return part;
    }

    /** What the entry is for, each with its way there: what uses it, what uses something in it, what holds it. */
    private List<Node> used(RemoteEntry entry) {
        List<Node> rows = new ArrayList<>();
        PlaceBook book = view.places();
        for (Place place : book.at(entry.path())) {
            rows.add(use(place, PlaceWords.kind(place), entry));
        }
        if (rows.isEmpty()) {
            book.around(entry.path()).ifPresent(place -> rows.add(use(place, t("part of"), entry)));
        }
        List<Place> under = entry.isDirectory() ? book.under(entry.path()) : List.of();
        if (!under.isEmpty() && !entry.path().equals("/")) {
            under.stream().filter(place -> place.state() == Place.State.FAILED).limit(3)
                    .forEach(place -> rows.add(use(place, PlaceWords.kind(place), entry)));
            rows.add(row(t("holds"), PlaceWords.inside(under), "", BranchStyle.LOCAL,
                    () -> view.showGoTo(entry.path() + "/")));
        }
        String changed = view.clones() == null ? "" : view.clones().changed(entry);
        if (!changed.isEmpty()) {
            PlaceWords.Use how = view.clones().of(entry);
            rows.add(row("git", how.words(), "", how.colour(), () -> view.clones().open(changed)));
        }
        Optional<String> repository = entry.isDirectory() && view.hasGitHub() ? view.repositoryOf(entry)
                : Optional.empty();
        repository.ifPresent(path -> rows.add(row("git", t("a repository"), "", BranchStyle.LOCAL,
                () -> view.openRepository(path))));
        if (entry.isDirectory() && view.looksAtCompose() && view.composed(entry)
                && book.at(entry.path()).stream().noneMatch(place -> place.kind() == Place.Kind.COMPOSE)) {
            rows.add(row("docker", t("a compose project"), "", BranchStyle.LOCAL, () -> view.openCompose(entry.path())));
        }
        return rows;
    }

    private Node use(Place place, String key, RemoteEntry entry) {
        boolean around = !place.path().equals(entry.path()) && !place.path().startsWith(entry.path() + "/");
        String name = around ? PlaceWords.said(place) : place.name().isEmpty() ? t("site") : place.name();
        String state = around ? "" : place.kind() == Place.Kind.SITE ? "" : PlaceWords.state(place);
        return row(key, name, state, PlaceWords.colour(place), () -> {
            if (place.kind() == Place.Kind.COMPOSE && view.looksAtCompose()) {
                view.openCompose(place.path());
            } else {
                view.openScreen(PlaceWords.screen(place));
            }
        });
    }

    /** A thing that has its own screen: its kind, its name, how it stands; a click goes there. */
    private static Node row(String key, String name, String state, Color colour, Runnable open) {
        Label value = value(name);
        value.getStyleClass().setAll("label", "kmenu-name");
        value.setWrapText(true);
        Worn.style(value, "-fx-font-size: 12px;");
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        Label said = new Label(state);
        said.getStyleClass().add("ktile-line");
        said.setMinWidth(Region.USE_PREF_SIZE);
        Worn.style(said, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        Label cursor = new Label("›");
        cursor.getStyleClass().add("ktile-line");
        cursor.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = Parts.row(key(key), value, said, cursor);
        row.setSpacing(10);
        // Lit wider than its words, which stay in line with the facts under them.
        Worn.style(row, "-fx-padding: 2 6 2 6;");
        VBox.setMargin(row, new javafx.geometry.Insets(0, -6, 0, -6));
        row.setOnMouseClicked(event -> open.run());
        return row;
    }

    private List<Node> facts(RemoteEntry entry, boolean inside) {
        List<Node> rows = new ArrayList<>();
        HBox size = fact(t("size"), sizeValue);
        size.getChildren().add(countIt);
        late(false);
        rows.add(size);
        if (entry.isDirectory() && !inside) {
            rows.add(fact(t("entries"), value(!entry.readable() ? t("no access")
                    : entry.childCount() >= 0 ? Format.count(entry.childCount()) : "–")));
        }
        view.archives().at(entry.path()).ifPresent(index -> rows.add(fact(t("holds"), value(archive(index)))));
        if (!entry.linkTarget().isEmpty()) {
            rows.add(fact(t("points to"), value(entry.linkTarget())));
        }
        rows.add(fact(t("changed"), value(entry.modified().equals(Instant.EPOCH) ? "–"
                : (Words.french() ? DATE.withLocale(Locale.FRANCE) : DATE).format(entry.modified()))));
        if (!entry.permissions().isEmpty()) {
            Optional<PermissionMode> mode = PermissionMode.parseSymbolic(entry.permissions());
            rows.add(fact(t("mode"), value((mode.isPresent() ? mode.get().octal() + "  " : "") + entry.permissions())));
        }
        if (!entry.owner().isEmpty()) {
            rows.add(fact(t("owner"), value(entry.owner() + " : " + entry.group())));
        }
        String access = inside ? "" : ActionCard.accessText(view.account(), entry, view.elevated());
        if (!access.isEmpty()) {
            rows.add(fact(t("rights"), value(access)));
        }
        return rows;
    }

    private static String archive(ArchiveIndex index) {
        return t("{0} files", Format.count(index.files())) + "  ·  "
                + (index.sizesKnown() ? Format.bytes(index.bytes()) : "?");
    }

    /** What is done most with an entry of this kind, and the card for the rest. */
    private List<Node> actions(RemoteEntry entry, boolean inside) {
        List<Node> buttons = new ArrayList<>();
        boolean reads = mayRead(entry);
        if (inside) {
            if (!entry.isDirectory()) {
                buttons.add(button(t("open"), () -> view.activate(entry)));
            }
        } else if (entry.type() == RemoteEntry.Type.FILE || entry.type() == RemoteEntry.Type.LINK) {
            Optional<MediaKind> shows = MediaKind.playable(entry.name());
            boolean archive = view.archives().opens(entry);
            if (archive && reads) {
                buttons.add(button(t("explore"), () -> view.openFolder(entry)));
            } else if (reads && (shows.isPresent() || entry.sizeBytes() <= FileCommands.MAX_READ_BYTES)) {
                buttons.add(button(shows.isEmpty() ? t("open") : shows.get() == MediaKind.IMAGE ? t("view") : t("play"),
                        () -> view.activate(entry)));
            }
            if (reads && !archive && shows.isEmpty() && mayWrite(entry)
                    && entry.sizeBytes() <= FileCommands.MAX_EDIT_BYTES) {
                buttons.add(button(t("edit"), () -> view.edit(entry)));
            }
        }
        if (!inside && reads && entry.type() != RemoteEntry.Type.OTHER && !entry.path().equals("/")) {
            buttons.add(button(t("download"), () -> view.cardFor(entry.path(), card -> card.showDownload(entry))));
        }
        buttons.add(button(t("properties"), () -> view.showProperties(entry)));
        if (!entry.path().equals("/")) {
            buttons.add(button(t("more…"), () -> view.cardFor(entry.path(), card -> { })));
        }
        return buttons;
    }

    private boolean mayRead(RemoteEntry entry) {
        Account account = view.account();
        return entry.readable() && (account == null || view.elevated() || entry.permissions().isEmpty()
                || account.canRead(entry)) || view.elevated();
    }

    private boolean mayWrite(RemoteEntry entry) {
        Account account = view.account();
        return account == null || view.elevated() || account.canWrite(entry);
    }

    private static Button button(String words, Runnable action) {
        Button button = KuboCard.smallQuiet(words, action);
        Worn.style(button, "-fx-padding: 3 7 3 7;");
        return button;
    }

    // Several entries

    /** Entries picked together: how many, what they weigh, and what is done to them at once. */
    void showTogether(List<RemoteEntry> entries) {
        stopMeasuring();
        canvas.setMeasuring(null);
        glimpse.clear();
        shown = null;
        together = List.copyOf(entries);
        name(t("{0} picked", Format.count(entries.size())), "", null, null);
        where.setText(RemoteEntry.parentOf(entries.get(0).path()).orElse("/"));
        Parts.show(where, true);

        VBox names = new VBox(3);
        for (RemoteEntry entry : entries.subList(0, Math.min(NAMED, entries.size()))) {
            names.getChildren().add(EntryName.of(entry, 11.5));
        }
        if (entries.size() > NAMED) {
            names.getChildren().add(KuboCard.line(t("and {0} more", Format.count(entries.size() - NAMED))));
        }
        uses.getChildren().setAll(names);
        Parts.show(uses, true);

        long bytes = 0;
        int unknown = 0;
        for (RemoteEntry entry : entries) {
            long one = entry.isDirectory() ? canvas.weightOf(entry.path()).orElseGet(() ->
                    measured.containsKey(entry.path()) ? measured.get(entry.path()).bytes() : -1L) : entry.sizeBytes();
            if (one < 0) {
                unknown++;
            } else {
                bytes += one;
            }
        }
        facts.getChildren().setAll(fact(t("size"), value(unknown == entries.size() ? t("not counted")
                : Format.bytes(bytes))));
        if (unknown > 0 && unknown < entries.size()) {
            facts.getChildren().add(fact(t("not counted"), value(unknown == 1 ? t("1 folder")
                    : t("{0} folders", unknown))));
        }
        Parts.show(facts, true);
        actions.getChildren().setAll(
                button(t("download"), () -> view.cardForTogether(ActionCard::showDownloadAll)),
                button(t("copy to…"), () -> view.transfer(together, false)),
                button(t("move to…"), () -> view.transfer(together, true)),
                button(t("archive…"), () -> view.cardForTogether(ActionCard::showPackAll)),
                button(t("delete"), () -> view.cardForTogether(ActionCard::showDelete)),
                button(t("more…"), () -> view.cardForTogether(card -> { })));
        Parts.show(actions, true);
    }

    /**
     * An entry is gone: its details are cleared if they were shown.
     */
    void forget(String path) {
        boolean gone = shown != null && (shown.path().equals(path) || shown.path().startsWith(path + "/"))
                || together.stream().anyMatch(entry -> entry.path().equals(path));
        if (gone) {
            stopMeasuring();
            empty();
        }
    }

    /**
     * Something changed on the server: folder sizes measured before may be wrong now.
     */
    void clearMeasurements() {
        measured.clear();
        glimpse.forget();
    }

    // Weighing

    private void size(RemoteEntry entry, boolean inside) {
        if (inside) {
            // Read from the archive: its sizes are what it says, a folder's the sum of what is under it.
            sizeValue.setText(view.archives().locate(entry.path()).map(found -> entry.isDirectory()
                    ? Format.bytes(found.index().bytesUnder(found.member().path()))
                    : found.member().sizeKnown() ? Format.bytes(found.member().size()) : "?").orElse("–"));
            canvas.setMeasuring(null);
            return;
        }
        if (!entry.isDirectory()) {
            sizeValue.setText(Format.bytes(entry.sizeBytes()));
        } else if (measured.containsKey(entry.path())) {
            weighs(entry, measured.get(entry.path()));
        } else if ((entry.readable() || view.elevated()) && view.browser() != null) {
            measure(entry);
        } else {
            sizeValue.setText("–");
        }
        canvas.setMeasuring(measuring);
    }

    private void measure(RemoteEntry folder) {
        String path = folder.path();
        sizeValue.setText(t("measuring…"));
        if (path.equals(measuring)) {
            return;
        }
        measuring = path;
        canvas.setMeasuring(path);
        picked.setOnFinished(event -> counting = worker.submit(() -> {
            CommandEntry read = view.browser().weigh(path);
            Platform.runLater(() -> weighed(folder, read));
        }));
        picked.playFromStart();
    }

    private void weighed(RemoteEntry folder, CommandEntry read) {
        if (!folder.path().equals(measuring)) {
            // Left for another folder meanwhile.
            return;
        }
        stopMeasuring();
        canvas.setMeasuring(null);
        if (!read.ran()) {
            sizeValue.setText(t("not read"));
            com.kubo.ui.Missed.in(sizeValue, () -> {
                if (shown != null && folder.path().equals(shown.path())) {
                    measure(folder);
                }
            });
            return;
        }
        FolderSize size = FolderSize.parse(folder.path(), read.output());
        if (!size.late()) {
            measured.put(folder.path(), size);
        }
        weighs(folder, size);
    }

    /** Nobody waits for the folder being counted any more: the server stops reading it. */
    private void stopMeasuring() {
        measuring = null;
        picked.stop();
        if (counting != null) {
            counting.cancel(true);
            counting = null;
        }
    }

    /** What a folder weighs is known, and with it what in it weighs the most; package-private for the preview. */
    void weighs(RemoteEntry folder, FolderSize size) {
        sizeValue.setText(words(size));
        late(size.late());
        if (!size.late() && size.bytes() > 0) {
            glimpse.weights(folder, size.bytes(), size.largest(), view::goTo);
        }
    }

    private void count() {
        if (shown != null) {
            RemoteEntry folder = shown;
            view.cardFor(folder.path(), card -> card.showCounted(folder));
        }
    }

    private void late(boolean late) {
        Parts.show(countIt, late);
    }

    /** What a folder weighs, saying what is not in the figure. */
    static String words(FolderSize size) {
        if (size.nowhere()) {
            return t("not on a disk");
        }
        if (size.late()) {
            return t("too long to count");
        }
        if (size.bytes() < 0) {
            return t("not readable");
        }
        if (size.whole()) {
            return t("{0} of {1}", Format.bytes(size.bytes()), Format.bytes(size.of()));
        }
        String bytes = size.closed() > 0 ? t("over {0}", Format.bytes(size.bytes())) : Format.bytes(size.bytes());
        return size.mounted() > 0 ? bytes + "  " + t("on this disk") : bytes;
    }

    // Rows

    private static Label key(String text) {
        Label name = new Label(text);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(keyWidth());
        return name;
    }

    /** As wide as the longest name of a fact in the language spoken: the values stay in one column. */
    private static double keyWidth() {
        double widest = 72;
        for (String name : List.of(t("mode"), t("owner"), t("points to"), t("changed"), t("part of"),
                t("container"), t("not counted"))) {
            widest = Math.max(widest, Math.ceil(Flow.width(name, KEY_FONT)));
        }
        return widest;
    }

    private static HBox fact(String key, Label value) {
        value.setMinWidth(0);
        value.setWrapText(true);
        value.setMinHeight(Region.USE_PREF_SIZE);
        value.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(value, Priority.ALWAYS);
        HBox row = new HBox(10, key(key), value);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static Label value(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("fetch-value");
        label.setMnemonicParsing(false);
        return label;
    }
}
