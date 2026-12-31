package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.model.network.Firewall;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Site;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.wiring.Fallout;
import com.kubo.wiring.Paths.Path;
import com.kubo.wiring.Plan;
import com.kubo.wiring.Refusal;
import com.kubo.wiring.Shift;
import java.util.List;
import java.util.Set;
import javafx.scene.paint.Color;

/** What the drawing of the networks says, and in which colour: the words of the map of the network. */
final class WiringWords {

    /** What is only drawn. */
    static final Color DRAWN = FineSigns.VIOLET;
    static final Color CLOSED = MapSigns.GREEN;
    static final Color OPEN = MapSigns.CYAN;
    /** A port nobody comes to but those of its networks. */
    static final Color WITHIN = Color.web("#a9b4d6");

    /** What answers there holds data, or commands the server: nobody from outside has anything to do there. */
    private static final Set<Integer> BASES = Set.of(27017, 27018, 3306, 5432, 6379, 11211, 9200, 9300, 5672, 15672, 2375, 2376, 9042, 7474,
            8086, 5984, 1433, 1521);

    private WiringWords() {
    }

    static boolean base(Door door) {
        return BASES.contains(door.port());
    }

    static Color colour(Door door, Who who) {
        return switch (who) {
            case WORLD -> base(door) ? FineSigns.FAULT : MapSigns.AMBER;
            case SOME, AT -> MapSigns.SAPPHIRE;
            case SHUT -> MapSigns.CYAN;
            case SERVER -> MapSigns.GREEN;
            case NETS -> WITHIN;
            case UNKNOWN -> FineSigns.DEAD;
        };
    }

    /** The one of a whole group. */
    static Color colour(Who who) {
        return colour(Door.inside(1, "tcp"), who);
    }

    /** Who comes in, as the map of the network says it. */
    static String who(Who who) {
        return switch (who) {
            case WORLD -> t("open to the internet");
            case SOME, AT -> t("trusted only");
            case SHUT -> t("behind the firewall");
            case SERVER -> t("this machine only");
            case NETS -> t("its networks only");
            case UNKNOWN -> t("needs root");
        };
    }

    static Color colour(Net net) {
        return net == null ? FineSigns.DEAD : net.closed() ? CLOSED : OPEN;
    }

    static String state(Net net) {
        return net.closed() ? com.kubo.i18n.Words.context("network", "closed") : com.kubo.i18n.Words.context("network", "open");
    }

    static String name(Firewall wall) {
        return wall.kind() == Firewall.Kind.NONE ? t("firewall") : wall.title().toLowerCase(java.util.Locale.ROOT);
    }

    static String wall(Firewall wall) {
        return switch (wall.state()) {
            case ACTIVE -> com.kubo.i18n.Words.context("firewall", "on");
            case INACTIVE -> t("off, lets everything in");
            case ABSENT -> t("none");
            case UNREADABLE, UNRECOGNISED -> t("rules need root");
            case UNCHECKED -> t("not checked");
        };
    }

    static Color colour(Firewall wall) {
        return switch (wall.state()) {
            case ACTIVE -> MapSigns.GREEN;
            case INACTIVE, ABSENT -> MapSigns.AMBER;
            default -> FineSigns.DEAD;
        };
    }

    /** Why something could not be drawn, in a few words. */
    static String said(Refusal refusal) {
        String about = refusal.about();
        return switch (refusal.why()) {
            case NAME -> t("{0} is not a name Docker takes", about.isEmpty() ? "\"\"" : about);
            case TAKEN -> t("{0} is already taken", about);
            case PORT -> t("port {0} is already taken", about);
            case SSH -> t("Kubo comes in by {0}: this computer has to stay among those let in", about);
            case NOT_OURS -> t("{0} is not made here", about);
            case BORROWED -> t("{0} has no network of its own", about);
            case WALL -> t("only ufw and firewalld can be changed from here");
            case NO_WALL -> t("no firewall is on: nothing could keep the others out");
            case WITHIN -> t("{0} answers to the server alone", about);
            case FULL -> t("no range of addresses is free");
            case ADDRESS -> t("{0} is not a range of addresses", about);
        };
    }

    static boolean dead(Node node) {
        return !node.runs();
    }

    /** What usually answers on a port. */
    static String answers(Door door) {
        return com.kubo.model.network.PortNames.of(door.port());
    }

