package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallDoors;
import com.kubo.model.network.FirewallRule;
import com.kubo.ui.Flow;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;
import javafx.scene.text.TextAlignment;

import java.util.ArrayList;
import java.util.List;

/**
 * The firewall, drawn as a wall with doors: the internet on the left, one lane per port, the wall, and behind it the
 * port and what answers there. A lane goes through the wall where the port is let in, stops on a cross where it is
 * kept out, starts from the addresses named where only those are let in, and jumps over the wall where Docker
 * publishes the port past the firewall. A door that opens on nothing says so.
 *
 * <p>A change asked for and not yet sent is drawn as it would leave the doors, before anybody confirms it: a door it
 * changes is dashed, so the "you" mark on the SSH door turns red the moment a change would shut it.
 */
final class FirewallFlow extends Flow {

    private static final int MOST = 9;
    private static final double ROW = 26;
    private static final double TOP = 30;
    private static final Color OUT = KuboCard.AMBER;
    private static final Color INTERNET = Color.web("#ff3fd8");

    /** A change not sent yet. */
    sealed interface Pending permits Nothing, Removing, Switching, Adding {
    }

    record Nothing() implements Pending {
    }

    record Removing(Firewall.RuleGroup group) implements Pending {
    }

    record Switching(boolean on) implements Pending {
    }

    record Adding(boolean allow, String source, int port, String protocol) implements Pending {
    }

    private final Firewall firewall;
    private final int sshPort;
    private final List<Endpoint> endpoints;
    private final FirewallDoors before;
    private Pending pending = new Nothing();

    FirewallFlow(Firewall firewall, int sshPort, List<Endpoint> endpoints) {
        super(120);
        this.firewall = firewall;
        this.sshPort = sshPort;
        this.endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
        this.before = FirewallDoors.of(firewall, firewall.rules(), firewall.isEnforcing(), this.endpoints);
        double height = heightFor(before);
        setMinHeight(height);
        setPrefHeight(height);
    }

    private static double heightFor(FirewallDoors doors) {
        int rows = Math.min(MOST, doors.doors().size()) + 1 + doors.rest().from().size() + 1;
        return TOP + rows * ROW + 8;
    }

    void pending(Pending change) {
        pending = change == null ? new Nothing() : change;
        paint();
    }

    Pending pending() {
        return pending;
    }

    /** The doors as the change on screen would leave them. */
    private FirewallDoors after() {
        List<FirewallRule> rules = new ArrayList<>(firewall.rules());
        boolean on = firewall.isEnforcing();
        switch (pending) {
            case Removing removing -> {
                if (removing.group().v4() != null) {
                    rules.remove(removing.group().v4());
                }
                if (removing.group().v6() != null) {
                    rules.remove(removing.group().v6());
                }
            }
            case Adding adding when adding.port() > 0 -> rules.add(new FirewallRule(0,
                    adding.port() + "/" + adding.protocol(),
                    adding.allow() ? FirewallRule.Action.ALLOW : FirewallRule.Action.DENY,
                    adding.source().isBlank() ? "Anywhere" : adding.source(), false, List.of(adding.port())));
            case Switching switching -> on = switching.on();
            default -> { }
        }
        return FirewallDoors.of(firewall, rules, on, endpoints);
    }

