package com.kubo.ui.network;

import com.kubo.model.network.BlockedAddress;
import com.kubo.model.network.WhoisSummary;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.ListSelect;
import com.kubo.ui.Stat;
import com.kubo.ui.Tile;
import com.kubo.ui.look.Worn;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Every address this server has shut out, one row each rather than a count.
 *
 * <p>Two hundred addresses banned once each is a machine doing its job; five banned eleven times each is somebody
 * who has decided to get in, and the two look the same as a number. So the rows are sorted by who keeps coming
 * back, with a bar for how often, and the counts on top choose which rows show. The address picked is on the
 * right with who owns it and the one thing to do about it.
 */
final class BlockedScreen extends VBox {

    /** How the screen reaches the server. */
    interface Hands {

        /** Looks up who owns an address, if the server has whois. */
        void whois(String address, Consumer<WhoisSummary> done);

        /** Lets one address go, everywhere it is held. */
        void release(BlockedAddress blocked, Consumer<String> done);

        /** Writes the journal to a file the operator chooses. */
        void export(List<BlockedAddress> blocked, BiConsumer<Boolean, String> done);

        void back();

        void reread();
    }

    private enum Only { ALL, ACTIVE, RETURNING }

    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEE d MMM  HH:mm", Locale.ENGLISH)
            .withZone(ZoneId.systemDefault());

    private final Hands hands;
    private final Instant now;
    private final ObservableList<BlockedAddress> all = FXCollections.observableArrayList();
    private final FilteredList<BlockedAddress> shown = new FilteredList<>(all);
    private final ListView<BlockedAddress> table = new ListView<>(shown);
    private final Map<String, WhoisSummary> owners = new HashMap<>();
    /**
     * Addresses already asked about, answered or not. Without it a cell with no owner asked, the answer refreshed
     * the table, and every cell still without an owner asked again: an endless queue of whois.
     */
    private final java.util.Set<String> asked = new java.util.HashSet<>();
    private final java.util.Set<String> releasing = new java.util.HashSet<>();
    private final Label tally = new Label();
    private final Label message = new Label();
    private final com.kubo.ui.Pulse reading = new com.kubo.ui.Pulse();
    private final TextField search = new TextField();
    private final ToggleGroup sortGroup = new ToggleGroup();
    private final ToggleButton byPersistence = sort("who keeps coming back");
    private final ToggleButton byNewest = sort("most recent");
    private final ToggleButton byAddress = sort("by address");
    private final Stat activeStat = new Stat("blocked right now", KuboCard.RED, () -> only(Only.ACTIVE));
    private final Stat returningStat = new Stat("came back", KuboCard.AMBER, () -> only(Only.RETURNING));
    private final Stat allStat = new Stat("addresses in all", KuboCard.CYAN, () -> only(Only.ALL));
    private final VBox detail = new VBox(8);
    private final Tile listTile;
    private final Tile detailTile;
    private Only only = Only.ALL;
    private int most = 1;
    private String problem = "";

    BlockedScreen(Hands hands, Instant now) {
        this.hands = hands;
        this.now = now;
        getStyleClass().add("scope-view");

        byPersistence.setSelected(true);
        for (ToggleButton sort : new ToggleButton[]{byPersistence, byNewest, byAddress}) {
            sort.setToggleGroup(sortGroup);
        }
        sortGroup.selectedToggleProperty().addListener((observable, before, chosen) -> {
            if (chosen == null) {
                before.setSelected(true);
                return;
            }
            resort();
        });
        search.getStyleClass().add("kfind");
        search.setPromptText("filter");
        search.setPrefColumnCount(20);
        search.textProperty().addListener((observable, before, text) -> applyFilter());

        table.getStyleClass().add("redis-list");
        // Fixed, so the list does not measure every cell to lay itself out.
        table.setFixedCellSize(50);
        table.setCellFactory(view -> new Row());
        table.setPlaceholder(muted("nothing here"));
        ListSelect.install(table, count -> report(count == 1 ? "copied 1 address" : "copied " + count + " addresses",
                        false),
                new ListSelect.Copy<>("copy the addresses", rows ->
                        String.join(System.lineSeparator(), rows.stream().map(BlockedAddress::address).toList())),
                new ListSelect.Copy<>("copy with the counts", BlockedScreen::asText));
        table.getSelectionModel().selectedItemProperty().addListener((observable, before, chosen) ->
                drawDetail(chosen));
        VBox.setVgrow(table, Priority.ALWAYS);

        HBox stats = new HBox(10, activeStat, returningStat, allStat);
        Region sortGap = new Region();
        HBox.setHgrow(sortGap, Priority.ALWAYS);
        HBox sorting = new HBox(8, byPersistence, byNewest, byAddress, sortGap, search);
        sorting.setAlignment(Pos.CENTER_LEFT);
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        show(message, false);
        VBox left = new VBox(14, stats, sorting, message, table);
        listTile = new Tile("blocked", left).accent("tile-amber");
        HBox.setHgrow(listTile, Priority.ALWAYS);
        listTile.setMinWidth(520);

        detailTile = new Tile("address", detail).accent("tile-violet");
        detailTile.setMinWidth(320);
        detailTile.setPrefWidth(380);
        detailTile.setMaxWidth(420);
        drawDetail(null);
        VBox right = new VBox(detailTile);
        right.setMinWidth(320);

        HBox body = new HBox(18, listTile, right);
        body.getStyleClass().addAll("home-body", "tiles");
        VBox.setVgrow(body, Priority.ALWAYS);
        getChildren().addAll(buildBar(), body);
    }

