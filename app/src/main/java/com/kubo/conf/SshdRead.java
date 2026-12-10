package com.kubo.conf;

import com.kubo.conf.ConfReading.Builder;
import com.kubo.conf.ConfReading.DoorKind;
import com.kubo.conf.ConfReading.Fix;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Level;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Setting;
import com.kubo.conf.ConfReading.Sign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;

/**
 * An sshd_config read the way sshd reads it: one keyword a line, case not minded, and for most keywords the first
 * value read is the one kept, Include files read where the Include stands. A Match block holds until the next Match.
 * What it lets in (the port, passwords, keys, root) and what a later line seems to set but does not.
 */
final class SshdRead {

    private SshdRead() {
    }

    /** Keywords that may be given many times, each adding to the others. */
    static final Set<String> MANY = Set.of("port", "listenaddress", "hostkey", "acceptenv", "allowusers", "denyusers",
            "allowgroups", "denygroups", "subsystem", "setenv", "hostcertificate", "include", "authorizedkeysfile",
            "permitlisten", "permitopen", "channeltimeout", "match");

    /** Keywords sshd refuses inside a Match block. */
    static final Set<String> NOT_IN_MATCH = Set.of("port", "listenaddress", "addressfamily", "hostkey", "subsystem",
            "usepam", "pidfile", "protocol", "hostcertificate", "hostkeyagent", "logingracetime", "maxstartups",
            "permituserenvironment", "useDNS".toLowerCase(Locale.ROOT), "compression", "ciphers", "macs",
            "kexalgorithms", "syslogfacility", "versionaddendum", "persourcemaxstartups", "persourcenetblocksize");