    @Override
    protected void paint(GraphicsContext gc, double w, double h, double t) {
        FirewallDoors doors = after();
        boolean changing = !(pending instanceof Nothing);
        double wallX = Math.max(280, w * 0.42);
        double laneX = 150;
        double portX = wallX + 26;
        double holderX = wallX + 124;
        double globeX = 26;

        List<FirewallDoors.Door> shown = doors.doors().size() > MOST ? doors.doors().subList(0, MOST)
                : doors.doors();
        int rows = shown.size() + 1 + doors.rest().from().size();
        double firstY = TOP + 12;
        double lastY = firstY + (rows - 1) * ROW;
        double globeY = (firstY + lastY) / 2;

        // The internet, once, every lane that comes from anywhere leaving it.
        sign(gc, Glyph.Kind.GLOBE, globeX - 9, globeY - 9, 18, INTERNET);
        text(gc, t("internet"), globeX - 14, globeY + 20, MUTED);

        int row = 0;
        boolean youGetIn = !doors.on();
        double sshY = -1;
        double sshEnd = holderX;
        for (FirewallDoors.Door door : shown) {
            double y = firstY + row * ROW;
            row++;
            FirewallDoors.Door was = before.doors().stream().filter(other -> other.port() == door.port())
                    .findFirst().orElse(null);
            boolean changed = changing && (was == null || was.entry() != door.entry()
                    || !was.from().equals(door.from()));
            Color colour = laneColour(door);
            double offset = row * 0.13;

            // From where.
            double startX = laneX;
            if (door.entry() == FirewallDoors.Entry.SOME) {
                String first = door.from().get(0) + (door.from().size() > 1 ? "  +" + (door.from().size() - 1) : "");
                String words = fit(first, laneX - 60, 6.4);
                aligned(gc, words, laneX - 8, y, NetworkTree.SAPPHIRE, TextAlignment.RIGHT);
                gc.setFill(NetworkTree.SAPPHIRE);
                gc.fillOval(laneX - 2.5, y - 2.5, 5, 5);
            } else {
                fan(gc, globeX + 12, globeY, laneX, y, colour);
            }

            // Through the wall, over it, or stopped at it.
            if (changed) {
                gc.setLineDashes(3, 4);
            }
            switch (door.entry()) {
                case OPEN, SOME -> {
                    path(gc, startX, y, portX - 6, y, colour, !changed, t, offset);
                }
                case AROUND -> {
                    // Docker's own rules take it over the wall: the word sits on the lane where it is taken.
                    path(gc, startX, y, wallX - 28, y, colour, !changed, t, offset);
                    arc(gc, wallX - 28, y, wallX + 20, y, y - 15, colour, !changed, t, offset + 0.3);
                    double wordX = wallX - 70;
                    double wordW = 6 * 6.4 + 8;
                    gc.setFill(WELL);
                    gc.fillRoundRect(wordX - wordW / 2, y - 7, wordW, 14, 7, 7);
                    gc.setStroke(colour.deriveColor(0, 1, 1, 0.5));
                    gc.setLineWidth(1);
                    gc.strokeRoundRect(wordX - wordW / 2 + 0.5, y - 6.5, wordW - 1, 13, 7, 7);
                    aligned(gc, "docker", wordX, y, colour, TextAlignment.CENTER);
                }
                case REFUSED, WALLED -> {
                    path(gc, startX, y, wallX - 12, y, QUIET, !changed, t, offset);
                    stop(gc, wallX - 12, y, door.entry() == FirewallDoors.Entry.REFUSED ? KuboCard.RED
                            : KuboCard.GREEN);
                }
            }
            gc.setLineDashes();

            // The port, and what answers behind it.
            Color portColour = door.letsIn() ? colour : QUIET;
            text(gc, ":" + door.port(), portX, y, door.letsIn() ? TEXT : MUTED);
            if (!door.service().isEmpty()) {
                double serviceX = portX + (String.valueOf(door.port()).length() + 2) * 6.4;
                text(gc, fit(door.service(), holderX - 8 - serviceX, 6.4), serviceX, y, QUIET);
            }
            double rulesWidth = rulesNote(gc, door, w, y);
            boolean ssh = door.port() == sshPort;
            double youRoom = ssh ? 22 + Math.max(t("you").length(), t("you: cut").length()) * 6.4 + 10 : 0;
            double end = holder(gc, door, holderX, y, w - 12 - rulesWidth - holderX - 10 - youRoom, portColour);
            if (ssh) {
                sshY = y;
                sshEnd = end;
                youGetIn |= door.letsIn();
            }
        }

        // Rules that let one address in to every port.
        for (String source : doors.rest().from()) {
            double y = firstY + row * ROW;
            row++;
            aligned(gc, fit(source, laneX - 60, 6.4), laneX - 8, y, NetworkTree.SAPPHIRE, TextAlignment.RIGHT);
            gc.setFill(NetworkTree.SAPPHIRE);
            gc.fillOval(laneX - 2.5, y - 2.5, 5, 5);
            path(gc, laneX, y, portX - 6, y, NetworkTree.SAPPHIRE, true, t, row * 0.13);
            text(gc, t("every port"), portX, y, TEXT);
            youGetIn = true;
        }

        // Every port no rule names.
        double restY = firstY + row * ROW;
        boolean restOpen = doors.rest().open();
        fan(gc, globeX + 12, globeY, laneX, restY, restOpen ? KuboCard.RED : QUIET);
        if (restOpen) {
            path(gc, laneX, restY, portX - 6, restY, KuboCard.RED, true, t, 0.9);
        } else {
            path(gc, laneX, restY, wallX - 12, restY, QUIET, true, t, 0.9);
            stop(gc, wallX - 12, restY, KuboCard.GREEN);
        }
        text(gc, t("other ports"), portX, restY, restOpen ? KuboCard.RED : MUTED);
        if (restOpen && doors.on()) {
            youGetIn = true;
        }

        // The wall last, over the lanes.
        Color wallColour = doors.on() ? KuboCard.GREEN : QUIET;
        wall(gc, wallX, TOP - 4, restY + 12, wallColour, doors.on() ? Glyph.Kind.SHIELD_CHECK : Glyph.Kind.SHIELD,
                !doors.on() || pending instanceof Switching);
        if (!doors.on()) {
            text(gc, t("off"), wallX + 12, TOP - 12, QUIET);
        }
        // Lanes that go through the wall are drawn through it.
        row = 0;
        for (FirewallDoors.Door door : shown) {
            double y = firstY + row * ROW;
            row++;
            if (door.entry() == FirewallDoors.Entry.OPEN || door.entry() == FirewallDoors.Entry.SOME) {
                gc.setFill(WELL);
                gc.fillRect(wallX - 2, y - 2, 4, 4);
                gc.setStroke(laneColour(door).deriveColor(0, 1, 1, 0.6));
                gc.setLineWidth(1);
                gc.strokeLine(wallX - 3, y, wallX + 3, y);
            }
        }
        if (doors.rest().open()) {
            gc.setFill(WELL);
            gc.fillRect(wallX - 2, restY - 2, 4, 4);
        }

        // This session's own way in, on the SSH door.
        if (sshY >= 0) {
            you(gc, sshEnd + 12, sshY, youGetIn);
        } else if (!youGetIn) {
            you(gc, portX + t("other ports").length() * 6.4 + 12, restY, false);
        }

        int hidden = doors.doors().size() - shown.size();
        if (hidden > 0) {
            text(gc, t("+{0} ports", hidden), laneX, h - 8, QUIET);
        }
    }

