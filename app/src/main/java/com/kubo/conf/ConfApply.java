package com.kubo.conf;

import com.kubo.command.AdminPath;
import com.kubo.files.ShellQuote;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * A change made live without breaking what runs: once the file is saved, the program's own test reads it; only if
 * it passes is the program told to read it again, and then asked whether it still runs. A failed test reloads
 * nothing: the screen writes the previous version back. For sshd, nothing is applied that would lock out the very
 * connection Kubo works through.
 */
public final class ConfApply {

    private ConfApply() {
    }

    /** A step of the plan, shown before the click: a word to translate and the command, as typed. */
    public record Step(String word, String command) {
    }

    /**
     * What happened.
     *
     * @param test     the test's exit status, -1 when there was none
     * @param reload   the reload's exit status, -1 when nothing was reloaded
     * @param running  "yes" or "no" once reloaded, empty when not asked
     * @param loaded   when the program read its configuration again, in seconds; 0 when unknown
     */
    public record Outcome(boolean read, int test, List<String> testLines, int reload, List<String> reloadLines,
                          String running, long loaded, boolean notRunning) {
        public static final Outcome NONE = new Outcome(false, -1, List.of(), -1, List.of(), "", 0, false);

        public boolean passed() {
            return read && test <= 0 && reload <= 0 && !running.equals("no");
        }

        /** True when the test refused the file: the previous version must go back. */
        public boolean refused() {
            return read && test > 0;
        }
    }

    /** What applying does, step by step, for the preview of the button. */
    public static List<Step> plan(ConfKind kind, String path) {
        List<Step> out = new ArrayList<>();
        out.add(new Step("save", "")); // the editor's own save
        switch (kind) {
            case NGINX -> {
                out.add(new Step("test", "nginx -t"));
                out.add(new Step("reload", "systemctl reload nginx"));
                out.add(new Step("still runs", "pgrep nginx"));
            }
            case SSHD -> {
                out.add(new Step("test", "sshd -t"));
                out.add(new Step("reload", "systemctl reload ssh"));
                out.add(new Step("still runs", "pgrep sshd"));
            }
            case SYSTEMD -> out.add(new Step("reload", "systemctl daemon-reload"));
            case WIREGUARD -> {
                String iface = iface(path);
                out.add(new Step("test", "wg-quick strip " + iface));
                out.add(new Step("reload", "wg syncconf " + iface));
            }
            default -> {
            }
        }
        if (out.size() > 1) {
            out.add(1, new Step("previous version kept", ""));
        }
        return out;
    }

    /** True when applying goes beyond saving: a test or a reload. */
    public static boolean reloads(ConfKind kind) {
        return kind == ConfKind.NGINX || kind == ConfKind.SSHD || kind == ConfKind.SYSTEMD
                || kind == ConfKind.WIREGUARD;
    }

    /** The test and the reload, run as root once the file is saved. */
    public static String command(ConfKind kind, String path) {
        StringBuilder out = new StringBuilder();
        out.append("E=$(mktemp) || exit 1; trap 'rm -f \"$E\"' EXIT; F=").append(ShellQuote.quote(path)).append("; ");
        out.append("SD=no; [ -d /run/systemd/system ] && SD=yes; ");
        switch (kind) {
            case NGINX -> out.append(test("nginx -t"))
                    .append("echo '@@reload'; if pgrep -x nginx >/dev/null 2>&1; then if [ $SD = yes ] ")
                    .append("&& systemctl is-active --quiet nginx 2>/dev/null; then systemctl reload nginx > \"$E\" 2>&1; ")
                    .append("else nginx -s reload > \"$E\" 2>&1; fi; echo \"status $?\"; head -n 10 \"$E\"; ")
                    .append("else echo 'not running'; fi; sleep 1; echo '@@after'; M=$(pgrep -o -x nginx 2>/dev/null); ")
                    .append("if [ -n \"$M\" ]; then echo 'running yes'; A=$(ps -o etimes= --ppid \"$M\" 2>/dev/null ")
                    .append("| sort -n | head -n 1 | tr -d ' '); [ -n \"$A\" ] && echo \"loaded $(($(date +%s) - A))\"; ")
                    .append("else echo 'running no'; fi; ");
            case SSHD -> out.append("S=$(command -v sshd 2>/dev/null); [ -n \"$S\" ] || S=/usr/sbin/sshd; ")
                    .append(test("\"$S\" -t"))
                    .append("echo '@@reload'; if pgrep -x sshd >/dev/null 2>&1; then if [ $SD = yes ]; then ")
                    .append("{ systemctl reload ssh || systemctl reload sshd; } > \"$E\" 2>&1; else ")
                    .append("kill -HUP \"$(cat /run/sshd.pid 2>/dev/null || pgrep -o -x sshd)\" > \"$E\" 2>&1; fi; ")
                    .append("echo \"status $?\"; head -n 10 \"$E\"; else echo 'not running'; fi; sleep 1; ")
                    .append("echo '@@after'; if pgrep -x sshd >/dev/null 2>&1; then echo 'running yes'; ")
                    .append("else echo 'running no'; fi; ");
            case SYSTEMD -> out.append("echo '@@reload'; if [ $SD = yes ]; then systemctl daemon-reload > \"$E\" 2>&1; ")
                    .append("echo \"status $?\"; head -n 10 \"$E\"; else echo 'not running'; fi; ");
            case WIREGUARD -> {
                String iface = ShellQuote.quote(iface(path));
                out.append("I=").append(iface).append("; ")
                        .append(test("wg-quick strip \"$F\" > /dev/null"))
                        .append("echo '@@reload'; if ip link show dev \"$I\" >/dev/null 2>&1; then ")
                        .append("bash -c 'wg syncconf \"$1\" <(wg-quick strip \"$2\")' _ \"$I\" \"$F\" > \"$E\" 2>&1; ")
                        .append("echo \"status $?\"; head -n 10 \"$E\"; echo '@@after'; echo 'running yes'; ")
                        .append("else echo 'not running'; fi; ");
            }
            default -> {
            }
        }
        out.append("echo '@@end'");
        return AdminPath.with(out.toString());
    }