    /** By what a call goes. */
    static String by(Wiring all, Path path) {
        return switch (path.way()) {
            case NET -> path.net();
            case GATE -> t("the server, from {0}", path.net());
            case PORT -> t("port {0} of the server", path.port());
            case BARE -> t("the address of its container");
            case SELF -> t("the server itself");
            case NONE -> t("nothing");
        };
    }

    /** Why nothing is known of its containers, null when Docker answers. */
    static String docker(Site site) {
        return switch (site.engine()) {
            case USABLE -> null;
            case ABSENT -> t("no docker on this server");
            case NO_PERMISSION -> t("containers: needs root");
            case STOPPED -> t("docker does not run");
            case NO_ANSWER -> t("the server does not answer");
            case OTHER -> t("docker refused");
        };
    }

    /** What is written of somebody: a program that only root could name goes by its port, which is beside it already. */
    static String name(Node node) {
        return !node.container() && node.doors().size() == 1 && node.name().equals(String.valueOf(node.doors().get(0).port())) ? "?" : node.name();
    }

    // What is done for it

    static String said(Plan.Step step) {
        return switch (step.what()) {
            case FILE -> step.with().substring(step.with().lastIndexOf('/') + 1);
            case MAKE -> t("network {0}", step.about());
            case TURN -> step.with().equals("closed") ? t("{0} closed", step.about()) : t("{0} opened", step.about());
            case AGAIN -> t("{0} made again", step.about());
            case PLUG -> t("{0} plugged into {1}", step.about(), step.with());
            case UNPLUG -> t("{0} unplugged from {1}", step.about(), step.with());
            case WALL -> t("rules of the firewall");
            case RELAY -> t("{0} handed over to {1}", step.about(), step.with());
            case CLOSE -> t("{0} no longer handed over to {1}", step.about(), step.with());
            case DROP -> t("{0} taken away", step.about());
            case KNOCK -> t("ties tried");
            case LINE -> t("a new SSH line");
        };
    }

    /** What is worth a word beside it: how many lines, which addresses. */
    static String more(Plan.Step step) {
        return switch (step.what()) {
            case FILE -> {
                long in = step.orders().stream().filter(line -> line.startsWith("+")).count();
                yield step.about() + "  +" + in + " -" + (step.orders().size() - in);
            }
            case MAKE -> step.with();
            case WALL, KNOCK -> String.valueOf(step.orders().size());
            default -> "";
        };
    }

    /** What is done to its containers and is not in its file. */
    static String loose(String stack, Plan.Gap gap) {
        return t("lost when {0} is made again: {1}", stack, why(gap));
    }

    /** Compose makes those again whose part of the file changed, the next time somebody starts it. */
    static String later(String stack, List<String> names) {
        return t("made again at the next \"up\" of {0}: {1}", stack, few(names));
    }

    static String stops(String what, Plan.Gap gap) {
        return t("{0} cannot be made again: {1}", what, why(gap));
    }

    private static String why(Plan.Gap gap) {
        return switch (gap.why()) {
            case FILE -> t("its file cannot be read");
            case PROBLEM -> gap.said();
            case PART -> com.kubo.ui.drawn.DrawnPage.said(gap.refused());
            case RECIPE -> t("how it was started is not known");
            case PASSING -> t("it goes away when it stops");
            case LENT -> t("{0} uses its network", gap.said());
        };
    }

    // What changes, and what comes of it

    static String said(Shift shift) {
        return switch (shift) {
            case Shift.Made its -> its.net().closed() ? t("closed network {0}", its.net().name()) : t("open network {0}", its.net().name());
            case Shift.Dropped its -> t("{0} taken away", its.net().name());
            case Shift.Turned its -> its.net().closed() ? t("{0} closed", its.net().name()) : t("{0} opened", its.net().name());
            case Shift.Plugged its -> t("{0} plugged into {1}", its.node().name(), its.net().name());
            case Shift.Unplugged its -> t("{0} unplugged from {1}", its.node().name(), its.net().name());
            case Shift.Opened its -> its.now().published() && its.was().published() && its.was().who() == its.now().who()
                    && its.was().outside() != its.now().outside()
                    ? t("{0}: port {1} instead of {2}", its.node().name(), its.now().outside(), its.was().outside())
                    : t("{0} {1}: {2}", its.node().name(), its.now().port(), to(its.now()));
            case Shift.Let its -> its.in() ? t("{0} {1} let in from {2}", its.node().name(), its.door().port(), its.net())
                    : t("{0} {1} closed to {2}", its.node().name(), its.door().port(), its.net());
        };
    }