    /** Amber out in the world, red for a database out in the world, blue for some addresses, quiet when kept out. */
    private static Color laneColour(FirewallDoors.Door door) {
        return switch (door.entry()) {
            case OPEN, AROUND -> door.sensitive() && door.listens() && !door.localOnly() ? KuboCard.RED : OUT;
            case SOME -> NetworkTree.SAPPHIRE;
            case REFUSED, WALLED -> QUIET;
        };
    }

    /**
     * What answers behind a door: a program, a container, nothing, or something on loopback that cannot answer.
     *
     * @return where its words end
     */
    private static double holder(GraphicsContext gc, FirewallDoors.Door door, double x, double y, double room,
                                 Color colour) {
        if (!door.listens()) {
            text(gc, t("nothing"), x, y, QUIET);
            return x + t("nothing").length() * 6.4;
        }
        Glyph.Kind sign = door.container() ? Glyph.Kind.BOX : Glyph.Kind.TERMINAL;
        sign(gc, sign, x, y - 6, 12, door.localOnly() ? QUIET : colour);
        String name = door.holder().isEmpty() ? t("unnamed") : door.holder();
        String written = fit(name, room - 18 - (door.localOnly() ? 70 : 0), 6.4);
        text(gc, written, x + 18, y, door.localOnly() ? MUTED : TEXT);
        if (door.localOnly()) {
            text(gc, "127.0.0.1", x + 18 + (written.length() + 1) * 6.4, y, QUIET);
            return x + 18 + (written.length() + 10) * 6.4;
        }
        return x + 18 + written.length() * 6.4;
    }

    /**
     * The rules that name a door, as written, from the right edge.
     *
     * @return how much of the line they took
     */
    private static double rulesNote(GraphicsContext gc, FirewallDoors.Door door, double w, double y) {
        String words = String.join(" · ", door.rules());
        if (door.limited()) {
            words = words.isEmpty() ? t("limited") : words + " · " + t("limited");
        }
        if (words.isEmpty()) {
            return 0;
        }
        words = fit(words, 150, 6.4);
        aligned(gc, words, w - 12, y, QUIET, TextAlignment.RIGHT);
        return words.length() * 6.4;
    }

    /** A lane leaving the internet for its row. */
    private static void fan(GraphicsContext gc, double x1, double y1, double x2, double y2, Color colour) {
        gc.setStroke(colour.deriveColor(0, 1, 1, 0.25));
        gc.setLineWidth(1);
        double cx = (x1 + x2) / 2;
        gc.beginPath();
        gc.moveTo(x1, y1);
        gc.bezierCurveTo(cx, y1, cx, y2, x2, y2);
        gc.stroke();
    }

    /** The mark of this session's own way in, after what answers on its door. */
    private static void you(GraphicsContext gc, double x, double y, boolean in) {
        String words = in ? t("you") : t("you: cut");
        tag(gc, x + 4, y, in ? KuboCard.CYAN : KuboCard.RED, Glyph.Kind.LAPTOP, words);
    }

    private static void aligned(GraphicsContext gc, String words, double x, double y, Color colour,
                                TextAlignment align) {
        gc.setFont(SMALL);
        gc.setFill(colour);
        gc.setTextAlign(align);
        gc.setTextBaseline(javafx.geometry.VPos.CENTER);
        gc.fillText(words, x, y);
        gc.setTextAlign(TextAlignment.LEFT);
    }
}
