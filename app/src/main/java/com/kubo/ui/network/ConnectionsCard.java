package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Conversation;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.PortNames;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Traffic;
import com.kubo.model.network.WhoisSummary;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.look.Worn;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Who is connected right now. Drawn first, held in place while the card scrolls: who comes from outside, the server
 * and who calls whom inside it, what it calls outside (see {@link ConnectionsMap}); a click on anything there keeps
 * what has to do with it. Under it, one block for each port that answers: who answers on it, who calls it, and each
 * of them with a bar for how many connections it has. An address of the internet can be looked up and banned from its
 * line, except the one this computer comes from; what whois says opens under it.
 *
 * <p>A block off the internet is open from the start: that is the one somebody opened this card to act on.
 */
final class ConnectionsCard extends KuboCard {

    interface Hands {
        /** Bans an address, and reports with null once the server took it, or the reason it did not. */
        void ban(String address, java.util.function.Consumer<String> done);

        /** Looks up who owns an address, and hands back what the server printed. */
        void whois(String address, java.util.function.Consumer<String> done);
    }

    /** Which conversations the list is showing. */
    private enum Only {
        EVERYTHING, INTERNET, INSIDE, DOCKER;

        boolean keeps(Conversation conversation) {
            return switch (this) {
                case EVERYTHING -> true;
                case INTERNET -> conversation.far();
                case INSIDE -> conversation.inside();
                case DOCKER -> conversation.contained();
            };
        }
    }

    /** How many callers of a port are named on its line. */
    private static final int NAMED = 3;
    /** With no more blocks than this, there is nothing to choose between: they are open. */
    private static final int FEW = 2;
    /** What the card has over and under its picture, with enough of the list to be read. */
    private static final double AROUND = 350;
    /** What of the list the card always shows, when there is that much. */
    private static final double SHOWN = 212;

    private final List<Conversation> conversations;
    private final Naming naming;
    private final Hands hands;
    private final boolean canBan;
    private final boolean canWhois;
    private final Set<String> banned = new HashSet<>();
    private final Set<String> banning = new HashSet<>();
    private final Set<String> asking = new HashSet<>();
    private final Map<String, WhoisSummary> owners = new HashMap<>();
    private final Map<String, String> raw = new HashMap<>();
    private final Set<String> rawShown = new HashSet<>();
    private final Set<String> opened = new HashSet<>();
    private final Set<String> closed = new HashSet<>();
    private String you = "";
    /** What was clicked on the picture, null when nothing is. */
    private Predicate<Conversation> picked;
    private final VBox list = new VBox(10);
    /** Whether the list has everybody, and how tall it then is, as far as the card shows it. */
    private boolean whole;
    private double tall;
    private final Field filter = Field.text(null, "filter", "");
    private final Choice<Only> only;
    private final ConnectionsMap drawing;
    /** What is said of a program the server gives no name for. */
    private final String unnamed;

    /**
     * @param hostname      what the server is called on the map
     * @param canWhois      false when the server has no whois, in which case it is not offered at all
     * @param asRoot        true when they were read as root: a program without a name then has none to give
     * @param alreadyBanned addresses fail2ban holds right now, so a row can say so before anybody bans it twice
     */
    ConnectionsCard(NetworkMap map, String hostname, Hands hands, boolean canBan, boolean canWhois, boolean asRoot,
                    Set<String> alreadyBanned, Runnable onClose) {
        super(Glyph.Kind.ARROWS, CYAN, "connections", "", onClose);
        setMark(t("network"));
        this.conversations = map.conversations();
        this.naming = map.naming();
        this.hands = hands;
        this.canBan = canBan;
        this.canWhois = canWhois;
        this.unnamed = asRoot ? t("unnamed") : t("needs root");
        this.banned.addAll(alreadyBanned == null ? Set.of() : alreadyBanned);
        this.drawing = new ConnectionsMap(hostname);
        drawing.show(map);
        drawing.banned(banned);
        setPrefWidth(840);

        only = new Choice<>(List.of(
                new Option<>(Only.EVERYTHING, Glyph.Kind.PULSE, "everything", "", CYAN),
                new Option<>(Only.INTERNET, Glyph.Kind.GLOBE, "the internet", "", MapSigns.MAGENTA),
                new Option<>(Only.INSIDE, Glyph.Kind.SERVER, "inside", "", GREEN),
                new Option<>(Only.DOCKER, Glyph.Kind.BOX, "containers", "", VIOLET)), Only.EVERYTHING, value -> draw());
        filter.setPrefWidth(240);
        filter.input().textProperty().addListener((observable, before, now) -> draw());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox controls = new HBox(12, only, gap, filter);
        controls.setAlignment(Pos.TOP_LEFT);
        drawing.setOnPick(which -> {
            picked = which;
            draw();
        });
        pin(new VBox(14, controls, drawing));
        add(list);
        list.heightProperty().addListener((observable, before, now) -> tall = whole
                ? Math.min(SHOWN, now.doubleValue()) : tall);
        parentProperty().addListener((observable, before, now) -> {
            if (now instanceof Region window) {
                window.heightProperty().addListener((size, was, tall) -> fit(tall.doubleValue()));
                fit(window.getHeight());
            }
        });
        draw();
    }