    private HBox buildBar() {
        Button back = bar("← map", event -> hands.back());
        Button reread = bar("re-read", event -> hands.reread());
        Button export = bar("save as json", event -> hands.export(List.copyOf(all), (worked, said) ->
                report(lower(said), !worked)));
        reading.setRunning(false);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        tally.getStyleClass().add("home-muted");
        tally.setMinWidth(Region.USE_PREF_SIZE);
        HBox row = new HBox(18, back, reread, export, spacer, reading, tally);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().addAll("home-nav", "redis-actions");
        return row;
    }

    /**
     * Says the screen is reading. It takes several commands over one connection: the jails, the database, the
     * firewall rules. An empty table for four seconds looks just like a server with nothing to show.
     */
    void reading(boolean yes) {
        reading.setText("reading");
        reading.setRunning(yes);
    }

    /** Fills the screen. */
    void show(List<BlockedAddress> blocked, String problem) {
        reading.setRunning(false);
        this.problem = problem == null ? "" : problem;
        all.setAll(BlockedAddress.merge(blocked));
        table.setPlaceholder(muted("nothing here"));
        report("", false);
        most = Math.max(1, all.stream().mapToInt(BlockedAddress::times).max().orElse(1));
        resort();
        long active = all.stream().filter(BlockedAddress::active).count();
        long returning = all.stream().filter(BlockedAddress::repeatOffender).count();
        activeStat.set(active);
        returningStat.set(returning);
        allStat.set(all.size());
        // With a part of it unread, an empty list is only what was seen.
        tally.setText(!all.isEmpty() ? all.size() + " addresses  ·  " + active + " right now"
                : this.problem.isEmpty() ? "nothing is blocked" : "none seen");
        listTile.setTag(all.isEmpty() ? "" : all.size() + "");
        if (!this.problem.isEmpty()) {
            report(lower(this.problem), false);
        }
        paintStats();
    }

    /** The server did not answer: what was read before stays, and the reason stands over it. */
    void unread(String why) {
        reading.setRunning(false);
        tally.setText("not read");
        if (all.isEmpty()) {
            table.setPlaceholder(muted("not read"));
        }
        report(lower(why), true);
    }

    /** Says who owns an address, once it has been asked. */
    void owner(String address, WhoisSummary summary) {
        if (summary == null) {
            return;
        }
        owners.put(address, summary);
        asked.add(address);
        table.refresh();
        BlockedAddress chosen = table.getSelectionModel().getSelectedItem();
        if (chosen != null && chosen.address().equals(address)) {
            drawDetail(chosen);
        }
    }

    private void only(Only which) {
        only = only == which && which != Only.ALL ? Only.ALL : which;
        applyFilter();
        paintStats();
    }

    private void paintStats() {
        activeStat.setLit(only == Only.ACTIVE);
        returningStat.setLit(only == Only.RETURNING);
        allStat.setLit(only == Only.ALL);
    }

    private void resort() {
        List<BlockedAddress> ordered = new java.util.ArrayList<>(all);
        ordered.sort(byNewest.isSelected() ? BlockedAddress.byNewest()
                : byAddress.isSelected() ? BlockedAddress.byAddress()
                : BlockedAddress.byPersistence());
        all.setAll(ordered);
        applyFilter();
    }

    private void applyFilter() {
        String text = search.getText() == null ? "" : search.getText().strip().toLowerCase(Locale.ROOT);
        shown.setPredicate(one -> (only != Only.ACTIVE || one.active())
                && (only != Only.RETURNING || one.repeatOffender())
                && (text.isEmpty() || one.address().toLowerCase(Locale.ROOT).contains(text)
                || one.jail().toLowerCase(Locale.ROOT).contains(text)
                || one.neighbourhood().toLowerCase(Locale.ROOT).contains(text)));
    }

