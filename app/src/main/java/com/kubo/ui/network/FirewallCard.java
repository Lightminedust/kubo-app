package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.PortNames;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.look.Worn;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * Every firewall rule, what happens to what no rule names, and the edits the map cannot make: a rule for one
 * source address, a refusal, the removal of any rule, and the switch itself.
 *
 * <p>UFW writes most rules twice, once per address family, so eleven lines are six decisions. They are shown as
 * six, with the families beside each, and deleting one deletes both halves. Deleting the rule that lets SSH in is
 * the one click here that can cost the server: Kubo knows which port it came in on, and asks for it typed back.
 *
 * <p>Writing is offered for UFW and firewalld. Kubo reads nftables and iptables; editing those safely means chains it
 * does not model.
 */
final class FirewallCard extends KuboCard {

    interface Hands {
        void allowFrom(String source, int port, Protocol protocol);

        /** Refuses a port, to one source or, with an empty source, to everyone. */
        void denyFrom(String source, int port, Protocol protocol);

        /** Deletes both halves of a rule. */
        void delete(Firewall.RuleGroup group);

        /** Switches the whole firewall on or off. */
        void setOn(boolean on);
    }

    private enum Verb { ALLOW, DENY }

    private final Firewall firewall;
    private final Hands hands;
    private final int sshPort;
    private final boolean behind;
    private final VBox confirmBox = new VBox(10);
    private final FirewallFlow flow;
    private final List<Button> busyButtons = new ArrayList<>();
    private boolean busy;

    /**
     * @param hostname  what the server is called on the network map
     * @param sshPort   the port Kubo's own connection came in on, which is what a lockout would close
     * @param endpoints every port the server listens on, for what answers behind each door
     * @param edge      what is in front of the server: the internet itself, or the router of a house
     */
    FirewallCard(Firewall firewall, String hostname, Hands hands, int sshPort, List<Endpoint> endpoints, Edge edge,
                 Runnable onClose) {
        super(Glyph.Kind.SHIELD, firewall.isEnforcing() ? GREEN : firewall.isKnown() ? RED : GREY,
                firewall.kind() == Firewall.Kind.NONE ? state(firewall) : firewall.title().toLowerCase(Locale.ROOT),
                "", onClose);
        this.firewall = firewall;
        this.hands = hands;
        this.sshPort = sshPort;
        this.behind = edge.behind();
        setPrefWidth(720);
        boolean writable = firewall.takesRules();
        // With no firewall to name, how it is doing is the title already.
        boolean there = firewall.kind() != Firewall.Kind.NONE;
        setSubtitle(there ? subtitle() : "");

        flow = new FirewallFlow(firewall, hostname, sshPort, endpoints, edge);
        if (firewall.isKnown()) {
            pin(flow);
        }

        confirmBox.getStyleClass().add("kdanger");
        show(confirmBox, false);
        add(confirmBox);

        if (firewall.defaults().known() || firewall.canBeSwitched() && firewall.isKnown()) {
            add(door(writable));
        }

        if (!firewall.isKnown()) {
            add(line(lower(firewall.problem())));
        } else if (there && firewall.rules().isEmpty()) {
            // Two different things: a firewall enforcing nothing, and one switched off that shows nobody its rules.
            add(line(firewall.isEnforcing() ? t("no rule") : t("off: rules unreadable")));
        } else if (there) {
            // What everybody meets, then what is for those who come by another way.
            List<Firewall.RuleGroup> groups = firewall.grouped().stream()
                    .sorted(java.util.Comparator.comparing(group -> !group.rule().place().outside())).toList();
            VBox rows = new VBox(6);
            for (Firewall.RuleGroup group : groups) {
                rows.getChildren().add(row(group, writable));
            }
            section(t("rules") + "  " + groups.size(), rows);
        }
        if (writable) {
            section(t("add a rule"), ruleForm());
        } else if (there && firewall.isKnown()) {
            add(locked(t("read only"), null));
        }
    }

    private static String state(Firewall firewall) {
        return switch (firewall.shortState()) {
            case "ON" -> Words.context("firewall", "on");
            case "OFF" -> Words.context("firewall", "off");
            case "NONE" -> t("not installed");
            default -> t("not readable");
        };
    }

    private String subtitle() {
        if (!firewall.defaults().known()) {
            return state(firewall);
        }
        return t("{0}  ·  default in {1}, out {2}", state(firewall), told(firewall.defaults().incoming()),
                told(firewall.defaults().outgoing()));
    }

    /** What is done with what comes. A word Kubo does not know stays as the server wrote it. */
    private static String told(String action) {
        String word = action.toLowerCase(Locale.ROOT);
        return switch (word) {
            case "allow" -> Words.context("rule", "allow");
            case "accept" -> Words.context("rule", "accept");
            case "deny" -> Words.context("rule", "deny");
            case "drop" -> Words.context("rule", "drop");
            case "reject" -> Words.context("rule", "reject");
            case "limit" -> Words.context("rule", "limit");
            default -> word;
        };
    }