    private static String test(String command) {
        return command + " > \"$E\" 2>&1; S=$?; echo '@@test'; echo \"status $S\"; head -n 30 \"$E\"; "
                + "if [ $S -ne 0 ]; then echo '@@end'; exit 0; fi; ";
    }

    public static Outcome parse(String output) {
        if (!output.contains("@@end")) {
            return Outcome.NONE;
        }
        String section = "";
        int test = -1;
        int reload = -1;
        List<String> testLines = new ArrayList<>();
        List<String> reloadLines = new ArrayList<>();
        String running = "";
        long loaded = 0;
        boolean notRunning = false;
        for (String line : output.split("\\R")) {
            if (line.matches("@@[a-z]+")) {
                section = line.substring(2);
                continue;
            }
            if (line.startsWith("status ")) {
                int status = (int) number(line.substring(7));
                if (section.equals("test")) {
                    test = status;
                } else if (section.equals("reload")) {
                    reload = status;
                }
                continue;
            }
            switch (section) {
                case "test" -> {
                    if (!line.isBlank()) {
                        testLines.add(line);
                    }
                }
                case "reload" -> {
                    if (line.equals("not running")) {
                        notRunning = true;
                    } else if (!line.isBlank()) {
                        reloadLines.add(line);
                    }
                }
                case "after" -> {
                    if (line.startsWith("running ")) {
                        running = line.substring(8).strip();
                    } else if (line.startsWith("loaded ")) {
                        loaded = number(line.substring(7));
                    }
                }
                default -> {
                }
            }
        }
        return new Outcome(true, test, List.copyOf(testLines), reload, List.copyOf(reloadLines), running, loaded,
                notRunning);
    }

    /** A program that reads the file, started again: a unit, a compose project, a container. */
    public static String restart(ConfCheck.Reader reader) {
        return switch (reader.kind()) {
            case "unit" -> "systemctl restart -- " + ShellQuote.quote(reader.name());
            case "compose" -> "docker compose -f " + ShellQuote.quote(reader.name()) + " up -d";
            case "container" -> "docker restart " + ShellQuote.quote(reader.name());
            default -> "true";
        };
    }

    /** What a restart button runs, as shown before the click. */
    public static String restartShown(ConfCheck.Reader reader) {
        return switch (reader.kind()) {
            case "unit" -> "systemctl restart " + reader.name();
            case "compose" -> "docker compose up -d";
            case "container" -> "docker restart " + reader.name();
            default -> "";
        };
    }

    /** nginx: a site of sites-available put in sites-enabled, as a link. */
    public static String enable(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return "ln -s -- " + ShellQuote.quote(path) + " " + ShellQuote.quote("/etc/nginx/sites-enabled/" + name);
    }

    /** True for a site nginx would load once linked: a file of sites-available. */
    public static boolean enableable(String path) {
        return path.startsWith("/etc/nginx/sites-available/");
    }