    /** Whom a port is for. */
    private static String to(Door door) {
        return switch (door.who()) {
            case WORLD -> t("internet");
            case SOME, AT -> String.join(", ", door.from());
            case SHUT -> t("nobody");
            case SERVER -> t("this server");
            case NETS -> t("its networks");
            case UNKNOWN -> "?";
        };
    }

    static WiringPick about(Shift shift, Wiring now) {
        return switch (shift) {
            case Shift.Made its -> new WiringPick.OfNet(its.net().name());
            case Shift.Dropped its -> null;
            case Shift.Turned its -> new WiringPick.OfNet(its.net().name());
            case Shift.Plugged its -> WiringPick.OfNode.of(its.node().name());
            case Shift.Unplugged its -> WiringPick.OfNode.of(its.node().name());
            case Shift.Opened its -> WiringPick.OfNode.of(its.node().name(), its.now());
            case Shift.Let its -> WiringPick.OfNode.of(its.node().name(), its.door());
        };
    }

    static String said(Fallout fallout) {
        return switch (fallout) {
            case Fallout.Cut its -> t("{0} no longer reaches {1}", its.call().from(), its.call().to());
            case Fallout.Moved its -> t("{0} has to call {1} by {2}", its.call().from(), its.call().to(), its.now().where());
            case Fallout.Anew its -> t("connects again: {0} → {1}", few(its.from()), its.to().name());
            case Fallout.Tied its -> its.path().there() ? t("{0} calls {1}", its.call().from(), its.path().where())
                    : t("{0} does not reach {1}", its.call().from(), its.call().to());
            case Fallout.Blink its -> t("{0} is made again: {1} cut for a moment", its.net().name(), names(its.on()));
            case Fallout.Again its -> t("{0} is made again: cut for a few seconds", its.node().name());
            case Fallout.Reborn its -> its.nodes().stream().anyMatch(Node::runs)
                    ? t("{0} goes: Docker makes {1} again, cut for a few seconds", its.net().name(), names(its.nodes()))
                    : t("{0} goes: Docker makes {1} again", its.net().name(), names(its.nodes()));
            case Fallout.Offline its -> t("{0} no longer goes out to the internet", its.node().name());
            case Fallout.Dead its -> its.led() ? t("port {0} no longer leads to {1}", its.door().outside(), its.node().name())
                    : t("port {0} does not lead to {1}: all its networks are closed", its.door().outside(), its.node().name());
            case Fallout.Bared its -> t("{0} {1} opens to the whole internet", its.node().name(), its.door().outside());
            case Fallout.Hidden its -> t("{0} {1} leaves the internet", its.node().name(), its.door().port());
            case Fallout.Narrow its -> t("SSH only from {0}", String.join(", ", its.from()));
        };
    }

    private static String names(List<Node> all) {
        return few(all.stream().map(Node::name).toList());
    }

    private static String few(List<String> names) {
        return String.join(", ", names.stream().limit(3).toList()) + (names.size() > 3 ? " +" + (names.size() - 3) : "");
    }

    static WiringPick about(Fallout fallout) {
        return switch (fallout) {
            case Fallout.Cut its -> WiringPick.OfCall.of(its.call());
            case Fallout.Moved its -> WiringPick.OfCall.of(its.call());
            case Fallout.Tied its -> WiringPick.OfCall.of(its.call());
            case Fallout.Anew its -> WiringPick.OfNode.of(its.to().name());
            case Fallout.Blink its -> new WiringPick.OfNet(its.net().name());
            case Fallout.Again its -> WiringPick.OfNode.of(its.node().name());
            case Fallout.Reborn its -> WiringPick.OfNode.of(its.nodes().get(0).name());
            case Fallout.Offline its -> WiringPick.OfNode.of(its.node().name());
            case Fallout.Dead its -> WiringPick.OfNode.of(its.node().name(), its.door());
            case Fallout.Bared its -> WiringPick.OfNode.of(its.node().name(), its.door());
            case Fallout.Hidden its -> WiringPick.OfNode.of(its.node().name(), its.door());
            case Fallout.Narrow its -> null;
        };
    }
}
