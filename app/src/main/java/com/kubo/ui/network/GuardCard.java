package com.kubo.ui.network;

import com.kubo.model.network.Certificate;
import com.kubo.model.network.Jail;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.List;

/**
 * The two things standing at the edge: fail2ban, and the certificates.
 *
 * <p>One card because they answer the same question: a brute force that nothing bans and a certificate nobody
 * renewed both end with the site unreachable and no warning beforehand. A banned address is a chip: clicking it
 * asks who owns it, and only its small cross lets it back in.
 */
final class GuardCard extends KuboCard {

    interface Hands {
        void ban(String jail, String address);

        void unban(String jail, String address);

        /** Looks up who owns an address, and hands back what the server printed. */
        default void whois(String address, java.util.function.Consumer<String> done) {
            done.accept("");
        }
    }

    private final Hands hands;
    private final VBox certificates = new VBox(8);
    private final VBox lookupBox = new VBox(8);
    private final Label lookupLine = new Label();
    private final TextArea lookup = new TextArea();
    private boolean canWhois;
    private boolean busy;

    /** Only when whois is on the server: an address becomes a thing to look up before a ban is lifted. */
    void setCanWhois(boolean canWhois) {
        this.canWhois = canWhois;
    }

    GuardCard(List<Jail> jails, Instant now, Hands hands, Runnable onClose) {
        super(Glyph.Kind.SHIELD, RED, "bans & certificates", "", onClose);
        this.hands = hands;
        setPrefWidth(720);
        int banned = jails.stream().mapToInt(Jail::currentlyBanned).sum();
        setSubtitle(jails.isEmpty() ? "fail2ban not read" : jails.size() + (jails.size() == 1 ? " jail" : " jails")
                + "  ·  " + banned + " banned now");

        VBox blocks = new VBox(10);
        if (jails.isEmpty()) {
            blocks.getChildren().add(locked("no jail read", "either fail2ban is not installed, or reading it needs "
                    + "root and root is off."));
        } else {
            for (Jail jail : jails) {
                blocks.getChildren().add(jailBlock(jail));
            }
        }
        section("fail2ban", "it bans an address after too many failed tries. click an address to see who owns "
                + "it; its cross lifts the ban.", blocks);

        lookupLine.getStyleClass().add("kverdict");
        lookupLine.setWrapText(true);
        lookupLine.setMinHeight(Region.USE_PREF_SIZE);
        lookup.setEditable(false);
        lookup.getStyleClass().add("redis-diagnostic-output");
        lookup.setPrefRowCount(7);
        lookup.setVisible(false);
        lookup.setManaged(false);
        Button raw = ghost("what it printed");
        raw.setOnAction(event -> {
            boolean shown = !lookup.isVisible();
            lookup.setVisible(shown);
            lookup.setManaged(shown);
            raw.setText(shown ? "fold it" : "what it printed");
        });
        lookupBox.getChildren().addAll(lookupLine, raw, lookup);
        VBox lookupSection = section("who owns it", null, lookupBox);
        lookupSection.setVisible(false);
        lookupSection.setManaged(false);
        lookupBox.setUserData(lookupSection);

        // Certificates are read when this card opens rather than on every poll: they change every few months, and
        // the screen re-reads every twelve seconds.
        com.kubo.ui.Pulse reading = new com.kubo.ui.Pulse();
        reading.setText("reading the certificates");
        reading.setRunning(true);
        certificates.getChildren().add(reading);
        section("certificates", "the ones nginx serves. a certificate nobody renewed ends the site the day it "
                + "runs out.", certificates);
    }

    /** Fills the certificates once they come back. */
    void showCertificates(List<Certificate> found, Instant now) {
        certificates.getChildren().setAll(certificateList(found, now));
    }

    /** What came of the last ban or unban. */
    void report(String trouble, String done) {
        busy = false;
        if (trouble == null) {
            say(Tone.DONE, lower(done));
        } else {
            say(Tone.PROBLEM, lower(trouble));
        }
    }

    private VBox jailBlock(Jail jail) {
        Color colour = jail.currentlyBanned() > 0 ? RED : jail.currentlyFailed() > 0 ? AMBER : GREEN;
        Label name = new Label(jail.name());
        name.getStyleClass().add("ktile-title");
        name.setMnemonicParsing(false);
        HBox head = new HBox(10, Glyph.of(Glyph.Kind.SHIELD, 15, colour), name,
                pill(jail.currentlyBanned() + " banned now", jail.currentlyBanned() > 0 ? RED : GREY),
                pill(jail.totalBanned() + " in all", GREY),
                pill(jail.currentlyFailed() + " failing", jail.currentlyFailed() > 0 ? AMBER : GREY));
        head.setAlignment(Pos.CENTER_LEFT);
        VBox block = block(colour, head);

        if (jail.banned().isEmpty()) {
            block.getChildren().add(line("nobody is banned here"));
        } else {
            FlowPane banned = new FlowPane(6, 6);
            fillBanned(banned, jail, "");
            // A busy jail holds dozens. Past a dozen, a field narrows them down.
            if (jail.banned().size() > 12) {
                Field filter = Field.text(null, "find an address among the " + jail.banned().size(), "");
                filter.input().textProperty().addListener((observable, before, typed) ->
                        fillBanned(banned, jail, typed.strip()));
                block.getChildren().add(filter);
            }
            block.getChildren().add(banned);
        }

        Field address = Field.text(null, "an address to ban here", "");
        HBox.setHgrow(address, Priority.ALWAYS);
        Button ban = smallDanger("ban", () -> {
            String typed = address.text().strip();
            if (typed.isEmpty()) {
                address.say("an address first", false);
                return;
            }
            if (!busy) {
                busy = true;
                say(Tone.WORKING, "banning " + typed + " in " + jail.name());
                hands.ban(jail.name(), typed);
            }
        });
        HBox row = new HBox(8, address, ban);
        row.setAlignment(Pos.CENTER_LEFT);
        block.getChildren().add(row);
        return block;
    }