    static String iface(String path) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        return name.endsWith(".conf") ? name.substring(0, name.length() - 5) : name;
    }

    // Kubo's own door

    /**
     * What the file in the editor would do to Kubo's own connection, from sshd's values for it: each reason it
     * would be refused, as a word to translate and the value that refuses it. Empty when it still gets in.
     */
    public static List<String[]> lockout(Map<String, String> session, ConfCheck.Session me) {
        List<String[]> out = new ArrayList<>();
        // Not read without root: sshd -T always says its port.
        if (!session.containsKey("port") || me == null) {
            return out;
        }
        List<String> ports = List.of(session.get("port").split("\n"));
        String port = serverPort(session, me);
        if (!ports.contains(port)) {
            out.add(new String[]{"port {0} closed", port});
        }
        String methods = session.getOrDefault("authenticationmethods", "any").strip();
        if (me.byKey()) {
            if (!yes(session.getOrDefault("pubkeyauthentication", "yes"))) {
                out.add(new String[]{"keys refused", "PubkeyAuthentication no"});
            }
            if (!methods.equals("any") && !methods.contains("publickey")) {
                out.add(new String[]{"methods required: {0}", methods});
            }
        } else {
            boolean password = yes(session.getOrDefault("passwordauthentication", "yes"));
            boolean typed = yes(session.getOrDefault("kbdinteractiveauthentication", "no"));
            if (!password && !typed) {
                out.add(new String[]{"passwords refused", "PasswordAuthentication no"});
            }
            if (!methods.equals("any") && !methods.contains("password") && !methods.contains("keyboard-interactive")) {
                out.add(new String[]{"methods required: {0}", methods});
            }
        }
        String user = me.user();
        if (user.equals("root")) {
            String root = session.getOrDefault("permitrootlogin", "prohibit-password").strip();
            boolean refused = root.equals("no") || root.equals("forced-commands-only")
                    || !me.byKey() && (root.equals("prohibit-password") || root.equals("without-password"));
            if (refused) {
                out.add(new String[]{"root refused", "PermitRootLogin " + root});
            }
        }
        List<String> groups = List.of(session.getOrDefault("@groups", "").strip().split("\\s+"));
        String allow = session.getOrDefault("allowusers", "").replace('\n', ' ').strip();
        if (!allow.isEmpty() && java.util.Arrays.stream(allow.split("\\s+")).noneMatch(p -> matches(p, user))) {
            out.add(new String[]{"not in AllowUsers", allow});
        }
        String deny = session.getOrDefault("denyusers", "").replace('\n', ' ').strip();
        if (!deny.isEmpty() && java.util.Arrays.stream(deny.split("\\s+")).anyMatch(p -> matches(p, user))) {
            out.add(new String[]{"in DenyUsers", deny});
        }
        String allowGroups = session.getOrDefault("allowgroups", "").replace('\n', ' ').strip();
        if (!allowGroups.isEmpty() && !groups.get(0).isEmpty() && java.util.Arrays.stream(allowGroups.split("\\s+"))
                .noneMatch(p -> groups.stream().anyMatch(g -> glob(p, g)))) {
            out.add(new String[]{"not in AllowGroups", allowGroups});
        }
        String denyGroups = session.getOrDefault("denygroups", "").replace('\n', ' ').strip();
        if (!denyGroups.isEmpty() && java.util.Arrays.stream(denyGroups.split("\\s+"))
                .anyMatch(p -> groups.stream().anyMatch(g -> glob(p, g)))) {
            out.add(new String[]{"in DenyGroups", denyGroups});
        }
        return out;
    }

    /** The port Kubo came in on, as the server saw it: behind a NAT, not the one Kubo dialled. */
    public static String serverPort(Map<String, String> session, ConfCheck.Session me) {
        String seen = session.getOrDefault("@lport", "").strip();
        return seen.matches("\\d+") ? seen : String.valueOf(me.port());
    }

    private static boolean yes(String value) {
        return value.strip().toLowerCase(Locale.ROOT).equals("yes");
    }

    /** An AllowUsers pattern against a user: "user" or "user@host", with * and ?. */
    private static boolean matches(String pattern, String user) {
        String name = pattern.contains("@") ? pattern.substring(0, pattern.indexOf('@')) : pattern;
        return glob(name, user);
    }

    private static boolean glob(String pattern, String value) {
        StringBuilder regex = new StringBuilder();
        for (char c : pattern.toCharArray()) {
            switch (c) {
                case '*' -> regex.append(".*");
                case '?' -> regex.append('.');
                default -> regex.append(Pattern.quote(String.valueOf(c)));
            }
        }
        return value.matches(regex.toString());
    }

    /** The words the lockout can say, for the words to translate. */
    public static List<String> lockoutWords() {
        return List.of("port {0} closed", "keys refused", "methods required: {0}", "passwords refused",
                "root refused", "not in AllowUsers", "in DenyUsers", "not in AllowGroups", "in DenyGroups");
    }

    /** Every word the plan can show. */
    public static List<String> planWords() {
        List<String> out = new ArrayList<>();
        for (ConfKind kind : ConfKind.values()) {
            plan(kind, "/etc/x/x.conf").forEach(step -> {
                if (!out.contains(step.word())) {
                    out.add(step.word());
                }
            });
        }
        return out;
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** sshd's values as a map, for tests: "key value" lines. */
    static Map<String, String> values(String lines) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String line : lines.split("\n")) {
            int gap = line.indexOf(' ');
            if (gap > 0) {
                out.merge(line.substring(0, gap).toLowerCase(Locale.ROOT), line.substring(gap + 1), (a, b) -> a + "\n" + b);
            }
        }
        return out;
    }
}
