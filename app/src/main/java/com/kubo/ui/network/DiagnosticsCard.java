package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Identity;
import com.kubo.model.network.ProbeReading;
import com.kubo.model.network.WhoisSummary;
import com.kubo.model.tools.Tool;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Asking the network a question from the server: does the gateway answer, do the resolvers resolve, where does
 * the traffic to somewhere stop, is a port open over there.
 *
 * <p>The roads those questions take are drawn above, held in place while the card scrolls: the gateway, the
 * internet, the target and each resolver are places on it, a click on one asks it, and its answer is written on the
 * road it came back on. The tiles under it ask the same questions; a tile whose tool the server lacks is locked and
 * says which one, and the tools button opens the card that adds it.
 */
final class DiagnosticsCard extends KuboCard {

    interface Hands {
        /** Runs one probe and hands back what the server printed. */
        void probe(String title, Supplier<String> command, java.util.function.Consumer<String> done);

        /** Opens the tools card, for the tiles that cannot work yet. */
        void openTools();
    }

    /** How to read what a probe printed. */
    private enum Reading { PING, ROUTE, PORT, LOOKUP, OWNER }

    private final Set<Tool> tools;
    private final Hands hands;
    private final ProbeMap map;
    private final Map<String, Runnable> asks = new HashMap<>();
    private final Label verdict = new Label();
    private final TextArea output = new TextArea();
    private final Button showRaw = ghost("what it printed");
    private final VBox answer;
    private final Field name;
    private final Field target;
    private final Field port;
    private String asked = "";

    DiagnosticsCard(Identity identity, Set<Tool> tools, Hands hands, Runnable onClose) {
        super(Glyph.Kind.PULSE, GREEN, "check the server's connection", "", onClose);
        this.tools = tools;
        this.hands = hands;
        setPrefWidth(700);

        String gateway = identity.defaultRoute().map(r -> r.gateway()).orElse("");
        map = new ProbeMap(identity.reachedAt(), gateway, identity.resolvers().servers());
        map.setOnAsk(key -> {
            Runnable ask = asks.get(key);
            if (ask != null) {
                ask.run();
            }
        });
        pin(map);

        name = Field.text(null, "a name to look up", "example.com");
        name.setMaxWidth(300);
        target = Field.text(null, "host", "");
        port = Field.text(null, "443", "");
        for (Field field : java.util.List.of(name, target, port)) {
            field.input().textProperty().addListener((observable, before, now) -> typed());
        }

        // Does it answer.
        FlowPane reach = new FlowPane(10, 10);
        if (!gateway.isBlank()) {
            reach.getChildren().add(probe(ProbeMap.GATEWAY, Glyph.Kind.LINK, "the gateway", gateway, Tool.PING,
                    () -> com.kubo.tools.ProbeCommands.ping(gateway), "ping the gateway " + gateway, Reading.PING));
        }
        reach.getChildren().add(probe(ProbeMap.INTERNET, Glyph.Kind.GLOBE, "the internet", "ping 1.1.1.1",
                Tool.PING, () -> com.kubo.tools.ProbeCommands.ping("1.1.1.1"), "ping 1.1.1.1", Reading.PING));
        section("does it answer", reach);

        // The resolvers.
        FlowPane resolvers = new FlowPane(10, 10);
        for (String server : identity.resolvers().servers()) {
            resolvers.getChildren().add(probe(ProbeMap.resolver(server), Glyph.Kind.SERVER, "ask " + server, "",
                    Tool.DIG, () -> com.kubo.tools.ProbeCommands.dig(name.text(), server), "ask " + server,
                    Reading.LOOKUP));
        }
        if (identity.resolvers().servers().isEmpty()) {
            resolvers.getChildren().add(probe(ProbeMap.resolver(""), Glyph.Kind.SERVER, "the default resolver", "",
                    Tool.DIG, () -> com.kubo.tools.ProbeCommands.dig(name.text(), ""), "default resolver",
                    Reading.LOOKUP));
        }
        section("dns", new VBox(10, name, resolvers));

        // Somewhere else.
        port.setPrefWidth(90);
        port.setMaxWidth(90);
        port.setMinWidth(90);
        HBox fields = new HBox(10, target, port);
        HBox.setHgrow(target, Priority.ALWAYS);
        FlowPane elsewhere = new FlowPane(10, 10);
        elsewhere.getChildren().addAll(
                probe(ProbeMap.PING, Glyph.Kind.PULSE, "ping", "does it answer", Tool.PING,
                        () -> com.kubo.tools.ProbeCommands.ping(target.text()), "ping " + target.text(), Reading.PING),
                probe(ProbeMap.ROUTE, Glyph.Kind.ARROWS, "trace the route", "where it stops", Tool.MTR,
                        () -> com.kubo.tools.ProbeCommands.route(target.text()), "the route", Reading.ROUTE),
                probe(ProbeMap.OWNER, Glyph.Kind.EYE, "who owns it", "whois", Tool.WHOIS,
                        () -> com.kubo.tools.ProbeCommands.whois(target.text()), "who owns it", Reading.OWNER),
                probe(ProbeMap.PORT, Glyph.Kind.PORT, "check the port", "open or not", null,
                        () -> com.kubo.tools.ProbeCommands.checkPort(target.text(), number(port)), "the port",
                        Reading.PORT));
        section("somewhere else", new VBox(10, fields, elsewhere));

        // The answer, in one line, and what the tool printed folded under it.
        verdict.setWrapText(true);
        verdict.setMinHeight(Region.USE_PREF_SIZE);
        verdict.getStyleClass().add("kverdict");
        output.setEditable(false);
        output.setWrapText(false);
        output.setPrefRowCount(8);
        output.getStyleClass().add("redis-diagnostic-output");
        output.setVisible(false);
        output.setManaged(false);
        showRaw.setOnAction(event -> {
            boolean shown = !output.isVisible();
            output.setVisible(shown);
            output.setManaged(shown);
            showRaw.setText(shown ? "hide what it printed" : "what it printed");
        });
        answer = section("the answer", new VBox(10, verdict, showRaw, output));
        answer.setVisible(false);
        answer.setManaged(false);

        secondary("tools", hands::openTools);
        typed();
    }