    private void fit(double window) {
        if (window > 0) {
            drawing.room(window - AROUND);
        }
    }

    /** @param you the address this computer comes from, read once the card is open; empty when nobody can tell */
    void know(String you) {
        this.you = you;
        drawing.know(you);
        draw();
    }

    ConnectionsMap drawing() {
        return drawing;
    }

    /** Only for the previews: picks a filter the way a click would. */
    void showOnly(String label) {
        String wanted = label.toLowerCase(Locale.ROOT);
        Only picked = wanted.contains("internet") ? Only.INTERNET : wanted.contains("inside") ? Only.INSIDE
                : wanted.contains("container") ? Only.DOCKER : Only.EVERYTHING;
        only.pick(picked, false);
        draw();
    }

    private void draw() {
        String wanted = filter.text();
        List<Conversation> kept = conversations.stream().filter(one -> only.chosen().keeps(one)
                && one.matches(wanted) && (picked == null || picked.test(one))).toList();
        whole = kept.size() == conversations.size();
        drawing.keep(whole ? null : kept);
        // The card stays as tall as it was: the picture would move away from under the pointer.
        list.setMinHeight(whole ? 0 : tall);
        List<Traffic> ports = Traffic.group(kept);
        int open = ports.stream().mapToInt(Traffic::connections).sum();
        setSubtitle(ports.isEmpty() ? "nothing to show" : open + (open == 1 ? " connection" : " connections")
                + " on " + ports.size() + (ports.size() == 1 ? " port" : " ports"));
        list.getChildren().clear();
        if (ports.isEmpty() && !conversations.isEmpty()) {
            Label none = new Label("no match");
            none.getStyleClass().add("home-muted");
            none.setPadding(new Insets(14, 0, 14, 2));
            list.getChildren().add(none);
        }
        for (Traffic one : ports) {
            list.getChildren().add(block(one, ports.size() <= FEW));
        }
    }

    /** One port that answers: who answers on it, who is on it, how many connections, and each of them when open. */
    private VBox block(Traffic traffic, boolean few) {
        String key = traffic.port() + "|" + traffic.answers() + "|" + traffic.where() + "|" + traffic.within();
        boolean open = opened.contains(key) || (few || traffic.fromTheInternet()) && !closed.contains(key);
        Color colour = drawing.colourOf(traffic);

        Label port = new Label(String.valueOf(traffic.port()));
        port.getStyleClass().add("kport");
        Worn.style(port, "-fx-border-color: " + hex(colour) + "; -fx-text-fill: " + hex(colour) + ";");
        Label name = new Label(title(traffic));
        name.getStyleClass().add("ktile-title");
        Label who = new Label(said(traffic));
        who.getStyleClass().add("ktile-line");
        who.setMinWidth(0);
        VBox names = new VBox(2, name, who);
        HBox.setHgrow(names, Priority.ALWAYS);
        Label count = new Label(traffic.connections() == 1 ? t("1 connection")
                : t("{0} connections", traffic.connections()));
        count.getStyleClass().add("ktile-line");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Label fold = new Label(open ? "−" : "+");
        fold.getStyleClass().add("kfold");
        HBox head = new HBox(12, port, names, count, fold);
        head.setAlignment(Pos.CENTER_LEFT);
        head.setCursor(Cursor.HAND);
        head.setOnMouseClicked(event -> {
            if (open) {
                closed.add(key);
                opened.remove(key);
            } else {
                opened.add(key);
                closed.remove(key);
            }
            draw();
        });
        VBox block = new VBox(8, head);
        block.getStyleClass().add("kblock");
        Worn.style(block, "-fx-border-color: " + rgba(colour, 0.35) + " " + rgba(colour, 0.15) + " " + rgba(colour, 0.15)
                + " " + hex(colour) + ";");
        block.setPadding(new Insets(10, 12, 10, 12));
        if (open) {
            int most = traffic.parties().stream().mapToInt(Conversation::count).max().orElse(1);
            boolean several = traffic.leaves() && traffic.callers().size() > 1;
            VBox rows = new VBox(2);
            for (Conversation party : traffic.parties()) {
                rows.getChildren().add(row(party, most, colour, several));
            }
            block.getChildren().add(rows);
        }
        return block;
    }

