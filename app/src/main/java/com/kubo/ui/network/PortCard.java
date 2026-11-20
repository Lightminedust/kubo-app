package com.kubo.ui.network;

import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.network.GuardCommands;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.LiveTimer;
import javafx.application.Platform;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.scene.text.TextAlignment;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * A port at the firewall: open to everyone, open only to addresses you trust, or blocked; for good, or for a few
 * hours and then closed by itself.
 *
 * <p>The drawing on top is the answer before it is sent: the internet, the firewall, the port, and what passes.
 * It changes with every choice. What is sent is one of the firewall's own fixed commands, each address checked
 * against a strict pattern first. Blocking the port this connection came in on, for everyone, is refused here.
 */
final class PortCard extends KuboCard {

    /** What the rule does. */
    enum Mode { OPEN, TRUSTED, BLOCK }

    /** What the screen does with the answer. */
    interface Hands {
        /**
         * @param sources the addresses, empty for everyone
         * @param until   when it closes by itself, or null to stay
         * @param done    told why it failed, or null once it worked
         */
        void apply(Mode mode, int port, Protocol protocol, List<String> sources, Instant until, Consumer<String> done);

        /** The address this computer reaches the server from, or empty. Answers on the UI thread. */
        void clientAddress(Consumer<String> done);
    }

    static final Color SAPPHIRE = NetworkTree.SAPPHIRE;
    private static final List<Integer> HOURS = List.of(0, 1, 2, 8, 24);

    private final int sshPort;
    private final String service;
    private final Hands hands;
    private final Field portField;
    private final Choice<Protocol> protocolChoice;
    private final Choice<Mode> modeChoice;
    private final Choice<Integer> hoursChoice;
    private final List<String> sources = new ArrayList<>();
    private final FlowPane sourceChips = new FlowPane(8, 8);
    private final FlowPane suggestions = new FlowPane(8, 8);
    private final Field addressField = Field.text(null, "an address or a network: 203.0.113.5, 10.0.0.0/8", "");
    private final VBox whoSection;
    private final VBox howLongSection;
    private final Diagram diagram = new Diagram();

    /**
     * @param open    true to start on opening, false on blocking
     * @param service what listens on the port, for the drawing, or empty
     */
    PortCard(boolean open, int port, Protocol protocol, int sshPort, String service, String currentHost, Hands hands,
             Runnable onClose) {
        super(Glyph.Kind.SHIELD, SAPPHIRE, "a port at the firewall", "who may reach it, and for how long", onClose);
        this.sshPort = sshPort;
        this.service = service == null ? "" : service;
        this.hands = hands;

        add(diagram);

        modeChoice = new Choice<>(List.of(
                new Option<>(Mode.OPEN, Glyph.Kind.GLOBE, "everyone", "the whole internet", AMBER),
                new Option<>(Mode.TRUSTED, Glyph.Kind.SHIELD_CHECK, "trusted only", "the addresses you name", SAPPHIRE),
                new Option<>(Mode.BLOCK, Glyph.Kind.CROSS, "block", "turned away", RED)),
                open ? Mode.OPEN : Mode.BLOCK, mode -> refresh());
        section("who gets in", "open lets the whole internet reach the port. trusted lets in only the addresses you "
                + "name: your computer, your other servers. block turns them away.", modeChoice);

        portField = Field.text(null, "8080", port > 0 ? String.valueOf(port) : "");
        portField.setPrefWidth(120);
        portField.setMaxWidth(120);
        portField.setMinWidth(120);
        protocolChoice = new Choice<>(List.of(
                new Option<>(Protocol.TCP, Glyph.Kind.LINK, "tcp", "", CYAN),
                new Option<>(Protocol.UDP, Glyph.Kind.PULSE, "udp", "", CYAN)),
                protocol == null ? Protocol.TCP : protocol, value -> refresh());
        HBox portRow = new HBox(12, portField, protocolChoice);
        portRow.setAlignment(Pos.TOP_LEFT);
        portField.input().textProperty().addListener((observable, before, now) -> refresh());
        section("port", portRow);

        // Who: this computer, the other servers kubo knows, or an address typed.
        addressField.setPrefWidth(320);
        Button add = ghost("add");
        add.setGraphic(Glyph.of(Glyph.Kind.PLUS, 11, SAPPHIRE));
        add.setOnAction(event -> addTyped());
        ((javafx.scene.control.TextField) addressField.input()).setOnAction(event -> addTyped());
        HBox typed = new HBox(10, addressField, add);
        typed.setAlignment(Pos.TOP_LEFT);
        whoSection = section("which addresses", "an address, or a network written with its size: 10.0.0.0/8 is "
                + "every address starting with 10. a name is turned into its address on this computer first.",
                new VBox(10, sourceChips, suggestions, typed));
        hands.clientAddress(address -> {
            if (!address.isEmpty()) {
                suggestions.getChildren().add(0, suggestion(Glyph.Kind.LAPTOP, "this computer", address, address));
            }
        });
        suggestKnownServers(currentHost);

        hoursChoice = new Choice<>(List.of(
                new Option<>(0, Glyph.Kind.LOCK, "always", "until removed", GREY),
                new Option<>(1, Glyph.Kind.CLOCK, "1 hour", "", SAPPHIRE),
                new Option<>(2, Glyph.Kind.CLOCK, "2 hours", "", SAPPHIRE),
                new Option<>(8, Glyph.Kind.CLOCK, "8 hours", "", SAPPHIRE),
                new Option<>(24, Glyph.Kind.CLOCK, "1 day", "", SAPPHIRE)), 0, value -> refresh());
        howLongSection = section("how long", "for a time, systemd closes it by itself when the time is up. if the "
                + "server restarts before, kubo closes it the next time it reads the firewall.", hoursChoice);

        primary("open it", this::send);
        secondary("cancel", onClose);
        refresh();
    }

