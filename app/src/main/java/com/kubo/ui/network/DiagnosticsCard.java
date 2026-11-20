package com.kubo.ui.network;

import com.kubo.model.network.Identity;
import com.kubo.model.network.ProbeReading;
import com.kubo.model.tools.Tool;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.Set;
import java.util.function.Supplier;

/**
 * Asking the network a question from the server: does the gateway answer, do the resolvers resolve, where does
 * the traffic to somewhere stop, is a port open over there. Each question is a tile; the answer comes under them,
 * in one coloured line first, the route as a chain of hops, and what the tool printed folded below.
 *
 * <p>A tile whose tool the server lacks is locked and says which one under the pointer; the tools button opens
 * the card that adds it.
 */
final class DiagnosticsCard extends KuboCard {

    interface Hands {
        /** Runs one probe and hands back what the server printed. */
        void probe(String title, Supplier<String> command, java.util.function.Consumer<String> done);

        /** Opens the tools card, for the tiles that cannot work yet. */
        void openTools();
    }

    /** How to read what a probe printed. */
    private enum Reading { PING, ROUTE, PORT, RAW }

    private final Set<Tool> tools;
    private final Hands hands;
    private final Label verdict = new Label();
    private final com.kubo.ui.Chain route = new com.kubo.ui.Chain();
    private final TextArea output = new TextArea();
    private final Button showRaw = ghost("what it printed");
    private final VBox answer;
    private String asked = "";

    DiagnosticsCard(Identity identity, Set<Tool> tools, Hands hands, Runnable onClose) {
        super(Glyph.Kind.PULSE, GREEN, "check the server's connection", "ask the network a question, see where it "
                + "stops", onClose);
        this.tools = tools;
        this.hands = hands;
        setPrefWidth(700);

        // Does it answer.
        FlowPane reach = new FlowPane(10, 10);
        String gateway = identity.defaultRoute().map(r -> r.gateway()).orElse("");
        if (!gateway.isBlank()) {
            reach.getChildren().add(probe(Glyph.Kind.LINK, "the gateway", gateway, Tool.PING,
                    () -> com.kubo.tools.ProbeCommands.ping(gateway), "ping the gateway " + gateway, Reading.PING));
        }
        reach.getChildren().add(probe(Glyph.Kind.GLOBE, "the internet", "ping 1.1.1.1", Tool.PING,
                () -> com.kubo.tools.ProbeCommands.ping("1.1.1.1"), "ping 1.1.1.1", Reading.PING));
        section("does it answer", gateway.isBlank() ? "no default route: there is no gateway to try."
                : "the gateway is the first machine outside this one. if it does not answer, nothing else will.",
                reach);

        // The resolvers.
        Field name = Field.text(null, "a name to look up", "example.com");
        name.setMaxWidth(300);
        FlowPane resolvers = new FlowPane(10, 10);
        for (String server : identity.resolvers().servers()) {
            resolvers.getChildren().add(probe(Glyph.Kind.SERVER, "ask " + server, "", Tool.DIG,
                    () -> com.kubo.tools.ProbeCommands.dig(name.text(), server), "ask " + server, Reading.RAW));
        }
        if (identity.resolvers().servers().isEmpty()) {
            resolvers.getChildren().add(probe(Glyph.Kind.SERVER, "the default resolver", "", Tool.DIG,
                    () -> com.kubo.tools.ProbeCommands.dig(name.text(), ""), "ask the default resolver", Reading.RAW));
        }
        section("do the resolvers resolve", "the left panel lists them; this asks each one the name and shows "
                + "the answer.", new VBox(10, name, resolvers));

        // Somewhere else.
        Field target = Field.text(null, "an address or a host name", "");
        Field port = Field.text(null, "443", "");
        port.setPrefWidth(90);
        port.setMaxWidth(90);
        port.setMinWidth(90);
        HBox fields = new HBox(10, target, port);
        HBox.setHgrow(target, Priority.ALWAYS);
        FlowPane elsewhere = new FlowPane(10, 10);
        elsewhere.getChildren().addAll(
                probe(Glyph.Kind.PULSE, "ping", "does it answer", Tool.PING,
                        () -> com.kubo.tools.ProbeCommands.ping(target.text()), "ping " + target.text(), Reading.PING),
                probe(Glyph.Kind.ARROWS, "trace the route", "where it stops", Tool.MTR,
                        () -> com.kubo.tools.ProbeCommands.route(target.text()), "the route", Reading.ROUTE),
                probe(Glyph.Kind.EYE, "who owns it", "whois", Tool.WHOIS,
                        () -> com.kubo.tools.ProbeCommands.whois(target.text()), "who owns it", Reading.RAW),
                probe(Glyph.Kind.PORT, "check the port", "open or not", null,
                        () -> com.kubo.tools.ProbeCommands.checkPort(target.text(), number(port)), "the port",
                        Reading.PORT));
        section("somewhere else", "a refused port means the machine answered and nothing listens there. no answer "
                + "at all means something in between drops it. checking a port needs no tool: bash does it.",
                new VBox(10, fields, elsewhere));

        // The answer.
        verdict.setWrapText(true);
        verdict.setMinHeight(Region.USE_PREF_SIZE);
        verdict.getStyleClass().add("kverdict");
        route.setVisible(false);
        route.setManaged(false);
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
        answer = section("the answer", new VBox(10, verdict, route, showRaw, output));
        answer.setVisible(false);
        answer.setManaged(false);

        secondary("tools", hands::openTools);
    }

