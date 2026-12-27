package com.kubo.ui.network;

import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.PortNames;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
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
 * <p>Writing is offered for UFW only. Kubo reads firewalld, nftables and iptables; editing those safely means
 * zones and chains it does not model.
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
        boolean writable = firewall.kind() == Firewall.Kind.UFW;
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
            add(line(firewall.isEnforcing() ? "no rule" : "off: rules unreadable"));
        } else if (there) {
            List<Firewall.RuleGroup> groups = firewall.grouped();
            VBox rows = new VBox(6);
            for (Firewall.RuleGroup group : groups) {
                rows.getChildren().add(row(group, writable));
            }
            section("rules  " + groups.size(), rows);
        }
        if (writable) {
            section("add a rule", ruleForm());
        } else if (there && firewall.isKnown()) {
            add(locked("ufw only", null));
        }
    }

    private static String state(Firewall firewall) {
        return switch (firewall.shortState()) {
            case "ON" -> "on";
            case "OFF" -> "off";
            case "NONE" -> "not installed";
            default -> "not readable";
        };
    }

    private String subtitle() {
        if (!firewall.defaults().known()) {
            return state(firewall);
        }
        return state(firewall) + "  ·  default in " + firewall.defaults().incoming().toLowerCase(Locale.ROOT)
                + ", out " + firewall.defaults().outgoing().toLowerCase(Locale.ROOT);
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
            tiles.getChildren().add(stateTile(open ? Glyph.Kind.GLOBE : Glyph.Kind.SHIELD_CHECK, "coming in",
                    open ? "allowed" : defaults.incoming().toLowerCase(Locale.ROOT), open ? RED : GREEN));
            tiles.getChildren().add(stateTile(Glyph.Kind.ARROWS, "going out", defaults.outgoing()
                    .toLowerCase(Locale.ROOT), GREY));
        }
        if (firewall.canBeSwitched() && firewall.isKnown()) {
            boolean on = firewall.isEnforcing();
            String locked = writable ? null : "ufw only";
            VBox tile = actionTile(on ? Glyph.Kind.CROSS : Glyph.Kind.SHIELD_CHECK, on ? "switch off"
                    : "switch on", "", on ? RED : GREEN, locked,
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
        value.setStyle("-fx-text-fill: " + hex(colour) + ";");
        value.setWrapText(true);
        value.setMaxWidth(220);
        HBox top = new HBox(8, Glyph.of(icon, 15, colour), name);
        top.setAlignment(Pos.CENTER_LEFT);
        VBox tile = new VBox(5, top, value);
        tile.getStyleClass().add("ktile");
        tile.setStyle("-fx-padding: 9 12 10 11; -fx-border-color: " + rgba(colour, 0.35) + "; -fx-background-color: "
                + rgba(colour, 0.05) + ";");
        return tile;
    }

    /** One decision: the port or name, what it means, who it lets in or keeps out, and the bin. */
    private HBox row(Firewall.RuleGroup group, boolean writable) {
        FirewallRule rule = group.rule();
        boolean through = rule.action().letsThrough();
        Color colour = through ? GREEN : RED;
        Label to = mono(bare(rule.to()));
        String meaning = meaning(rule);
        VBox words = new VBox(2, to, line((meaning.isEmpty() ? "" : meaning + "  ·  ") + group.families()));
        words.setMinWidth(170);
        words.setPrefWidth(220);
        Label verb = pill(rule.action().name().toLowerCase(Locale.ROOT), colour);
        String source = rule.source();
        boolean anywhere = source.isEmpty() || source.toLowerCase(Locale.ROOT).startsWith("anywhere");
        Label from = pill(anywhere ? "anywhere" : source, anywhere ? (through ? AMBER : GREY) : NetworkTree.SAPPHIRE);
        HBox who = new HBox(8, line("from"), from);
        who.setAlignment(Pos.CENTER_LEFT);
        java.time.Instant until = rule.expiresAt();
        if (until != null) {
            long minutes = Math.max(0, java.time.Duration.between(java.time.Instant.now(), until).toMinutes());
            who.getChildren().add(new HBox(5, Glyph.of(Glyph.Kind.CLOCK, 12, AMBER), line(minutes >= 60
                    ? (minutes / 60) + " h " + (minutes % 60) + " min left" : minutes + " min left")) {{
                        setAlignment(Pos.CENTER_LEFT); }});
        }
        Region gap = new Region();
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox row = new HBox(12, Glyph.of(through ? Glyph.Kind.PORT : Glyph.Kind.LOCK, 15, colour), words, verb, who,
                gap);
        if (writable) {
            Button bin = new Button();
            bin.setGraphic(Glyph.of(Glyph.Kind.TRASH, 13, RED));
            bin.getStyleClass().add("kicon-button");
            bin.setTooltip(new Tooltip("delete this rule"));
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
        row.setStyle("-fx-padding: 6 8 6 10; -fx-background-color: rgba(255, 255, 255, 0.02); -fx-border-color: "
                + "transparent transparent transparent " + rgba(colour, 0.7) + "; -fx-border-width: 0 0 0 2;");
        return row;
    }

    /** A rule for one address: let it in, or keep it out, on a port and a protocol. */
    private VBox ruleForm() {
        Field source = Field.text("from", "203.0.113.9", "");
        Field port = Field.text("port", "5432", "");
        port.setPrefWidth(110);
        port.setMaxWidth(110);
        port.setMinWidth(110);
        HBox fields = new HBox(10, source, port);
        HBox.setHgrow(source, Priority.ALWAYS);
        Runnable[] draw = {() -> { }};
        Choice<Verb> verb = new Choice<>(List.of(
                new Option<>(Verb.ALLOW, Glyph.Kind.SHIELD_CHECK, "let it in", "only from there", GREEN),
                new Option<>(Verb.DENY, Glyph.Kind.LOCK, "keep it out", "from there, or everyone", RED)),
                Verb.ALLOW, chosen -> draw[0].run());
        Choice<Protocol> protocol = new Choice<>(List.of(
                new Option<>(Protocol.TCP, Glyph.Kind.PORT, "tcp", "web, databases, ssh", CYAN),
                new Option<>(Protocol.UDP, Glyph.Kind.PORT, "udp", "dns, vpn, games", VIOLET)),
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
        Button add = smallQuiet("add the rule", () -> submit(source, port, verb.chosen(), protocol.chosen()));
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
            port.say("1 to 65535", false);
            return;
        }
        port.say("", true);
        String from = source.text().strip();
        String proto = protocol.name().toLowerCase(Locale.ROOT);
        if (verb == Verb.DENY) {
            working("keeping " + number + "/" + proto + " out" + (from.isEmpty() ? "" : " for " + from));
            hands.denyFrom(from, number, protocol);
        } else if (from.isEmpty()) {
            source.say("an address", false);
        } else {
            source.say("", true);
            working("letting " + from + " in on " + number + "/" + proto);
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
            working(on ? "switching it on" : "switching it off");
            hands.setOn(on);
            return;
        }
        Button anyway = smallDanger(on ? "switch it on anyway" : "switch it off anyway", () -> {
            working(on ? "switching it on" : "switching it off");
            hands.setOn(on);
        });
        confirm(on ? "may lock you out" : "stops all filtering", warning.reason(),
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
            working("deleting " + bare(group.rule().to()) + (lockout.reason().isEmpty() ? ""
                    : ": " + lower(lockout.reason())));
            hands.delete(group);
            return;
        }
        Button anyway = smallDanger("delete it anyway", () -> {
            working("deleting " + bare(group.rule().to()));
            hands.delete(group);
        });
        confirm("this rule lets ssh in", lockout.reason(), String.valueOf(sshPort), anyway);
    }

    /** The red box at the top: what is about to happen, why it matters, and the word that lets it. */
    private void confirm(String title, String reason, String word, Button anyway) {
        Label heading = new Label(title);
        heading.getStyleClass().add("ktile-title");
        heading.setStyle("-fx-text-fill: " + hex(RED) + ";");
        Label why = line(lower(reason));
        why.setStyle("-fx-text-fill: #e8b4be;");
        Field typed = typedGuard(word, anyway);
        HBox.setHgrow(typed, Priority.ALWAYS);
        Button keep = smallQuiet("leave it", () -> {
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