    // The addresses

    private void addTyped() {
        String typed = addressField.text().strip();
        if (typed.isEmpty()) {
            return;
        }
        if (looksLikeAddress(typed)) {
            addSource(typed);
            addressField.input().clear();
            return;
        }
        // A name: turned into its address here, the way a person means it.
        addressField.say("looking up " + typed + "…", true);
        Thread lookup = new Thread(() -> {
            String found;
            try {
                found = java.net.InetAddress.getByName(typed).getHostAddress();
            } catch (java.io.IOException | RuntimeException e) {
                found = null;
            }
            String address = found;
            Platform.runLater(() -> {
                if (address == null || !looksLikeAddress(address)) {
                    addressField.say(typed + " is neither an address nor a name this computer can find", false);
                    return;
                }
                addressField.say("", true);
                addressField.input().clear();
                addSource(address);
            });
        }, "kubo-lookup");
        lookup.setDaemon(true);
        lookup.start();
    }

    private static boolean looksLikeAddress(String text) {
        try {
            GuardCommands.checkedAddress(text);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void addSource(String address) {
        if (!sources.contains(address)) {
            sources.add(address);
        }
        if (modeChoice.chosen() == Mode.OPEN) {
            modeChoice.pick(Mode.TRUSTED, false);
        }
        refresh();
    }

    /** One address chosen: a chip with its sign, its address, and a cross to take it off. */
    private HBox sourceChip(String address) {
        Label words = new Label(address);
        words.getStyleClass().add("ktile-title");
        Button remove = new Button();
        remove.setGraphic(Glyph.of(Glyph.Kind.CROSS, 9, GREY));
        remove.getStyleClass().add("kcard-close");
        remove.setOnAction(event -> {
            sources.remove(address);
            refresh();
        });
        HBox chip = new HBox(8, Glyph.of(Glyph.Kind.SHIELD_CHECK, 13, SAPPHIRE), words, remove);
        chip.setAlignment(Pos.CENTER_LEFT);
        chip.getStyleClass().add("ksource");
        return chip;
    }

    /** A machine kubo knows, offered with its address: one click adds it. */
    private VBox suggestion(Glyph.Kind icon, String name, String address, String add) {
        Label title = new Label(name);
        title.getStyleClass().add("ktile-title");
        title.setMnemonicParsing(false);
        Label line = new Label(address);
        line.getStyleClass().add("ktile-line");
        VBox tile = new VBox(3, new HBox(8, Glyph.of(icon, 15, SAPPHIRE), title), line);
        tile.getStyleClass().add("ktile");
        tile.setPadding(new javafx.geometry.Insets(8, 12, 8, 11));
        tile.setCursor(javafx.scene.Cursor.HAND);
        tile.setOnMouseClicked(event -> addSource(add));
        return tile;
    }

    /** The other servers of the saved sessions, each as the address its name stands for. */
    private void suggestKnownServers(String currentHost) {
        List<com.kubo.connection.SavedSession> sessions;
        try {
            sessions = com.kubo.connection.SessionStore.standard().list();
        } catch (RuntimeException e) {
            return;
        }
        java.util.Set<String> hosts = new java.util.LinkedHashSet<>();
        for (com.kubo.connection.SavedSession session : sessions) {
            if (!session.host().equalsIgnoreCase(currentHost)) {
                hosts.add(session.host());
            }
        }
        for (String host : hosts.stream().limit(6).toList()) {
            Thread lookup = new Thread(() -> {
                String address;
                try {
                    address = java.net.InetAddress.getByName(host).getHostAddress();
                } catch (java.io.IOException | RuntimeException e) {
                    return;
                }
                if (!looksLikeAddress(address)) {
                    return;
                }
                Platform.runLater(() -> suggestions.getChildren().add(suggestion(Glyph.Kind.SERVER, host,
                        address, address)));
            }, "kubo-lookup");
            lookup.setDaemon(true);
            lookup.start();
        }
    }

    // Saying and sending

    private void refresh() {
        Mode mode = modeChoice.chosen();
        boolean who = mode != Mode.OPEN;
        whoSection.setVisible(who);
        whoSection.setManaged(who);
        boolean timed = mode != Mode.BLOCK;
        howLongSection.setVisible(timed);
        howLongSection.setManaged(timed);
        sourceChips.getChildren().clear();
        for (String source : sources) {
            sourceChips.getChildren().add(sourceChip(source));
        }
        sourceChips.setVisible(!sources.isEmpty());
        sourceChips.setManaged(!sources.isEmpty());

        int port = number();
        int hours = timed ? hoursChoice.chosen() : 0;
        String which = (port > 0 ? String.valueOf(port) : "the port") + "/" + protocol();
        String how = hours == 0 ? "" : " for " + (hours == 24 ? "a day" : hours + (hours == 1 ? " hour" : " hours"))
                + ", then closes by itself";
        String sentence;
        String button;
        switch (mode) {
            case OPEN -> {
                sentence = which + " opens to the whole internet" + how;
                button = hours == 0 ? "open it" : "open for " + (hours == 24 ? "a day" : hours + " h");
            }
            case TRUSTED -> {
                sentence = sources.isEmpty() ? "name at least one address" : which + " opens to "
                        + (sources.size() == 1 ? sources.get(0) : sources.size() + " addresses") + " only" + how;
                button = hours == 0 ? "trust them" : "trust for " + (hours == 24 ? "a day" : hours + " h");
            }
            default -> {
                sentence = (sources.isEmpty() ? "everyone" : sources.size() == 1 ? sources.get(0)
                        : sources.size() + " addresses") + " turned away from " + which;
                button = "block it";
            }
        }
        String trouble = problem();
        say(trouble != null ? Tone.PROBLEM : mode == Mode.OPEN ? Tone.NOTE : Tone.NOTE, trouble != null
                ? trouble : sentence);
        if (primaryButton() != null) {
            primaryButton().setText(button);
            primaryButton().setDisable(trouble != null || mode == Mode.TRUSTED && sources.isEmpty());
        }
        diagram.show(mode, port, protocol(), service, sources, hours);
    }

    private void send() {
        String trouble = problem();
        if (trouble != null) {
            say(Tone.PROBLEM, trouble);
            return;
        }
        Mode mode = modeChoice.chosen();
        int hours = mode == Mode.BLOCK ? 0 : hoursChoice.chosen();
        Instant until = hours == 0 ? null : Instant.now().plus(Duration.ofHours(hours));
        say(Tone.WORKING, "telling the firewall");
        hands.apply(mode, number(), protocolChoice.chosen(), mode == Mode.OPEN ? List.of() : List.copyOf(sources),
                until, failed -> {
                    if (failed != null) {
                        say(Tone.PROBLEM, failed);
                        if (primaryButton() != null) {
                            primaryButton().setDisable(false);
                        }
                    }
                });
    }

    /** Why it cannot be sent as it is, or null. */
    private String problem() {
        int port = number();
        if (portField.text().isBlank()) {
            return "which port";
        }
        if (port < 1 || port > 65535) {
            return "a port is a number from 1 to 65535";
        }
        if (modeChoice.chosen() == Mode.BLOCK && port == sshPort && sources.isEmpty()) {
            return port + " is the port this connection uses: blocked for everyone, the next connection is refused";
        }
        return null;
    }

    private int number() {
        try {
            return Integer.parseInt(portField.text().strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private String protocol() {
        return protocolChoice == null || protocolChoice.chosen() == null ? "tcp"
                : protocolChoice.chosen().name().toLowerCase(Locale.ROOT);
    }

    /** Only for the previews: addresses already chosen, and a time. */
    void fillForPreview(List<String> addresses, int hours, List<String[]> known) {
        sources.addAll(addresses);
        modeChoice.pick(Mode.TRUSTED, false);
        hoursChoice.pick(hours, false);
        for (String[] machine : known) {
            suggestions.getChildren().add(suggestion(machine[0].equals("this computer") ? Glyph.Kind.LAPTOP
                    : Glyph.Kind.SERVER, machine[0], machine[1], machine[1]));
        }
        refresh();
        diagram.freeze(1.4);
    }

    // The drawing

    /**
     * The rule, drawn: the internet and the addresses on the left, the firewall in the middle, the port on the
     * right, and travellers going through where they are let through and stopping where they are not.
     */
    private static final class Diagram extends Pane {
        private static final double HEIGHT = 150;
        private static final Font SMALL = Font.font("Consolas", 10.5);
        private static final Font LABEL = Font.font("Consolas", FontWeight.BOLD, 12.5);
        private final Canvas canvas = new Canvas();
        private final LiveTimer timer;
        private Mode mode = Mode.OPEN;
        private int port;
        private String protocol = "tcp";
        private String service = "";
        private List<String> sources = List.of();
        private int hours;
        private double frozen = -1;

        Diagram() {
            canvas.setManaged(false);
            getChildren().add(canvas);
            setMinHeight(HEIGHT);
            setPrefHeight(HEIGHT);
            getStyleClass().add("kdiagram");
            timer = new LiveTimer(this, LiveTimer.AMBIENT, seconds -> paint());
            timer.start();
        }

        void show(Mode mode, int port, String protocol, String service, List<String> sources, int hours) {
            this.mode = mode;
            this.port = port;
            this.protocol = protocol;
            this.service = service;
            this.sources = List.copyOf(sources);
            this.hours = hours;
            paint();
        }

        void freeze(double seconds) {
            frozen = seconds;
            paint();
        }

        @Override
        protected void layoutChildren() {
            canvas.setWidth(getWidth());
            canvas.setHeight(getHeight());
            paint();
        }

        private void paint() {
            double w = canvas.getWidth();
            double h = canvas.getHeight();
            GraphicsContext gc = canvas.getGraphicsContext2D();
            gc.clearRect(0, 0, w, h);
            if (w < 300) {
                return;
            }
            double t = frozen >= 0 ? frozen : System.nanoTime() / 1e9;
            double wallX = w * 0.52;
            double portX = w - 118;
            double mid = h / 2;
            Color world = mode == Mode.OPEN ? AMBER : Color.web("#6b6b80");
            Color wallColour = switch (mode) {
                case OPEN -> AMBER;
                case TRUSTED -> SAPPHIRE;
                case BLOCK -> RED;
            };

            // The internet, and the addresses named.
            boolean listed = mode != Mode.OPEN && !sources.isEmpty();
            double worldY = listed ? 34 : mid;
            Glyph.draw(gc, Glyph.Kind.GLOBE, 18, worldY - 13, 26, world);
            gc.setFont(SMALL);
            gc.setFill(Color.web("#8a8ca0"));
            gc.setTextAlign(TextAlignment.LEFT);
            gc.setTextBaseline(VPos.CENTER);
            gc.fillText(mode == Mode.BLOCK && !sources.isEmpty() ? "everyone else" : "the internet", 52, worldY);
            boolean worldPasses = mode == Mode.OPEN;
            path(gc, 140, worldY, wallX, worldY, world, worldPasses, t, 0);
            if (!worldPasses) {
                stop(gc, wallX - 10, worldY, mode == Mode.BLOCK && sources.isEmpty() ? RED : Color.web("#6b6b80"));
            } else {
                path(gc, wallX, worldY, portX, mid, world, true, t, 0.5);
            }

            if (listed) {
                int shown = Math.min(3, sources.size());
                for (int i = 0; i < shown; i++) {
                    double y = 70 + i * 26;
                    Color colour = mode == Mode.TRUSTED ? SAPPHIRE : RED;
                    gc.setFill(colour);
                    gc.fillOval(22, y - 3.5, 7, 7);
                    gc.setFont(SMALL);
                    gc.fillText(sources.get(i) + (i == 2 && sources.size() > 3 ? "  +" + (sources.size() - 3) : ""),
                            36, y);
                    if (mode == Mode.TRUSTED) {
                        path(gc, 150, y, wallX, y, colour, true, t, i * 0.3);
                        path(gc, wallX, y, portX, mid, colour, true, t, i * 0.3 + 0.5);
                    } else {
                        path(gc, 150, y, wallX, y, colour, false, t, 0);
                        stop(gc, wallX - 10, y, RED);
                    }
                }
            }

            // The firewall.
            gc.setFill(wallColour.deriveColor(0, 1, 1, 0.12));
            gc.fillRoundRect(wallX - 7, 18, 14, h - 36, 7, 7);
            gc.setStroke(wallColour);
            gc.setLineWidth(1.4);
            gc.strokeRoundRect(wallX - 7, 18, 14, h - 36, 7, 7);
            Glyph.draw(gc, mode == Mode.TRUSTED ? Glyph.Kind.SHIELD_CHECK : Glyph.Kind.SHIELD, wallX - 10, 0, 20,
                    wallColour);

            // The port.
            Color portColour = mode == Mode.BLOCK ? Color.web("#6b6b80") : mode == Mode.OPEN ? AMBER : SAPPHIRE;
            gc.setFill(Color.web("#08080d"));
            gc.fillRoundRect(portX, mid - 24, 100, 48, 9, 9);
            gc.setStroke(portColour);
            gc.setLineWidth(1.4);
            gc.strokeRoundRect(portX, mid - 24, 100, 48, 9, 9);
            gc.setTextAlign(TextAlignment.CENTER);
            gc.setFont(LABEL);
            gc.setFill(Color.web("#f0f0f5"));
            gc.fillText((port > 0 ? String.valueOf(port) : "?") + "/" + protocol, portX + 50, mid - 6);
            gc.setFont(SMALL);
            gc.setFill(Color.web("#8a8ca0"));
            gc.fillText(service.isEmpty() ? "on this server" : service.length() > 14 ? service.substring(0, 13) + "…"
                    : service, portX + 50, mid + 11);
            if (hours > 0) {
                double bx = portX + 74;
                double by = mid - 38;
                gc.setFill(SAPPHIRE.deriveColor(0, 1, 1, 0.18));
                gc.fillRoundRect(bx - 4, by - 9, 48, 18, 9, 9);
                Glyph.draw(gc, Glyph.Kind.CLOCK, bx, by - 6, 12, SAPPHIRE);
                gc.setFill(SAPPHIRE);
                gc.setTextAlign(TextAlignment.LEFT);
                gc.fillText(hours == 24 ? "1 d" : hours + " h", bx + 16, by);
            }
        }

        /** A line, with travellers on it when it lets them through. */
        private static void path(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour,
                                 boolean flowing, double t, double offset) {
            gc.setStroke(colour.deriveColor(0, 1, 1, flowing ? 0.45 : 0.25));
            gc.setLineWidth(1.2);
            double cx = (x1 + x2) / 2;
            gc.beginPath();
            gc.moveTo(x1, y1);
            gc.bezierCurveTo(cx, y1, cx, y2, x2, y2);
            gc.stroke();
            if (!flowing) {
                return;
            }
            for (int i = 0; i < 3; i++) {
                double k = ((t * 0.35 + offset + i / 3.0) % 1 + 1) % 1;
                double u = 1 - k;
                double x = u * u * u * x1 + 3 * u * u * k * cx + 3 * u * k * k * cx + k * k * k * x2;
                double y = u * u * u * y1 + 3 * u * u * k * y1 + 3 * u * k * k * y2 + k * k * k * y2;
                gc.setFill(colour.deriveColor(0, 1, 1, 0.25));
                gc.fillOval(x - 5, y - 5, 10, 10);
                gc.setFill(colour);
                gc.fillOval(x - 2.2, y - 2.2, 4.4, 4.4);
            }
        }

        /** Where a line is stopped: a cross against the firewall. */
        private static void stop(GraphicsContext gc, double x, double y, Color colour) {
            gc.setStroke(colour);
            gc.setLineWidth(1.8);
            gc.strokeLine(x - 5, y - 5, x + 5, y + 5);
            gc.strokeLine(x - 5, y + 5, x + 5, y - 5);
        }
    }
}