    /** What a rule is about: a port, a name, or every port when it names none. */
    private static String about(FirewallRule rule) {
        String to = bare(rule.to());
        return to.equalsIgnoreCase("Anywhere") ? t("every port") : to;
    }

    /** After a change: how it went, said at the bottom; a working line until then. */
    void report(String trouble, String done) {
        busy = false;
        flow.pending(null);
        busyButtons.forEach(button -> button.setDisable(false));
        if (trouble == null) {
            say(Tone.DONE, lower(done));
        } else {
            say(Tone.PROBLEM, lower(trouble));
        }
    }

    /** Something was sent: the line says what, and nothing else can be clicked until it answers. */
    private void working(String what) {
        busy = true;
        busyButtons.forEach(button -> button.setDisable(true));
        show(confirmBox, false);
        say(Tone.WORKING, what);
    }

    /**
     * What happens to everything no rule names, which is half of what a firewall does, and the switch: two tiles
     * for the two directions, and a third that turns the whole thing on or off.
     */
    private HBox door(boolean writable) {
        HBox tiles = new HBox(10);
        tiles.setAlignment(Pos.CENTER_LEFT);
        if (firewall.defaults().known()) {
            Firewall.Defaults defaults = firewall.defaults();
            boolean open = defaults.letsEverythingIn();
            tiles.getChildren().add(stateTile(open ? Glyph.Kind.GLOBE : Glyph.Kind.SHIELD_CHECK,
                    Words.context("rule", "coming in"), open ? t("allowed") : told(defaults.incoming()), open ? RED : GREEN));
            tiles.getChildren().add(stateTile(Glyph.Kind.ARROWS, Words.context("rule", "going out"),
                    told(defaults.outgoing()), GREY));
        }
        if (firewall.canBeSwitched() && firewall.isKnown()) {
            boolean on = firewall.isEnforcing();
            String locked = writable ? null : t("read only");
            VBox tile = actionTile(on ? Glyph.Kind.CROSS : Glyph.Kind.SHIELD_CHECK, on ? t("switch off")
                    : t("switch on"), "", on ? RED : GREEN, locked,
                    () -> {
                        if (!busy) {
                            askToSwitch(!on);
                        }
                    });
            tile.setOnMouseEntered(event -> {
                if (!confirmBox.isVisible()) {
                    flow.pending(new FirewallFlow.Switching(!on));
                }
            });
            tile.setOnMouseExited(event -> {
                if (!confirmBox.isVisible()) {
                    flow.pending(null);
                }
            });
            tiles.getChildren().add(tile);
        }
        return tiles;
    }

    private static VBox stateTile(Glyph.Kind icon, String title, String line, Color colour) {
        Label name = new Label(title);
        name.getStyleClass().add("ktile-line");
        Label value = new Label(line);
        value.getStyleClass().add("ktile-title");
        Worn.style(value, "-fx-text-fill: " + hex(colour) + ";");
        value.setWrapText(true);
        value.setMaxWidth(220);
        HBox top = new HBox(8, Glyph.of(icon, 15, colour), name);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox tile = new VBox(5, top, value);
        tile.getStyleClass().add("ktile");
        Worn.style(tile, "-fx-padding: 9 12 10 11; -fx-border-color: " + rgba(colour, 0.35) + "; -fx-background-color: "
                + rgba(colour, 0.05) + ";");
        return tile;
    }