    static void read(Builder b) {
        List<Setting> all = settings(b);
        b.settings.addAll(all);
        Map<String, Setting> first = new LinkedHashMap<>();
        int firstMatch = 0;
        int includeBefore = 0;
        List<String> ports = new ArrayList<>();
        List<String> listens = new ArrayList<>();
        List<String> allowed = new ArrayList<>();
        int portLine = 0;
        for (Setting s : all) {
            String key = s.key().toLowerCase(Locale.ROOT);
            String value = s.value();
            String scope = s.block();
            if (key.equals("match")) {
                if (firstMatch == 0) {
                    firstMatch = s.line();
                }
                b.say(s.line(), Sign.BLOCK, value);
                continue;
            }
            if (!scope.isEmpty() && NOT_IN_MATCH.contains(key)) {
                int target = firstMatch;
                b.find(Kind.NOT_IN_MATCH, Level.RISK, s.line(), s.key(), "Match", firstMatch,
                        new Fix("move up", moveBefore(s.line(), target)));
            }
            String slot = scope + "|" + key;
            Setting before = first.get(slot);
            if (before != null && !MANY.contains(key)) {
                String line = b.line(s.line());
                b.find(Kind.FIRST_WINS, Level.WARN, s.line(), s.key(), before.value(), before.line(),
                        new Fix("comment out", ConfReading.replaceLine(s.line(), "#" + line)));
            } else if (before == null) {
                first.put(slot, s);
            }
            switch (key) {
                case "include" -> {
                    for (String file : value.split("\\s+")) {
                        String path = file.startsWith("/") ? file : "/etc/ssh/" + file;
                        b.link(LinkKind.INCLUDE, path, "", s.line(), -1, "");
                    }
                    b.say(s.line(), Sign.INCLUDE, value);
                    if (scope.isEmpty() && includeBefore == 0) {
                        includeBefore = s.line();
                    }
                }
                case "port" -> {
                    if (scope.isEmpty()) {
                        ports.add(value);
                        if (portLine == 0) {
                            portLine = s.line();
                        }
                    }
                    b.say(s.line(), Sign.DOOR, value);
                }
                case "listenaddress" -> {
                    listens.add(value);
                    b.say(s.line(), Sign.DOOR, value);
                }
                case "authorizedkeysfile" -> {
                    for (String file : value.split("\\s+")) {
                        if (file.startsWith("/")) {
                            b.link(LinkKind.PATH, file, "keys", s.line(), -1, "");
                        }
                    }
                    b.say(s.line(), Sign.FILE, value);
                }
                case "hostkey", "trustedusercakeys", "hostcertificate" -> {
                    b.link(LinkKind.KEY, value, key.equals("hostkey") ? "host" : "ca", s.line(), -1, "");
                    b.say(s.line(), Sign.CERT, value);
                }
                case "banner" -> {
                    if (!value.equalsIgnoreCase("none")) {
                        b.link(LinkKind.PATH, value, "banner", s.line(), -1, "");
                        b.say(s.line(), Sign.FILE, value);
                    }
                }
                case "chrootdirectory" -> {
                    if (!value.equalsIgnoreCase("none")) {
                        b.link(LinkKind.FOLDER, value, "chroot", s.line(), -1, "");
                        b.say(s.line(), Sign.FOLDER, value);
                    }
                }
                case "subsystem" -> {
                    String[] words = value.split("\\s+");
                    if (words.length > 1 && words[1].startsWith("/")) {
                        b.link(LinkKind.PROGRAM, words[1], words[0], s.line(), -1, "");
                    }
                    b.say(s.line(), Sign.PROGRAM, value);
                }
                case "authorizedkeyscommand", "authorizedprincipalscommand", "forcecommand" -> {
                    String program = value.split("\\s+")[0];
                    if (program.startsWith("/")) {
                        b.link(LinkKind.PROGRAM, program, key.equals("forcecommand") ? "forced" : "keys", s.line(),
                                -1, "");
                    }
                    b.say(s.line(), Sign.PROGRAM, value);
                }
                case "allowusers", "denyusers" -> {
                    for (String user : value.split("\\s+")) {
                        String name = user.contains("@") ? user.substring(0, user.indexOf('@')) : user;
                        if (!name.contains("*") && !name.contains("?") && !name.isEmpty()) {
                            b.link(LinkKind.ACCOUNT, name, key.equals("allowusers") ? "allowed" : "refused", s.line(),
                                    -1, "");
                        }
                        if (key.equals("allowusers")) {
                            allowed.add(user);
                        }
                    }
                    b.say(s.line(), key.equals("allowusers") ? Sign.ACCOUNT : Sign.DENY, value);
                }
                case "permitrootlogin", "passwordauthentication", "pubkeyauthentication",
                     "kbdinteractiveauthentication", "challengeresponseauthentication", "permitemptypasswords",
                     "authenticationmethods" -> b.say(s.line(), key.equals("permitrootlogin") ? Sign.ACCOUNT
                        : Sign.SETTING, s.key() + " " + value);
                default -> b.sign(s.line(), Sign.SETTING);
            }
        }

        // What applies outside any Match, where the first value wins.
        String root = value(first, "permitrootlogin", "prohibit-password");
        String passwords = value(first, "passwordauthentication", "");
        String keys = value(first, "pubkeyauthentication", "yes");
        Setting rootLine = first.get("|permitrootlogin");
        if (rootLine != null && root.equalsIgnoreCase("yes")) {
            String line = b.line(rootLine.line());
            b.find(Kind.ROOT_LOGIN, Level.WARN, rootLine.line(), "PermitRootLogin",
                    new Fix("prohibit-password", ConfReading.replaceLine(rootLine.line(),
                            line.replaceFirst("(?i)(PermitRootLogin\\s*=?\\s*)\\S+", "$1prohibit-password"))));
        }
        Setting passwordLine = first.get("|passwordauthentication");
        if (passwordLine != null && passwords.equalsIgnoreCase("yes")) {
            String line = b.line(passwordLine.line());
            b.find(Kind.PASSWORDS_ON, Level.NOTE, passwordLine.line(), "PasswordAuthentication",
                    new Fix("no", ConfReading.replaceLine(passwordLine.line(),
                            line.replaceFirst("(?i)(PasswordAuthentication\\s*=?\\s*)\\S+", "$1no"))));
        } else if (passwordLine == null && b.name.equals("sshd_config")) {
            b.find(Kind.PASSWORDS_DEFAULT, Level.NOTE, includeBefore, "PasswordAuthentication");
        }
        Setting empty = first.get("|permitemptypasswords");
        if (empty != null && empty.value().equalsIgnoreCase("yes")) {
            String line = b.line(empty.line());
            b.find(Kind.EMPTY_PASSWORDS, Level.RISK, empty.line(), "PermitEmptyPasswords",
                    new Fix("no", ConfReading.replaceLine(empty.line(),
                            line.replaceFirst("(?i)(PermitEmptyPasswords\\s*=?\\s*)\\S+", "$1no"))));
        }

        // The door: the ports, on the addresses listened to.
        boolean main = b.name.equals("sshd_config");
        if (!ports.isEmpty() || main) {
            List<String> openPorts = ports.isEmpty() ? List.of("22") : ports;
            List<String> door = new ArrayList<>();
            for (String port : openPorts) {
                if (listens.isEmpty()) {
                    door.add("tcp:*:" + port);
                    continue;
                }
                for (String address : listens) {
                    String bare = address.split("\\s+")[0];
                    boolean withPort = bare.matches("\\[[^]]+]:\\d+") || bare.matches("[^:\\[]+:\\d+");
                    String one = "tcp:" + (withPort ? bare : bare + ":" + port);
                    if (!door.contains(one)) {
                        door.add(one);
                    }
                }
            }
            b.doors.add(new ConfReading.Door(DoorKind.PORT, "ssh", String.join(" ", openPorts)
                    + (ports.isEmpty() ? " · default" : ""), portLine == 0 ? 1 : portLine, -1, door));
        }
        if (passwordLine != null || main) {
            if (passwords.equalsIgnoreCase("yes") || passwords.isEmpty() && main) {
                b.verbs.add("lets in by password");
            }
        }
        if (!keys.equalsIgnoreCase("no")) {
            b.verbs.add("lets in by key");
        }
        if (root.equalsIgnoreCase("yes")) {
            b.verbs.add("lets root in");
        }
        if (!allowed.isEmpty()) {
            b.verbs.add("lets in only some users");
        }
        b.fact("port", String.join("  ", ports.isEmpty() && main ? List.of("22") : ports));
        b.fact("passwords", passwords.isEmpty() ? main ? "yes (default)" : "" : passwords);
        b.fact("root", rootLine == null ? main ? "prohibit-password (default)" : "" : root);
        b.fact("users", String.join("  ", allowed));
        long matches = all.stream().filter(s -> s.key().equalsIgnoreCase("match")).count();
        b.fact("match", matches == 0 ? "" : String.valueOf(matches));
    }