    /** Who answers there; outside, what that port usually is. */
    private String title(Traffic traffic) {
        String usual = PortNames.of(traffic.port()).toLowerCase(Locale.ROOT);
        return !traffic.leaves() ? name(traffic.answers()) : !usual.isEmpty() ? usual
                : traffic.addresses() == 1 ? traffic.parties().get(0).address() : t("{0} addresses", traffic.addresses());
    }

    /** Where they come from or go to, and which programs of the server call it. */
    private String said(Traffic traffic) {
        List<String> said = new java.util.ArrayList<>();
        if (traffic.leaves()) {
            said.add(traffic.where() == Naming.Place.INTERNET ? t("internet") : t("private network"));
        } else if (traffic.visited()) {
            said.add(traffic.addresses() == 1 ? t("1 address") : t("{0} addresses", traffic.addresses()));
        }
        List<String> callers = traffic.callers().stream().map(one -> one.known() ? name(one) : t("unknown")).distinct()
                .toList();
        if (!callers.isEmpty() && traffic.callers().stream().noneMatch(Program::known)) {
            said.add(t("caller unknown"));
        } else if (!callers.isEmpty()) {
            said.add(t("called by {0}", callers.stream().limit(NAMED).collect(Collectors.joining(", "))
                    + (callers.size() > NAMED ? " +" + (callers.size() - NAMED) : "")));
        }
        return String.join("  ·  ", said);
    }

    private String name(Program program) {
        return program.known() ? NetworkTree.name(program, naming) : unnamed;
    }

    /**
     * One of those on a port: an address with where it is, or a program of the server; a bar for its connections, and
     * what can be done about it.
     *
     * @param several true when several programs call there, for each address to say which
     */
    private VBox row(Conversation party, int most, Color colour, boolean several) {
        String address = party.address();
        boolean isBanned = !address.isEmpty() && banned.contains(address);
        Label who = new Label(party.inside() ? name(party.caller()) : address);
        who.getStyleClass().add(isBanned ? "kaddress-banned" : "kaddress");
        who.setMinWidth(150);
        Label place = new Label(owners.containsKey(address) ? owners.get(address).line()
                : several ? name(party.caller()) : party.place());
        place.getStyleClass().add("ktile-line");
        place.setMinWidth(0);
        place.setMaxWidth(260);
        HBox.setHgrow(place, Priority.ALWAYS);

        // How many connections, as a bar against the busiest address of the service.
        StackPane bar = new StackPane();
        Region track = new Region();
        track.getStyleClass().add("kmeter-track");
        track.setPrefSize(80, 4);
        track.setMaxSize(80, 4);
        Region fill = new Region();
        double share = Math.max(0.08, party.count() / (double) Math.max(1, most));
        fill.setMaxSize(80 * share, 4);
        fill.setPrefSize(80 * share, 4);
        Worn.style(fill, "-fx-background-color: " + hex(colour) + "; -fx-background-radius: 2;");
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);
        bar.getChildren().addAll(track, fill);
        bar.setMinWidth(80);
        Label count = new Label(String.valueOf(party.count()));
        count.getStyleClass().add("ktile-line");
        count.setMinWidth(22);
        count.setAlignment(Pos.CENTER_RIGHT);