    private void typed() {
        map.typed(target.text(), number(port), name.text());
    }

    /**
     * A question as a tile, and as a place on the drawing; locked, with the missing tool named, when the server
     * cannot ask it.
     */
    private VBox probe(String key, Glyph.Kind icon, String title, String line, Tool needs, Supplier<String> command,
                       String heading, Reading reading) {
        String locked = needs != null && !tools.contains(needs) ? "needs " + needs.binary() : null;
        Runnable ask = () -> {
            if (key.startsWith("target:") && target.text().isBlank()) {
                target.say(t("a host first"), false);
                return;
            }
            target.say("", true);
            asked = heading;
            say(Tone.WORKING, "asking: " + heading);
            map.asking(key);
            hands.probe(heading, command, printed -> show(key, reading, printed));
        };
        if (locked == null) {
            asks.put(key, ask);
        }
        return actionTile(icon, title, locked != null ? locked : line, GREEN, locked, ask);
    }

    /** The port typed, or 443 when none is: what the field shows when it is empty. */
    private static int number(Field field) {
        try {
            return Integer.parseInt(field.text().strip());
        } catch (NumberFormatException notANumber) {
            return 443;
        }
    }

    /** The answer: on the drawing where it came back, in one coloured line, what was printed folded under. */
    private void show(String key, Reading reading, String printed) {
        answer.setVisible(true);
        answer.setManaged(true);
        output.setText(printed);
        say(Tone.DONE, asked);
        switch (reading) {
            case PING -> {
                ProbeReading.Ping ping = ProbeReading.Ping.parse(printed);
                judge(ping.sentence(), ping.verdict());
                String words = ping.received() == 0 ? t("no answer")
                        : ping.received() < ping.sent() ? ping.received() + "/" + ping.sent()
                        : ms(ping.averageMs());
                map.answered(key, state(ping.verdict()), words);
            }
            case PORT -> {
                ProbeReading.PortState state = ProbeReading.PortState.parse(printed);
                judge(state.word() + "  ·  " + state.meaning(), state.verdict());
                map.answered(key, state(state.verdict()), t(switch (state) {
                    case OPEN -> "answers";
                    case REFUSED -> "refused";
                    case SILENT -> "no answer";
                    case UNREACHABLE -> "unreachable";
                    case NO_NAME -> "no such name";
                    case UNKNOWN -> "unreadable";
                }));
            }
            case ROUTE -> {
                java.util.List<ProbeReading.Hop> hops = ProbeReading.hops(printed);
                boolean stopped = false;
                for (int i = 0; i < hops.size(); i++) {
                    stopped |= ProbeReading.judge(hops, i) == ProbeReading.Verdict.BAD;
                }
                if (hops.isEmpty()) {
                    judge("no hop read", ProbeReading.Verdict.UNKNOWN);
                    map.answered(key, ProbeMap.State.UNKNOWN, "");
                } else {
                    String words = stopped ? "stops before the end"
                            : hops.size() + (hops.size() == 1 ? " hop" : " hops");
                    judge(words, stopped ? ProbeReading.Verdict.BAD : ProbeReading.Verdict.GOOD);
                    map.route(hops, stopped ? ProbeMap.State.BAD : ProbeMap.State.GOOD,
                            stopped ? "" : t(hops.size() == 1 ? "1 hop" : "{0} hops", hops.size()));
                }
            }
            case LOOKUP -> {
                ProbeReading.Lookup lookup = ProbeReading.Lookup.parse(printed);
                judge(lookup.words(), lookup.verdict());
                String time = lookup.time();
                map.answered(key, state(lookup.verdict()), t(lookup.words()) + (time.isEmpty() || lookup.status()
                        .isEmpty() ? "" : "   " + time));
            }
            case OWNER -> {
                WhoisSummary summary = WhoisSummary.parse(printed);
                judge(summary.line(), ProbeReading.Verdict.UNKNOWN);
                String words = summary.empty() ? "" : summary.reserved() ? t("reserved range")
                        : !summary.owner().isEmpty() ? summary.owner() + (summary.country().isEmpty() ? ""
                        : "  " + summary.country()) : summary.countryName();
                map.answered(key, ProbeMap.State.UNKNOWN, words);
            }
        }
    }