    /**
     * One chip per banned address: the address asks who owns it, the small cross lifts the ban. The whole chip used
     * to lift it, so a click meant to read the address let it back in.
     */
    private void fillBanned(FlowPane banned, Jail jail, String filter) {
        banned.getChildren().clear();
        for (String address : jail.banned()) {
            if (!filter.isEmpty() && !address.contains(filter)) {
                continue;
            }
            Button who = new Button(address);
            who.getStyleClass().add("kchip");
            who.setStyle("-fx-text-fill: " + hex(RED) + ";");
            who.setFocusTraversable(false);
            who.setMnemonicParsing(false);
            who.setTooltip(new Tooltip("who owns " + address));
            who.setOnAction(event -> whois(address));
            Button lift = new Button();
            lift.setGraphic(Glyph.of(Glyph.Kind.CROSS, 10, GREY));
            lift.getStyleClass().add("kchip");
            lift.setStyle("-fx-background-radius: 0 6 6 0; -fx-border-radius: 0 6 6 0; -fx-padding: 3 7 3 7;");
            lift.setFocusTraversable(false);
            lift.setTooltip(new Tooltip("lift the ban on " + address));
            lift.setOnAction(event -> {
                if (!busy) {
                    busy = true;
                    say(Tone.WORKING, "lifting the ban on " + address);
                    hands.unban(jail.name(), address);
                }
            });
            HBox chip = new HBox(0, who, lift);
            chip.setAlignment(Pos.CENTER_LEFT);
            banned.getChildren().add(chip);
        }
    }

    private void whois(String address) {
        Region section = (Region) lookupBox.getUserData();
        section.setVisible(true);
        section.setManaged(true);
        lookupLine.setStyle("");
        if (!canWhois) {
            // Decided at the click: whether whois is there is known a moment after the card opens, not before.
            lookupLine.setText("whois is not on this server: the tools card adds it");
            return;
        }
        lookupLine.setText("asking who owns " + address + "…");
        hands.whois(address, answer -> {
            com.kubo.model.network.WhoisSummary summary = com.kubo.model.network.WhoisSummary.parse(answer);
            lookupLine.setText(address + "  ·  " + summary.line());
            lookup.setText(answer);
        });
    }

    private Region certificateList(List<Certificate> found, Instant now) {
        if (found.isEmpty()) {
            return line("none found: no nginx site uses tls, or its configuration could not be read");
        }
        VBox rows = new VBox(6);
        for (Certificate certificate : found) {
            Certificate.Urgency urgency = certificate.urgency(now);
            Color colour = switch (urgency) {
                case UNREAD, EXPIRED, URGENT -> RED;
                case SOON -> AMBER;
                case FINE -> GREEN;
            };
            String verdict = switch (urgency) {
                case UNREAD -> "not readable";
                case EXPIRED -> "expired " + Math.abs(certificate.daysLeft(now)) + " days ago";
                default -> certificate.daysLeft(now) + " days left";
            };
            Label file = mono(certificate.file());
            file.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(file, Priority.ALWAYS);
            HBox head = new HBox(10, Glyph.of(Glyph.Kind.LOCK, 14, colour), file, pill(verdict, colour));
            head.setAlignment(Pos.CENTER_LEFT);
            VBox block = new VBox(3, head);
            if (!certificate.subject().isBlank()) {
                block.getChildren().add(indented(line(certificate.subject())));
            }
            if (!certificate.problem().isBlank()) {
                block.getChildren().add(indented(line(lower(certificate.problem()))));
            }
            if (!certificate.caveat().isEmpty()) {
                Label caveat = line(lower(certificate.caveat()));
                caveat.setStyle("-fx-text-fill: " + hex(AMBER) + ";");
                block.getChildren().add(indented(caveat));
            }
            block.getStyleClass().add("krow");
            block.setStyle("-fx-padding: 6 8 6 8; -fx-background-color: rgba(255, 255, 255, 0.02);");
            rows.getChildren().add(block);
        }
        return rows;
    }

    private static Label indented(Label label) {
        label.setPadding(new javafx.geometry.Insets(0, 0, 0, 24));
        return label;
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