    private static String value(Map<String, Setting> first, String key, String fallback) {
        Setting s = first.get("|" + key);
        return s == null ? fallback : s.value();
    }

    /** The keywords of the file, each with the Match it is under; a Match becomes a block. */
    static List<Setting> settings(Builder b) {
        List<Setting> out = new ArrayList<>();
        String scope = "";
        int matchBlock = -1;
        for (int k = 1; k <= b.lines.length; k++) {
            String line = b.line(k).strip();
            if (line.isEmpty() || line.startsWith("#")) {
                continue;
            }
            int cut = 0;
            while (cut < line.length() && !Character.isWhitespace(line.charAt(cut)) && line.charAt(cut) != '=') {
                cut++;
            }
            String key = line.substring(0, cut);
            String value = line.substring(cut).replaceFirst("^\\s*=?\\s*", "").strip();
            if (value.length() > 1 && value.startsWith("\"") && value.endsWith("\"")) {
                value = value.substring(1, value.length() - 1);
            }
            if (key.equalsIgnoreCase("Match")) {
                if (matchBlock >= 0) {
                    close(b, matchBlock, k - 1);
                }
                scope = value;
                boolean all = value.equalsIgnoreCase("all");
                b.blocks.add(new ConfReading.Block("Match", value, k, k, 0));
                matchBlock = b.blocks.size() - 1;
                out.add(new Setting(key, value, k, ""));
                if (all) {
                    scope = "all";
                }
                b.sign(k, Sign.BLOCK);
                continue;
            }
            out.add(new Setting(key, value, k, scope));
        }
        if (matchBlock >= 0) {
            close(b, matchBlock, b.lines.length);
        }
        return out;
    }

    private static void close(Builder b, int index, int end) {
        ConfReading.Block block = b.blocks.get(index);
        int last = end;
        while (last > block.line() && b.line(last).isBlank()) {
            last--;
        }
        b.blocks.set(index, new ConfReading.Block(block.kind(), block.label(), block.line(), last, block.depth()));
    }

    /** A line taken out from where it is and put back just above another. */
    static UnaryOperator<String> moveBefore(int line, int target) {
        return all -> {
            String[] parts = all.split("\n", -1);
            if (line < 1 || line > parts.length || target < 1 || target >= line) {
                return all;
            }
            List<String> out = new ArrayList<>(List.of(parts));
            String moved = out.remove(line - 1).stripLeading();
            out.add(target - 1, moved);
            return String.join("\n", out);
        };
    }
}