    /** One decision: the port or name, what it means, who it lets in or keeps out, and the bin. */
    private HBox row(Firewall.RuleGroup group, boolean writable) {
        FirewallRule rule = group.rule();
        boolean through = rule.action().letsThrough();
        Color colour = through ? GREEN : RED;
        Label to = mono(about(rule));
        String meaning = meaning(rule);
        VBox words = new VBox(2, to, line((meaning.isEmpty() ? "" : meaning + "  ·  ") + group.families()));
        words.setMinWidth(170);
        words.setPrefWidth(220);
        String done = told(rule.action().name());
        Label verb = pill(switch (rule.place().way()) {
            case IN -> done;
            case OUT -> Words.context("rule", "{0} out", done);
            case THROUGH -> Words.context("rule", "{0} through", done);
        }, colour);
        boolean anywhere = rule.whom().isEmpty();
        Label from = pill(anywhere ? t("anywhere") : rule.whom(), anywhere ? (through ? AMBER : GREY) : NetworkTree.SAPPHIRE);
        HBox who = new HBox(8, line(!rule.comesIn() ? t("to") : anywhere || !rule.anySource() ? t("from") : t("by")), from);
        who.setAlignment(Pos.CENTER_LEFT);
        java.time.Instant until = rule.expiresAt();
        if (until != null) {
            long minutes = Math.max(0, java.time.Duration.between(java.time.Instant.now(), until).toMinutes());
            who.getChildren().add(new HBox(5, Glyph.of(Glyph.Kind.CLOCK, 12, AMBER), line(minutes >= 60
                    ? t("{0} h {1} min left", minutes / 60, minutes % 60) : t("{0} min left", minutes))) {{
                        setAlignment(Pos.CENTER_LEFT); }});
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(12, Glyph.of(through ? Glyph.Kind.PORT : Glyph.Kind.LOCK, 15, colour), words, verb, who,
                gap);
        if (writable && (rule.place().zone().isEmpty() || !rule.place().element().isEmpty())) {
            Button bin = new Button();
            bin.setGraphic(Glyph.of(Glyph.Kind.TRASH, 13, RED));
            bin.getStyleClass().add("kicon-button");
            bin.setTooltip(new Tooltip(t("delete this rule")));
            bin.setOnAction(event -> askToDelete(group));
            bin.setOnMouseEntered(event -> {
                if (!confirmBox.isVisible()) {
                    flow.pending(new FirewallFlow.Removing(group));
                }
            });
            bin.setOnMouseExited(event -> {
                if (!confirmBox.isVisible()) {
                    flow.pending(null);
                }
            });
            busyButtons.add(bin);
            row.getChildren().add(bin);
        }
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("krow");
        Worn.style(row, "-fx-padding: 6 8 6 10; -fx-background-color: rgba(255, 255, 255, 0.02); -fx-border-color: "
                + "transparent transparent transparent " + rgba(colour, 0.7) + "; -fx-border-width: 0 0 0 2;");
        return row;
    }

    /** A rule for one address: let it in, or keep it out, on a port and a protocol. */
    private VBox ruleForm() {
        Field source = Field.text(t("from"), "203.0.113.9", "");
        Field port = Field.text(t("port"), "5432", "");
        port.setPrefWidth(110);
        port.setMaxWidth(110);
        port.setMinWidth(110);
        HBox fields = new HBox(10, source, port);
        HBox.setHgrow(source, Priority.ALWAYS);
        Runnable[] draw = {() -> { }};
        Choice<Verb> verb = new Choice<>(List.of(
                new Option<>(Verb.ALLOW, Glyph.Kind.SHIELD_CHECK, t("let it in"), t("only from there"), GREEN),
                new Option<>(Verb.DENY, Glyph.Kind.LOCK, t("keep it out"), t("from there, or everyone"), RED)),
                Verb.ALLOW, chosen -> draw[0].run());
        Choice<Protocol> protocol = new Choice<>(List.of(
                new Option<>(Protocol.TCP, Glyph.Kind.PORT, "tcp", t("web, databases, ssh"), CYAN),
                new Option<>(Protocol.UDP, Glyph.Kind.PORT, "udp", t("dns, vpn, games"), VIOLET)),
                Protocol.TCP, chosen -> draw[0].run());
        // What the rule would do, drawn as a dashed lane while it is being typed.
        draw[0] = () -> {
            if (confirmBox.isVisible()) {
                return;
            }
            int number;
            try {
                number = Integer.parseInt(port.text().strip());
            } catch (NumberFormatException e) {
                number = 0;
            }
            flow.pending(number < 1 || number > 65535 ? null : new FirewallFlow.Adding(verb.chosen() == Verb.ALLOW,
                    source.text().strip(), number, protocol.chosen().name().toLowerCase(Locale.ROOT)));
        };
        source.input().textProperty().addListener((observable, before, now) -> draw[0].run());
        port.input().textProperty().addListener((observable, before, now) -> draw[0].run());
        HBox choices = new HBox(10, verb, protocol);
        Button add = smallQuiet(t("add the rule"), () -> submit(source, port, verb.chosen(), protocol.chosen()));
        busyButtons.add(add);
        HBox go = new HBox(add);
        go.setAlignment(Pos.CENTER_RIGHT);
        return new VBox(12, choices, fields, go);
    }

    private void submit(Field source, Field port, Verb verb, Protocol protocol) {
        int number;
        try {
            number = Integer.parseInt(port.text().strip());
        } catch (NumberFormatException e) {
            number = 0;
        }
        if (number < 1 || number > 65535) {
            port.say(t("1 to 65535"), false);
            return;
        }
        port.say("", true);
        String from = source.text().strip();
        String proto = protocol.name().toLowerCase(Locale.ROOT);
        if (verb == Verb.DENY) {
            working(from.isEmpty() ? t("keeping {0} out", number + "/" + proto) : t("keeping {0} out for {1}", number + "/" + proto, from));
            hands.denyFrom(from, number, protocol);
        } else if (from.isEmpty()) {
            source.say(t("an address"), false);
        } else {
            source.say("", true);
            working(t("letting {0} in on {1}", from, number + "/" + proto));
            hands.allowFrom(from, number, protocol);
        }
    }

    /** What a rule's destination is, in words: "ssh · 22", "http", or nothing when Kubo has no name for it. */
    static String meaning(FirewallRule rule) {
        if (rule.ports().isEmpty()) {
            return "";
        }
        String numbers = rule.ports().stream().map(String::valueOf).collect(Collectors.joining(", "));
        String names = rule.ports().stream().map(PortNames::of).filter(name -> !name.isEmpty()).distinct()
                .map(name -> name.toLowerCase(Locale.ROOT)).collect(Collectors.joining(", "));
        boolean written = bare(rule.to()).replaceAll("[^0-9,]", "").equals(numbers.replace(" ", ""));
        // A rule written as "443" does not need "443" said again; one written as "OpenSSH" does.
        if (written) {
            return names;
        }
        return names.isEmpty() ? numbers : names + "  ·  " + numbers;
    }

    /**
     * Asks before switching, in whichever direction has something to warn about. Switching off always has;
     * switching on has when nothing lets SSH through, which is the question UFW asks itself and Kubo skips with
     * {@code --force}: asking it here is what makes skipping it acceptable.
     */
    private void askToSwitch(boolean on) {
        Firewall.Lockout warning = on ? firewall.ifSwitchedOn(sshPort) : firewall.ifSwitchedOff(behind);
        flow.pending(new FirewallFlow.Switching(on));
        if (!warning.risky()) {
            working(on ? t("switching it on") : t("switching it off"));
            hands.setOn(on);
            return;
        }
        Button anyway = smallDanger(on ? t("switch it on anyway") : t("switch it off anyway"), () -> {
            working(on ? t("switching it on") : t("switching it off"));
            hands.setOn(on);
        });
        confirm(on ? t("may lock you out") : t("stops all filtering"), warning.reason(),
                on ? "on" : "off", anyway);
    }

    /** Only for the previews: the confirmation as it looks when the switch is about to be thrown. */
    void askToSwitchForPreview(boolean on) {
        askToSwitch(on);
    }

    private void askToDelete(Firewall.RuleGroup group) {
        if (busy) {
            return;
        }
        Firewall.Lockout lockout = firewall.ifDeleted(group, sshPort);
        flow.pending(new FirewallFlow.Removing(group));
        if (!lockout.risky()) {
            String what = t("deleting the rule on {0}", about(group.rule()));
            working(lockout.reason().isEmpty() ? what : t("{0}: {1}", what, lower(lockout.reason())));
            hands.delete(group);
            return;
        }
        Button anyway = smallDanger(t("delete it anyway"), () -> {
            working(t("deleting the rule on {0}", about(group.rule())));
            hands.delete(group);
        });
        confirm(t("this rule lets ssh in"), lockout.reason(), String.valueOf(sshPort), anyway);
    }

    /** The red box at the top: what is about to happen, why it matters, and the word that lets it. */
    private void confirm(String title, String reason, String word, Button anyway) {
        Label heading = new Label(title);
        heading.getStyleClass().add("ktile-title");
        Worn.style(heading, "-fx-text-fill: " + hex(RED) + ";");
        Label why = line(lower(reason));
        Worn.style(why, "-fx-text-fill: #e8b4be;");
        Field typed = typedGuard(word, anyway);
        HBox.setHgrow(typed, Priority.ALWAYS);
        Button keep = smallQuiet(Words.context("rule", "leave it"), () -> {
            show(confirmBox, false);
            flow.pending(null);
        });
        HBox line = new HBox(10, typed, anyway, keep);
        line.setAlignment(Pos.BOTTOM_LEFT);
        HBox head = new HBox(8, Glyph.of(Glyph.Kind.SHIELD, 15, RED), heading);
        head.setAlignment(Pos.CENTER_LEFT);
        confirmBox.getChildren().setAll(head, why, line);
        show(confirmBox, true);
        javafx.application.Platform.runLater(() -> typed.input().requestFocus());
    }

    /** Only for the previews: the drawing frozen, and a rule being typed into the form. */
    FirewallFlow flowForPreview() {
        return flow;
    }

    /** Only for the previews: the confirmation, as it looks when SSH hangs on the rule. */
    void askForPreview(String to) {
        firewall.grouped().stream().filter(group -> group.rule().to().equals(to)).findFirst()
                .ifPresent(this::askToDelete);
    }

    private static void show(javafx.scene.Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    static String bare(String text) {
        int hash = text.indexOf('#');
        return (hash >= 0 ? text.substring(0, hash) : text).replace("(v6)", "").strip();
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