    private static ProbeMap.State state(ProbeReading.Verdict verdict) {
        return switch (verdict) {
            case GOOD -> ProbeMap.State.GOOD;
            case SLOW -> ProbeMap.State.SLOW;
            case BAD -> ProbeMap.State.BAD;
            case UNKNOWN -> ProbeMap.State.UNKNOWN;
        };
    }

    private static String ms(double ms) {
        if (ms < 0) {
            return "";
        }
        return (ms < 10 ? String.format(Locale.ROOT, "%.1f", ms) : String.format(Locale.ROOT, "%.0f", ms)) + " ms";
    }

    private void judge(String text, ProbeReading.Verdict how) {
        verdict.setText(lower(text));
        Color colour = switch (how) {
            case GOOD -> GREEN;
            case SLOW -> AMBER;
            case BAD -> RED;
            case UNKNOWN -> Color.web("#d2d2de");
        };
        Worn.style(verdict, "-fx-text-fill: " + hex(colour) + ";");
    }

    /** Only for the previews: a target typed, and answers already in, without a server. */
    void showForPreview(String host, Map<String, String> printed) {
        target.input().setText(host);
        printed.forEach((key, text) -> show(key, readingOf(key), text));
    }

    /** Only for the previews: one question being asked. */
    void askingForPreview(String key) {
        map.asking(key);
    }

    ProbeMap mapForPreview() {
        return map;
    }

    private static Reading readingOf(String key) {
        if (key.startsWith("dns:")) {
            return Reading.LOOKUP;
        }
        return switch (key) {
            case ProbeMap.ROUTE -> Reading.ROUTE;
            case ProbeMap.PORT -> Reading.PORT;
            case ProbeMap.OWNER -> Reading.OWNER;
            default -> Reading.PING;
        };
    }

    private static String lower(String text) {
        return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