        HBox line = new HBox(10, sign(party), who, place, bar, count);
        line.setAlignment(Pos.CENTER_LEFT);
        if (canWhois && hands != null && party.far()) {
            line.getChildren().add(iconButton(asking.contains(address) ? Glyph.Kind.CLOCK : Glyph.Kind.EYE,
                    owners.containsKey(address) ? CYAN : GREY, "who owns " + address, () -> whois(address)));
        }
        if (!address.isEmpty() && address.equals(you)) {
            Label mark = new Label(t("you"));
            mark.getStyleClass().add("kyou");
            line.getChildren().add(mark);
        } else if (canBan && hands != null && party.comes() && party.far()) {
            if (isBanned) {
                Label mark = new Label(t("banned"));
                mark.getStyleClass().add("kbanned");
                line.getChildren().add(mark);
            } else {
                Button ban = iconButton(banning.contains(address) ? Glyph.Kind.CLOCK : Glyph.Kind.CROSS, RED,
                        "ban " + address + " with fail2ban", () -> ban(address));
                ban.setDisable(banning.contains(address));
                line.getChildren().add(ban);
            }
        }
        line.getStyleClass().add("krow");
        line.setPadding(new Insets(5, 6, 5, 6));
        VBox row = new VBox(4, line);
        if (owners.containsKey(address) && raw.containsKey(address)) {
            Button toggle = ghost(rawShown.contains(address) ? "hide what whois said" : "what whois said");
            toggle.setOnAction(event -> {
                if (!rawShown.remove(address)) {
                    rawShown.add(address);
                }
                draw();
            });
            HBox under = new HBox(toggle);
            under.setPadding(new Insets(0, 0, 0, 30));
            row.getChildren().add(under);
            if (rawShown.contains(address)) {
                TextArea text = new TextArea(raw.get(address));
                text.setEditable(false);
                text.setPrefRowCount(7);
                text.getStyleClass().add("redis-diagnostic-output");
                VBox.setMargin(text, new Insets(0, 0, 4, 30));
                row.getChildren().add(text);
            }
        }
        return row;
    }

    /** Where the other end is, or what kind of program calls. */
    private static Node sign(Conversation party) {
        if (party.inside()) {
            boolean container = party.caller().kind() == ServiceOwner.Kind.DOCKER;
            return Glyph.of(container ? Glyph.Kind.BOX : Glyph.Kind.SERVER, 13, container ? VIOLET : GREY);
        }
        return Glyph.of(party.far() ? Glyph.Kind.GLOBE : Glyph.Kind.LINK, 13, NetworkTree.colourOf(party.where()));
    }

    private Button iconButton(Glyph.Kind icon, Color colour, String tip, Runnable action) {
        Button button = new Button();
        button.setGraphic(Glyph.of(icon, 13, colour));
        button.getStyleClass().add("kicon-button");
        button.setFocusTraversable(false);
        button.setTooltip(new Tooltip(tip));
        button.setOnAction(event -> action.run());
        return button;
    }

    // Acting

    private void ban(String address) {
        banning.add(address);
        say(Tone.WORKING, "banning " + address);
        draw();
        hands.ban(address, trouble -> {
            banning.remove(address);
            if (trouble == null) {
                banned.add(address);
                drawing.banned(banned);
                say(Tone.DONE, address + " is banned");
            } else {
                say(Tone.PROBLEM, address + " was not banned: " + trouble);
            }
            draw();
        });
    }

    private void whois(String address) {
        if (asking.contains(address)) {
            return;
        }
        asking.add(address);
        say(Tone.WORKING, "asking who owns " + address);
        draw();
        hands.whois(address, answer -> {
            asking.remove(address);
            WhoisSummary summary = WhoisSummary.parse(answer);
            owners.put(address, summary);
            raw.put(address, answer);
            say(Tone.DONE, address + "  ·  " + summary.line());
            draw();
        });
    }

    /** Only for the previews: a lookup already answered, and an address already banned. */
    void showForPreview(String lookedUp, String answer, String bannedAddress) {
        if (bannedAddress != null) {
            banned.add(bannedAddress);
            drawing.banned(banned);
        }
        if (lookedUp != null) {
            WhoisSummary summary = WhoisSummary.parse(answer);
            owners.put(lookedUp, summary);
            raw.put(lookedUp, answer);
            say(Tone.DONE, lookedUp + "  ·  " + summary.line());
        }
        draw();
    }
}
