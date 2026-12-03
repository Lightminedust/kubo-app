package com.kubo.ui.network;

import com.kubo.model.network.Conversation;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Traffic;
import com.kubo.model.network.WhoisSummary;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Who is talking to this server right now. Drawn first, held in place while the card scrolls: who calls in, the
 * programs inside, who they call out to (see {@link ConnectionsMap}); a click on anything there filters the list.
 * Under it, one block per service: its port, who holds it, and each address on it with a bar for how many
 * connections it has. An address off the internet can be looked up and banned from its line; what whois says opens
 * under it.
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
                case INTERNET -> conversation.fromTheInternet();
                case INSIDE -> !conversation.fromTheInternet();
                case DOCKER -> conversation.where() == Naming.Place.DOCKER;
            };
        }
    }

    private final List<Conversation> conversations;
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
    private final VBox list = new VBox(10);
    private final Field filter = Field.text(null, "filter", "");
    private final Choice<Only> only;
    private final ConnectionsMap drawing = new ConnectionsMap();

    /**
     * @param canWhois      false when the server has no whois, in which case it is not offered at all
     * @param alreadyBanned addresses fail2ban holds right now, so a row can say so before anybody bans it twice
     */
    ConnectionsCard(List<Conversation> conversations, Hands hands, boolean canBan, boolean canWhois,
                    Set<String> alreadyBanned, Runnable onClose) {
        super(Glyph.Kind.ARROWS, CYAN, "connections", "", onClose);
        this.conversations = List.copyOf(conversations);
        this.hands = hands;
        this.canBan = canBan;
        this.canWhois = canWhois;
        this.banned.addAll(alreadyBanned == null ? Set.of() : alreadyBanned);
        setPrefWidth(780);

        only = new Choice<>(List.of(
                new Option<>(Only.EVERYTHING, Glyph.Kind.PULSE, "everything", "", CYAN),
                new Option<>(Only.INTERNET, Glyph.Kind.GLOBE, "the internet", "", RED),
                new Option<>(Only.INSIDE, Glyph.Kind.SERVER, "inside", "", GREEN),
                new Option<>(Only.DOCKER, Glyph.Kind.BOX, "containers", "", VIOLET)), Only.EVERYTHING, value -> draw());
        filter.setPrefWidth(240);
        filter.input().textProperty().addListener((observable, before, now) -> draw());
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox controls = new HBox(12, only, gap, filter);
        controls.setAlignment(Pos.TOP_LEFT);
        // Clicking the same thing again lets go of it.
        drawing.setOnPick(value -> filter.input().setText(value.equals(filter.text().strip()) ? "" : value));
        pin(new VBox(14, controls, drawing));
        add(list);
        draw();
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
        List<Conversation> kept = new ArrayList<>();
        for (Conversation conversation : conversations) {
            if (only.chosen().keeps(conversation) && conversation.matches(wanted)) {
                kept.add(conversation);
            }
        }
        drawing.show(kept, banned);
        List<Traffic> services = Traffic.group(kept);
        int sockets = services.stream().mapToInt(Traffic::sockets).sum();
        setSubtitle(services.isEmpty() ? "nothing to show" : sockets + (sockets == 1 ? " connection" : " connections")
                + " on " + services.size() + (services.size() == 1 ? " service" : " services"));
        list.getChildren().clear();
        if (services.isEmpty()) {
            Label none = new Label(conversations.isEmpty() ? "no connection" : "no match");
            none.getStyleClass().add("home-muted");
            none.setPadding(new Insets(14, 0, 14, 2));
            list.getChildren().add(none);
            return;
        }
        for (Traffic service : services) {
            list.getChildren().add(block(service));
        }
    }

    /** One service: its port in a badge, who holds it, how many, and its addresses when open. */
    private VBox block(Traffic service) {
        String key = service.servicePort() + "|" + service.process() + "|" + service.inbound();
        boolean open = opened.contains(key) || (service.fromTheInternet() && !closed.contains(key));
        Color colour = service.fromTheInternet() ? RED : service.inbound() ? CYAN : VIOLET;

        Label port = new Label(String.valueOf(service.servicePort()));
        port.getStyleClass().add("kport");
        port.setStyle("-fx-border-color: " + hex(colour) + "; -fx-text-fill: " + hex(colour) + ";");
        Label name = new Label(service.service().replaceFirst("^\\d+\\s*", "").toLowerCase(Locale.ROOT));
        name.getStyleClass().add("ktile-title");
        Label way = new Label(service.inbound() ? "called in" : "calls out");
        way.getStyleClass().add("ktile-line");
        way.setStyle("-fx-text-fill: " + hex(colour) + ";");
        Label who = new Label(service.named() ? service.process() : "needs root");
        who.getStyleClass().add("ktile-line");
        VBox names = new VBox(2, new HBox(10, name, way), who);
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        Label count = new Label(service.sentence());
        count.getStyleClass().add("ktile-line");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Node chevron = Glyph.of(open ? Glyph.Kind.PLUS : Glyph.Kind.PLUS, 0, GREY);
        Label fold = new Label(open ? "−" : "+");
        fold.getStyleClass().add("kfold");
        HBox head = new HBox(12, port, names, gap, count, fold);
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
        block.setStyle("-fx-border-color: " + rgba(colour, 0.35) + " " + rgba(colour, 0.15) + " " + rgba(colour, 0.15)
                + " " + hex(colour) + ";");
        block.setPadding(new Insets(10, 12, 10, 12));
        if (open) {
            int most = service.parties().stream().mapToInt(Conversation::count).max().orElse(1);
            VBox rows = new VBox(2);
            for (Conversation party : service.parties()) {
                rows.getChildren().add(row(party, most, colour));
            }
            block.getChildren().add(rows);
        }
        return block;
    }

    /** One address: where it is, a bar for its connections, and what can be done about it. */
    private VBox row(Conversation party, int most, Color colour) {
        String address = party.remoteAddress();
        boolean isBanned = banned.contains(address);
        Label who = new Label(address);
        who.getStyleClass().add(isBanned ? "kaddress-banned" : "kaddress");
        who.setMinWidth(150);
        Label place = new Label(owners.containsKey(address) ? owners.get(address).line() : party.remotePlace());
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
        fill.setStyle("-fx-background-color: " + hex(colour) + "; -fx-background-radius: 2;");
        StackPane.setAlignment(fill, Pos.CENTER_LEFT);
        bar.getChildren().addAll(track, fill);
        bar.setMinWidth(80);
        Label count = new Label(String.valueOf(party.count()));
        count.getStyleClass().add("ktile-line");
        count.setMinWidth(22);
        count.setAlignment(Pos.CENTER_RIGHT);

        HBox line = new HBox(10, Glyph.of(placeSign(party.where()), 13, placeColour(party.where())), who, place, bar,
                count);
        line.setAlignment(Pos.CENTER_LEFT);
        if (canWhois && hands != null && party.where() == Naming.Place.INTERNET) {
            line.getChildren().add(iconButton(asking.contains(address) ? Glyph.Kind.CLOCK : Glyph.Kind.EYE,
                    owners.containsKey(address) ? CYAN : GREY, "who owns " + address, () -> whois(address)));
        }
        if (canBan && hands != null && party.fromTheInternet()) {
            if (isBanned) {
                Label mark = new Label("banned");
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

    private static Glyph.Kind placeSign(Naming.Place place) {
        return switch (place) {
            case INTERNET -> Glyph.Kind.GLOBE;
            case DOCKER -> Glyph.Kind.BOX;
            case LOOPBACK, THIS_SERVER -> Glyph.Kind.SERVER;
            case PRIVATE -> Glyph.Kind.LINK;
        };
    }

    private static Color placeColour(Naming.Place place) {
        return switch (place) {
            case INTERNET -> RED;
            case DOCKER -> VIOLET;
            default -> GREEN;
        };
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