    private static String asText(List<BlockedAddress> rows) {
        StringBuilder text = new StringBuilder();
        for (BlockedAddress one : rows) {
            if (!text.isEmpty()) {
                text.append(System.lineSeparator());
            }
            text.append(one.address()).append("  ").append(one.source().label().toLowerCase(Locale.ROOT))
                    .append("  x").append(one.times())
                    .append(one.bannedAt() == null ? "" : "  " + WHEN.format(one.bannedAt()))
                    .append(one.jail().isEmpty() ? "" : "  " + one.jail());
        }
        return text.toString();
    }

    private void report(String text, boolean bad) {
        message.getStyleClass().setAll("label", bad ? "kstatus-problem" : "kstatus-note");
        message.setText(text);
        show(message, text != null && !text.isEmpty());
    }

    // The address picked

    private void drawDetail(BlockedAddress blocked) {
        detail.getChildren().clear();
        if (blocked == null) {
            detailTile.setTag("");
            return;
        }
        Color colour = colour(blocked);
        Region square = new Region();
        square.setMinSize(10, 10);
        square.setMaxSize(10, 10);
        Worn.style(square, "-fx-background-color: " + KuboCard.hex(colour) + ";");
        Label name = new Label(blocked.address());
        name.getStyleClass().add("kpanel-name");
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label state = new Label();
        Worn.follow(state, style -> state.setText(style.letters().dot() + "  " + (blocked.active() ? "blocked" : "let go")));
        state.getStyleClass().add("home-muted");
        Worn.style(state, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        HBox head = new HBox(10, square, name, gap, state);
        head.setAlignment(Pos.CENTER_LEFT);
        detail.getChildren().add(head);

        detail.getChildren().add(fact("held by", blocked.source().label().toLowerCase(Locale.ROOT)
                + (blocked.jail().isEmpty() ? "" : "  ·  " + blocked.jail()), null));
        detail.getChildren().add(fact("times", blocked.times() == 1 ? "once" : blocked.times() + " times",
                blocked.repeatOffender() ? KuboCard.AMBER : null));
        detail.getChildren().add(fact("last", blocked.bannedAt() == null ? "not recorded"
                : WHEN.format(blocked.bannedAt()), null));
        detail.getChildren().add(fact("lets go", letsGo(blocked), null));
        WhoisSummary owner = owners.get(blocked.address());
        detail.getChildren().add(fact("owner", owner == null ? "—"
                : owner.line(), null));
        detail.getChildren().add(fact("range", blocked.neighbourhood(), null));

        Region rule = new Region();
        rule.getStyleClass().add("fetch-rule");
        rule.setMinHeight(1);
        rule.setMaxHeight(1);
        HBox actions = new HBox(18);
        actions.setAlignment(Pos.CENTER_LEFT);
        if (!blocked.active()) {
            actions.getChildren().add(muted("already let go"));
        } else if (blocked.source() != BlockedAddress.Source.FAIL2BAN) {
            actions.getChildren().add(KuboCard.locked("a firewall rule", null));
        } else {
            Button release = bar(releasing.contains(blocked.address()) ? "letting go…" : "let it go",
                    event -> release(blocked));
            release.getStyleClass().add("apps-warn");
            release.setDisable(releasing.contains(blocked.address()));
            actions.getChildren().add(release);
        }
        Button copy = bar("copy", event -> {
            javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
            content.putString(blocked.address());
            javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
            report("copied " + blocked.address(), false);
        });
        actions.getChildren().add(copy);
        detail.getChildren().addAll(rule, actions);
    }

    private void release(BlockedAddress blocked) {
        if (!releasing.add(blocked.address())) {
            return;
        }
        drawDetail(blocked);
        table.refresh();
        hands.release(blocked, trouble -> {
            releasing.remove(blocked.address());
            if (trouble != null) {
                report(lower(trouble), true);
            } else {
                report(blocked.address() + " is let go", false);
            }
            table.refresh();
            BlockedAddress chosen = table.getSelectionModel().getSelectedItem();
            drawDetail(chosen);
        });
    }

    private String letsGo(BlockedAddress blocked) {
        Duration left = blocked.remaining(now);
        return !blocked.active() ? "let go"
                : left == null ? "when removed"
                : left.toHours() > 0 ? "in " + left.toHours() + " h" : "in " + left.toMinutes() + " min";
    }

    private static Color colour(BlockedAddress blocked) {
        return !blocked.active() ? KuboCard.GREY : blocked.repeatOffender() ? KuboCard.AMBER : KuboCard.RED;
    }

    /** One address: its sign, the address and its jail, how often as a bar, when, and when it lets go. */
    private final class Row extends ListCell<BlockedAddress> {

        Row() {
            ListSelect.dragAcross(this);
            getStyleClass().add("redis-row");
            // As wide as the list, and no more: what is said last is cut before the list has to be moved across.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(BlockedAddress blocked, boolean empty) {
            super.updateItem(blocked, empty);
            setText(null);
            if (empty || blocked == null) {
                setGraphic(null);
                return;
            }
            Color colour = colour(blocked);
            Label address = new Label(blocked.address());
            address.getStyleClass().add(blocked.active() ? "kaddress" : "redis-row-ttl");
            Label jail = new Label(blocked.source().label().toLowerCase(Locale.ROOT)
                    + (blocked.jail().isEmpty() ? "" : "  ·  " + blocked.jail()));
            jail.getStyleClass().add("redis-row-ttl");
            VBox who = new VBox(1, address, jail);
            who.setMinWidth(180);
            who.setPrefWidth(200);

            // The number that says whether this is somebody trying or somebody deciding.
            Region track = new Region();
            track.getStyleClass().add("kmeter-track");
            track.setMinSize(90, 4);
            track.setMaxSize(90, 4);
            Region fill = new Region();
            double share = Math.max(0.06, blocked.times() / (double) most);
            fill.setMinSize(90 * share, 4);
            fill.setMaxSize(90 * share, 4);
            Worn.style(fill, "-fx-background-radius: 2; -fx-background-color: " + KuboCard.hex(colour) + ";");
            javafx.scene.layout.StackPane bar = new javafx.scene.layout.StackPane(track, fill);
            javafx.scene.layout.StackPane.setAlignment(fill, Pos.CENTER_LEFT);
            Label times = new Label(blocked.times() == 1 ? "once" : blocked.times() + "×");
            times.getStyleClass().add("redis-row-ttl");
            Worn.style(times, blocked.repeatOffender() ? "-fx-text-fill: " + KuboCard.hex(KuboCard.AMBER) + ";" : "");
            times.setMinWidth(40);
            HBox often = new HBox(8, bar, times);
            often.setAlignment(Pos.CENTER_LEFT);
            often.setMinWidth(140);

            Label when = new Label(blocked.bannedAt() == null ? "not recorded" : WHEN.format(blocked.bannedAt()));
            when.getStyleClass().add("redis-row-ttl");
            when.setMinWidth(120);
            Label until = new Label(releasing.contains(blocked.address()) ? "letting go…" : letsGo(blocked));
            until.getStyleClass().add("redis-row-ttl");
            until.setMinWidth(90);
            WhoisSummary owner = owners.get(blocked.address());
            Label where = new Label(owner == null ? "" : owner.line());
            where.getStyleClass().add("redis-row-ttl");
            where.setMinWidth(0);
            HBox.setHgrow(where, Priority.ALWAYS);
            where.setMaxWidth(Double.MAX_VALUE);
            if (owner == null && asked.add(blocked.address())) {
                // Once per address, ever, and only for the rows somebody is looking at.
                hands.whois(blocked.address(), summary -> owner(blocked.address(), summary));
            }
            HBox row = new HBox(14, Glyph.of(blocked.active() ? Glyph.Kind.SHIELD : Glyph.Kind.CHECK, 14, colour),
                    who, often, when, until, where);
            row.setAlignment(Pos.CENTER_LEFT);
            row.setPadding(new Insets(0, 4, 0, 4));
            setGraphic(row);
        }
    }

    /** Only for the previews: the rows and an owner already looked up. */
    void showForPreview(List<BlockedAddress> blocked, Map<String, WhoisSummary> known, String problem) {
        owners.putAll(known);
        asked.addAll(known.keySet());
        show(blocked, problem);
        if (!shown.isEmpty()) {
            table.getSelectionModel().select(0);
        }
    }

    private static HBox fact(String key, String value, Color colour) {
        Label name = new Label(key);
        name.getStyleClass().add("fetch-key");
        name.setMinWidth(66);
        Label text = new Label(value);
        text.getStyleClass().add("fetch-value");
        text.setWrapText(true);
        text.setMinWidth(0);
        if (colour != null) {
            Worn.style(text, "-fx-text-fill: " + KuboCard.hex(colour) + ";");
        }
        HBox.setHgrow(text, Priority.ALWAYS);
        HBox row = new HBox(10, name, text);
        row.setAlignment(Pos.TOP_LEFT);
        return row;
    }

    private static ToggleButton sort(String text) {
        ToggleButton button = new ToggleButton(text);
        button.getStyleClass().add("kfilter");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        return button;
    }

    private static Button bar(String text, javafx.event.EventHandler<javafx.event.ActionEvent> action) {
        Button button = new Button(text);
        button.getStyleClass().add("ghost-button");
        button.setFocusTraversable(false);
        button.setMinWidth(Region.USE_PREF_SIZE);
        button.setOnAction(action);
        return button;
    }

    private static Label muted(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("home-muted");
        label.setWrapText(true);
        return label;
    }

    private static void show(Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    private static String lower(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        if (text.length() > 1 && Character.isUpperCase(text.charAt(1))) {
            return text;
        }
        return Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
