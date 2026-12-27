package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Group;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.Reach;
import com.kubo.model.users.Reach.Pass;
import com.kubo.model.users.Reach.Up;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.Reach.WayKind;
import com.kubo.model.users.SudoFile;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * One thing somebody gets to: a service that may be started again, a program that runs as root, a folder, a port.
 *
 * @param said what may be done with it, or empty
 */
record Target(Kind kind, String name, String said, Color ink) {

    enum Kind { COMMAND, FOLDER, PORT, TUNNEL }

    /**
     * How somebody becomes root.
     *
     * @param free true when nothing is asked on the way
     */
    record RootWay(String words, boolean free) {
    }

    private static final Pattern SERVICE = Pattern.compile("^(?:\\S*/)?systemctl\\s+(\\S+)\\s+(\\S+)$");

    // What is run as root

    /** The commands sudo runs for it without asking, those about one service in one. */
    static List<Target> commands(Reach reach) {
        return commands(reach.ups().stream().filter(up -> up.kind() == UpKind.COMMAND && up.pass() == Pass.FREE).map(Up::command).toList());
    }

    static List<Target> commands(List<String> lines) {
        Map<String, List<String>> by = new LinkedHashMap<>();
        for (String line : lines) {
            Matcher service = SERVICE.matcher(line.strip());
            if (service.matches()) {
                by.computeIfAbsent(service.group(2).replaceFirst("\\.service$", ""), name -> new ArrayList<>()).add(SudoFile.VERBS.contains(
                        service.group(1)) ? t(service.group(1)) : service.group(1));
                continue;
            }
            String said = AccountWords.shortCommand(line);
            int space = said.indexOf(' ');
            List<String> its = by.computeIfAbsent(space < 0 ? said : said.substring(0, space), name -> new ArrayList<>());
            if (space > 0) {
                its.add(said.substring(space + 1).strip());
            }
        }
        return by.entrySet().stream().map(one -> new Target(Kind.COMMAND, one.getKey(), String.join(", ", one.getValue()), MapSigns.CYAN)).toList();
    }

    // What is its own

    /** Its folder with what its groups open beside it, or the one thing its keys are held to. */
    static List<Target> own(Person one) {
        Reach reach = one.reach();
        String home = one.account().home();
        if (reach.verdict() == Reach.Verdict.TUNNELS_ONLY) {
            return List.of(new Target(Kind.TUNNEL, t("tunnels"), t("and no session"), MapSigns.GREEN));
        }
        if (reach.verdict() != Reach.Verdict.HELD) {
            return List.of(new Target(Kind.FOLDER, home, String.join(", ", reach.ups().stream().filter(up -> up.kind() == UpKind.GROUP
                    && !up.group().opens().isEmpty()).map(up -> AccountWords.opens(up.group())).distinct().toList()), MapSigns.GREEN));
        }
        List<Target> all = new ArrayList<>();
        reach.entering().stream().filter(way -> way.key() != null).map(way -> of(KeyLimits.of(way.key()), home)).filter(target -> !all.contains(
                target)).forEach(all::add);
        return all;
    }

    /** What a key opens. */
    static Target of(KeyLimits limits, String home) {
        return switch (limits.opens()) {
            case ALL -> new Target(Kind.FOLDER, home, "", MapSigns.GREEN);
            case FILES -> new Target(Kind.FOLDER, home, t("files only"), MapSigns.GREEN);
            case COMMAND -> new Target(Kind.COMMAND, program(limits.command()), t("and nothing else"), MapSigns.CYAN);
            case PORT -> new Target(Kind.PORT, port(limits.target()), t("and nothing else"), MapSigns.SAPPHIRE);
        };
    }

    /** The program of a command, without its folder and what it is asked. */
    static String program(String command) {
        String said = AccountWords.shortCommand(command);
        int space = said.indexOf(' ');
        return space < 0 ? said : said.substring(0, space);
    }

    /** :5432 for a port of the server itself. */
    static String port(String target) {
        return target.replace("localhost:", ":").replace("127.0.0.1:", ":").replace(",", ", ");
    }

    // How it is root

    static List<RootWay> root(Person one) {
        Reach reach = one.reach();
        if (one.account().root()) {
            boolean typed = reach.entering().stream().anyMatch(way -> way.kind() == WayKind.PASSWORD);
            boolean key = reach.entering().stream().anyMatch(way -> way.kind() == WayKind.KEY);
            boolean unread = reach.ways().stream().anyMatch(way -> way.stop() == Reach.Stop.UNKNOWN);
            return List.of(typed ? new RootWay(t("its password"), true) : key ? new RootWay(t("by key only"), false) : new RootWay(unread
                    ? t("to read as root") : t("not by ssh"), false));
        }
        List<RootWay> all = new ArrayList<>();
        for (Up up : reach.ups()) {
            Group group = up.group();
            if (up.kind() == UpKind.SUDO && up.pass() == Pass.PASSWORD) {
                all.add(new RootWay(t("sudo, its password"), false));
            } else if (up.kind() == UpKind.SUDO && up.pass() == Pass.FREE) {
                all.add(new RootWay(t("sudo, no password"), true));
            } else if (Reach.givesRoot(up)) {
                String through = group != null ? group.name() : program(up.command());
                all.add(new RootWay(all.isEmpty() ? t("by {0}", through) : t("or by {0}", through), true));
            }
        }
        return all;
    }
}