    /** A question as a tile; locked, with the missing tool named, when the server cannot ask it. */
    private VBox probe(Glyph.Kind icon, String title, String line, Tool needs, Supplier<String> command,
                       String heading, Reading reading) {
        String locked = needs != null && !tools.contains(needs) ? "needs " + needs.binary()
                + ", which this server does not have: the tools button adds it" : null;
        return actionTile(icon, title, locked != null ? "needs " + needs.binary() : line, GREEN, locked, () -> {
            asked = heading;
            say(Tone.WORKING, "asking: " + heading);
            hands.probe(heading, command, printed -> show(reading, printed));
        });
    }

    private static int number(Field field) {
        try {
            return Integer.parseInt(field.text().strip());
        } catch (NumberFormatException notANumber) {
            return 0;
        }
    }

    /** The answer: a coloured line for what it means, the route as a chain, what was printed folded under. */
    private void show(Reading reading, String printed) {
        answer.setVisible(true);
        answer.setManaged(true);
        output.setText(printed);
        route.setVisible(false);
        route.setManaged(false);
        say(Tone.DONE, asked);
        switch (reading) {
            case PING -> {
                ProbeReading.Ping ping = ProbeReading.Ping.parse(printed);
                judge(ping.sentence(), ping.verdict());
            }
            case PORT -> {
                ProbeReading.PortState state = ProbeReading.PortState.parse(printed);
                judge(state.word() + "  ·  " + state.meaning(), state.verdict());
            }
            case ROUTE -> drawRoute(printed);
            case RAW -> judge(firstLine(printed), ProbeReading.Verdict.UNKNOWN);
        }
    }

    private void judge(String text, ProbeReading.Verdict how) {
        verdict.setText(lower(text));
        Color colour = switch (how) {
            case GOOD -> GREEN;
            case SLOW -> AMBER;
            case BAD -> RED;
            case UNKNOWN -> Color.web("#d2d2de");
        };
        verdict.setStyle("-fx-text-fill: " + hex(colour) + ";");
    }

    /** The trace as a chain: this server, then each hop, red from where nothing answers any more. */
    private void drawRoute(String printed) {
        java.util.List<ProbeReading.Hop> hops = ProbeReading.hops(printed);
        if (hops.isEmpty()) {
            judge("mtr printed no hop kubo could read: what it printed is below", ProbeReading.Verdict.UNKNOWN);
            return;
        }
        java.util.List<com.kubo.ui.Chain.Link> links = new java.util.ArrayList<>();
        links.add(new com.kubo.ui.Chain.Link("from", "this server", "", com.kubo.ui.Chain.State.WORKS, null));
        boolean stopped = false;
        for (int i = 0; i < hops.size(); i++) {
            ProbeReading.Hop hop = hops.get(i);
            ProbeReading.Verdict judged = ProbeReading.judge(hops, i);
            if (judged == ProbeReading.Verdict.BAD) {
                links.add(new com.kubo.ui.Chain.Link("hop " + hop.number(), "no answer", ProbeReading.note(hops, i),
                        com.kubo.ui.Chain.State.BROKEN, null));
                stopped = true;
                break;
            }
            links.add(new com.kubo.ui.Chain.Link("hop " + hop.number(), hop.silent() ? "a quiet router" : hop.host(),
                    ProbeReading.note(hops, i), switch (judged) {
                        case GOOD -> com.kubo.ui.Chain.State.WORKS;
                        case SLOW -> com.kubo.ui.Chain.State.WARNS;
                        default -> com.kubo.ui.Chain.State.UNKNOWN;
                    }, null));
        }
        route.setLinks(links);
        route.setVisible(true);
        route.setManaged(true);
        judge(stopped ? "it stops before it gets there: the hop above the red one is the last that answered"
                : "it gets there, in " + hops.size() + (hops.size() == 1 ? " hop" : " hops"),
                stopped ? ProbeReading.Verdict.BAD : ProbeReading.Verdict.GOOD);
    }

    /** Only for the previews: an answer already in, without a server. */
    void showForPreview(String title, boolean trace, String printed) {
        asked = title.toLowerCase(java.util.Locale.ROOT);
        show(trace ? Reading.ROUTE : Reading.PING, printed);
    }

    private static String firstLine(String text) {
        return text == null ? "" : text.strip().lines().findFirst().orElse("");
    }

    private static String lower(String text) {
        return text.isEmpty() ? text : Character.toLowerCase(text.charAt(0)) + text.substring(1);
    }
}
