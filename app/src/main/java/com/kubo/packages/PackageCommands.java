package com.kubo.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.command.Script;
import com.kubo.files.ShellQuote;
import com.kubo.model.packages.Commands;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.SourceDraft;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * What is sent to the server about its packages. Each name is checked against what Debian allows in one, and each path
 * against the folders of apt: nothing that was typed can become a part of a command.
 */
public final class PackageCommands {

    /** Before each script that says where something comes from. */
    static final String HELD = Script.of(PackageCommands.class, "held.sh");
    static final String MIRRORS = Script.of(PackageCommands.class, "mirrors.sh");
    private static final String LOOK = MIRRORS + Script.of(PackageCommands.class, "look.sh");
    static final String WORK = Script.of(PackageCommands.class, "work.sh");
    static final String TRUST = MIRRORS + Script.of(PackageCommands.class, "trust.sh");
    private static final String SOURCE = Script.of(PackageCommands.class, "source.sh");
    private static final String FOLLOW = Script.of(PackageCommands.class, "follow.sh");
    /** What the last thing that was at work left in memory, once it was read. */
    static final String FORGET = "rm -f /run/kubo-apt/run /run/kubo-apt/out /run/kubo-apt/what /run/kubo-apt/pid /run/kubo-apt/code;"
            + " rmdir /run/kubo-apt";

    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9+.-]{1,99}(:[a-z0-9-]{2,20})?");
    private static final Pattern VERSION = Pattern.compile("[A-Za-z0-9.+:~-]{1,120}");
    private static final Pattern UNIT = Pattern.compile("[A-Za-z0-9:_.@\\\\-]{1,200}\\.(service|scope)");
    /** What stays is not what a person has to read again: only what nothing needs any more is told beside it. */
    private static final String ASKED = "LC_ALL=C apt-get -y -o APT::Get::HideAutoRemove=false --print-uris ";

    /** Frees what was fetched and is kept. */
    static final String CLEAN = "apt-get clean";

    static final String REBOOT = "if command -v systemctl >/dev/null 2>&1; then systemctl reboot; else shutdown -r now; fi";

    private PackageCommands() {
    }

    /** @throws IllegalArgumentException for what is not the name of a package */
    static String checked(String name) {
        String value = name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
        if (!NAME.matcher(value).matches()) {
            throw new IllegalArgumentException(t("A package name uses lower-case letters, digits and + - ."));
        }
        return value;
    }

    /** Why this cannot be the name of a package, empty when it can. */
    public static Optional<String> nameProblem(String name) {
        try {
            checked(name);
            return Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.of(e.getMessage());
        }
    }

    /** Why this cannot be written as a source, empty when it can. */
    public static Optional<String> sourceProblem(SourceDraft draft) {
        try {
            source(draft);
            return Optional.empty();
        } catch (IllegalArgumentException e) {
            return Optional.of(e.getMessage());
        }
    }

    // Reading

    /** @param others the other packages of the same program */
    static String look(String name, List<String> others) {
        return "set -- " + java.util.stream.Stream.concat(java.util.stream.Stream.of(name), others.stream().limit(30))
                .map(PackageCommands::checked).distinct().map(ShellQuote::quote).collect(Collectors.joining(" ")) + "\n" + LOOK;
    }

    /**
     * What the sources have under these words, in a name or in what a package says of itself: each word has to be there. A path
     * gives the packages that put it on the server, and a word that is a command those that have it, where the system keeps a
     * list of that.
     */
    static String search(String words) {
        String asked = words.strip();
        if (asked.startsWith("/")) {
            // What dpkg takes as a pattern is no path.
            return !asked.matches("/[^\\x00-\\x1f*?\\[\\]\\\\]{1,300}") ? "true" : "export LC_ALL=C; f=" + ShellQuote.quote(asked)
                    + "; echo '@@has'; { for one in \"$f\" \"$(readlink -f -- \"$f\")\" \"/usr$f\" \"${f#/usr}\"; do"
                    + " dpkg-query -S -- \"$one\" 2>/dev/null && exit; done; dpkg-query -S -- \"$f*\" 2>/dev/null; } | head -n 400";
        }
        String wanted = java.util.Arrays.stream(asked.split("\\s+")).filter(word -> !word.isEmpty()).limit(6)
                .map(word -> ShellQuote.quote(word.replaceAll("[^\\p{L}\\p{N} ]", "\\\\$0"))).collect(Collectors.joining(" "));
        String found = "LC_ALL=C apt-cache search -- " + wanted + " | head -n 400";
        if (!asked.matches("[A-Za-z0-9][A-Za-z0-9._+-]{1,60}")) {
            return found;
        }
        String known = Commands.packageOf(asked);
        // Its own list first; what is known of old is said only when the sources have it.
        return "echo '@@command'; c=$({ [ -x /usr/lib/command-not-found ] && LC_ALL=C /usr/lib/command-not-found --ignore-installed"
                + " --no-failure-msg -- " + ShellQuote.quote(asked) + " 2>&1; " + (known.isEmpty() ? "" : "echo apt install " + known + "; ")
                + "} | grep -oE '^(sudo )?(apt|apt-get) install [a-z0-9][a-z0-9+.-]+' | sed 's/.* //' | sort -u | head -n 12); [ -n \"$c\" ] &&"
                + " LC_ALL=C apt-cache show --no-all-versions -- $c 2>/dev/null | awk '"
                + "function said() { if (p != \"\") print p \" - \" about; p = about = \"\" }"
                + " /^Package: / { said(); p = $2 } /^Description(-en)?: / && about == \"\" { about = substr($0, index($0, \" \") + 1) }"
                + " END { said() }'; echo '@@found'; " + found;
    }

    /** What those who keep a package wrote of its versions: fetched where the distribution puts it. */
    static String changelog(String name) {
        return "LC_ALL=C apt-get -o Acquire::Retries=0 changelog " + ShellQuote.quote(checked(name).replaceFirst(":.*$", ""))
                + " | head -c 400000";
    }

    /** What apt would do, and nothing of it done: no lock is taken and nothing is fetched. */
    static String plan(Job job) {
        return ASKED + words(job) + " 2>&1";
    }

    /**
     * All that changes when somebody else did something to the packages: read often, for it costs nothing, and the rest only when
     * it is not the same any more.
     *
     * @param units the services to restart: one that was restarted from elsewhere is not one of them any more
     */
    static String stamp(List<String> units) {
        String its = units.stream().filter(unit -> UNIT.matcher(unit).matches()).map(ShellQuote::quote).collect(Collectors.joining(" "));
        return HELD + "stat -c '%Y %n' /var/lib/dpkg/status /var/lib/apt/extended_states /var/lib/apt/periodic/update-success-stamp"
                + " /var/lib/apt/lists/partial /run/reboot-required /run/kubo-apt /etc/apt/sources.list /etc/apt/sources.list.d"
                + " /etc/apt/apt.conf.d 2>/dev/null; [ -n \"$(held)\" ] && echo busy; "
                + (its.isEmpty() ? "" : "systemctl show --value -p ActiveEnterTimestampMonotonic " + its + " 2>/dev/null; ") + "echo '@@end'";
    }

    // Changing

    /** What is run for it, as somebody would type it. */
    public static String said(Job job) {
        return "apt-get " + words(job);
    }

    /** The words after apt-get that ask for it. */
    static String words(Job job) {
        String names = job.names().stream().map(name -> job.kind() == Job.Kind.BACK ? pinned(name) : checked(name))
                .collect(Collectors.joining(" "));
        if (names.isEmpty() && List.of(Job.Kind.ONE, Job.Kind.INSTALL, Job.Kind.REMOVE, Job.Kind.PURGE, Job.Kind.SETTINGS, Job.Kind.BACK,
                Job.Kind.AGAIN).contains(job.kind())) {
            throw new IllegalArgumentException(t("A package name uses lower-case letters, digits and + - ."));
        }
        return switch (job.kind()) {
            case READ -> "update";
            // A new kernel is a new package: without these words it would be kept back for ever.
            case UPGRADE -> "upgrade --with-new-pkgs";
            case ALL -> "full-upgrade";
            case ONE -> "install --only-upgrade " + names;
            case INSTALL -> "install " + names;
            case REMOVE -> "remove --auto-remove " + names;
            case PURGE -> "purge --auto-remove " + names;
            case SETTINGS -> "purge " + names;
            case SPARE -> "autoremove";
            // One that was held back goes to another version too: whether it stays at that one is asked apart.
            case BACK -> "install --allow-downgrades --allow-change-held-packages " + names;
            case AGAIN -> "install --reinstall " + names;
            case REPAIR -> "install --fix-broken";
        };
    }

    private static String pinned(String name) {
        int equals = name.indexOf('=');
        if (equals < 0 || !VERSION.matcher(name.substring(equals + 1)).matches()) {
            throw new IllegalArgumentException(t("That is not a version: {0}", name));
        }
        return checked(name.substring(0, equals)) + name.substring(equals);
    }

    /**
     * The steps of a job, for {@link #WORK}: a first line that says what it is, then what is run one after the other.
     *
     * @param stays  the packages that stay at their version once it is done
     * @param again  the services to start again after that
     * @param server starts the whole server again instead
     */
    static String steps(Job job, List<String> stays, List<String> again, boolean server) {
        StringBuilder steps = new StringBuilder(job.kind().name());
        job.names().forEach(name -> steps.append(' ').append(job.kind() == Job.Kind.BACK ? pinned(name) : checked(name)));
        steps.append('\n');
        if (job.kind() == Job.Kind.REPAIR) {
            steps.append("step dpkg --force-confdef --force-confold --configure -a\n");
        }
        steps.append("apt ").append(words(job)).append('\n');
        if (!stays.isEmpty()) {
            steps.append("step ").append(hold(stays, true)).append('\n');
        }
        if (server) {
            return steps.append("restart\n").toString();
        }
        if (!again.isEmpty()) {
            steps.append("again");
            again.forEach(unit -> steps.append(' ').append(ShellQuote.quote(unit(unit))));
            steps.append('\n');
        }
        return steps.toString();
    }

    /** Only the services, when nothing is to be installed. */
    static String steps(List<String> again) {
        StringBuilder steps = new StringBuilder("SERVICES");
        again.forEach(unit -> steps.append(' ').append(unit(unit)));
        steps.append("\nagain");
        again.forEach(unit -> steps.append(' ').append(ShellQuote.quote(unit(unit))));
        return steps.append('\n').toString();
    }

    private static String unit(String unit) {
        if (!UNIT.matcher(unit).matches()) {
            throw new IllegalArgumentException(t("That is not a service: {0}", unit));
        }
        return unit;
    }

    /** What it wrote from this byte on, then what it writes, until it ends. */
    static String follow(long from) {
        return "at=" + Math.max(0, from) + "\n" + FOLLOW;
    }

    /** It stays at its version whatever the sources offer, or follows them again. */
    static String hold(List<String> names, boolean stays) {
        return "apt-mark " + (stays ? "hold" : "unhold") + " " + names.stream().map(PackageCommands::checked)
                .collect(Collectors.joining(" "));
    }

    /**
     * The two lines the distribution itself writes when it is asked to install the corrections on its own. What runs them is
     * brought back first, even where somebody had put it away: nothing is written that nobody would read. Without systemd the
     * daily tasks do it.
     */
    static String habits(boolean on) {
        String value = on ? "1" : "0";
        String timers = "apt-daily.timer apt-daily-upgrade.timer";
        return (on ? "{ [ ! -d /run/systemd/system ] || { systemctl unmask " + timers + " && systemctl enable --now " + timers + "; }; } && "
                : "") + "printf '%s\\n' 'APT::Periodic::Update-Package-Lists \"1\";' 'APT::Periodic::Unattended-Upgrade \"" + value
                + "\";' > /etc/apt/apt.conf.d/20auto-upgrades";
    }

    /**
     * Settles which settings are used, where a new version left its own beside those of the server.
     *
     * @param path the new ones
     * @param take true to put them in the place of those that are used, which are kept beside as dpkg itself keeps them
     */
    static String settle(String path, boolean take) {
        if (path == null || !path.matches("/etc/[^\\x00-\\x1f]{1,300}\\.(dpkg-dist|dpkg-new|ucf-dist)") || path.contains("/../")) {
            throw new IllegalArgumentException(t("That is not one of apt's own files: {0}", path));
        }
        String aside = ShellQuote.quote(path);
        if (!take) {
            return "rm -- " + aside;
        }
        String used = path.substring(0, path.lastIndexOf('.'));
        // The new ones take the owner and the rights of those they replace.
        return "chown --reference=" + ShellQuote.quote(used) + " -- " + aside + " && chmod --reference=" + ShellQuote.quote(used)
                + " -- " + aside + " && cp -p -- " + ShellQuote.quote(used) + " " + ShellQuote.quote(used + ".dpkg-old")
                + " && mv -- " + aside + " " + ShellQuote.quote(used);
    }

    // The sources

    private static final Pattern SOURCE_FILE = Pattern.compile(
            "/etc/apt/sources\\.list|/etc/apt/sources\\.list\\.d/[A-Za-z0-9._-]{1,120}\\.(list|sources)");

    /**
     * Switches one source on or off where it is written, and leaves every other byte of the file alone: a line of a
     * {@code .list} gets a # before it or loses it, a paragraph of a {@code .sources} says it with a line of its own.
     *
     * @param line the first line it is written on, counting from 1
     */
    static String switchSource(String file, int line, boolean enable) {
        String path = file == null ? "" : file.strip();
        if (!SOURCE_FILE.matcher(path).matches()) {
            throw new IllegalArgumentException(t("That is not one of apt's own source files: {0}", file));
        }
        if (line < 1 || line > 100000) {
            throw new IllegalArgumentException(t("That is not a line number: {0}", line));
        }
        String quoted = ShellQuote.quote(path);
        if (path.endsWith(".sources")) {
            String says = "Enabled: " + (enable ? "yes" : "no");
            // Written to a copy first, then copied back: the file keeps its owner and its rights.
            return "T=$(mktemp) && awk -v first=" + line + " -v says=" + ShellQuote.quote(says)
                    + " 'NR == first { print says; own = 1 } own && /^[[:space:]]*$/ { own = 0 }"
                    + " !(own && tolower($0) ~ /^enabled[[:space:]]*:/) { print }' " + quoted + " > \"$T\" && cat \"$T\" > " + quoted
                    + "; C=$?; rm -f \"$T\"; exit $C";
        }
        String script = enable ? line + "s/^[[:space:]]*#[[:space:]]*\\(deb\\)/\\1/" : line + "s/^[[:space:]]*\\(deb\\)/# \\1/";
        return "sed -i " + ShellQuote.quote(script) + " -- " + quoted;
    }

    /** Takes away a source that is alone in its file, with its key when no other source is checked with it. */
    static String drop(String file, String ring) {
        check(SOURCE_FILE.matcher(file).matches() && !file.equals("/etc/apt/sources.list"), t("That is not one of apt's own source files: {0}",
                file));
        String gone = "rm -- " + ShellQuote.quote(file);
        return !ring.matches("/etc/apt/keyrings/[A-Za-z0-9._-]{1,120}") ? gone : gone + " && { grep -rqsF -- " + ShellQuote.quote(ring)
                + " /etc/apt/sources.list /etc/apt/sources.list.d || rm -f -- " + ShellQuote.quote(ring) + "; }";
    }

    private static final Pattern ADDRESS = Pattern.compile("https?://[A-Za-z0-9._~:/?#\\[\\]@!$&()*+,;=%-]{3,300}");

    /** Writes a new source as a file of its own, with its key, and keeps them only when it answers as it should. */
    static String source(SourceDraft draft) {
        if (draft.ppa()) {
            if (!draft.uri().matches("ppa:[a-z0-9][a-z0-9.+-]{0,80}/[A-Za-z0-9][A-Za-z0-9.+-]{0,80}")) {
                throw new IllegalArgumentException(t("An address starts with http:// or https:// and has no spaces"));
            }
            return "export LC_ALL=C DEBIAN_FRONTEND=noninteractive\ncommand -v add-apt-repository >/dev/null 2>&1 || { echo '@@wrong tool';"
                    + " exit 1; }\nsaid=$(add-apt-repository -y " + draft.uri() + " 2>&1) || { echo '@@wrong answer'; printf '%s\\n' \"$said\""
                    + " | grep -v '^ ' | tail -n 3; exit 1; }\necho '@@added'\necho '@@end'";
        }
        String name = draft.name().strip().toLowerCase(Locale.ROOT);
        String parts = draft.components().strip().replaceAll("\\s+", " ");
        String suite = draft.suite().strip();
        check(name.matches("[a-z0-9][a-z0-9_-]{0,40}"), t("A name for the file uses lower-case letters, digits, - and _"));
        check(ADDRESS.matcher(draft.uri().strip()).matches(), t("An address starts with http:// or https:// and has no spaces"));
        check(suite.matches("[A-Za-z0-9.][A-Za-z0-9._/-]{0,80}"), t("A suite is a name such as bookworm or stable"));
        // A folder of packages that is not made as the distributions are has no parts.
        check(suite.endsWith("/") ? parts.isEmpty() : parts.matches("[A-Za-z0-9][A-Za-z0-9 ._-]{0,120}"),
                t("Components are names such as main contrib non-free"));
        check(draft.arch().isBlank() || draft.arch().strip().matches("[a-z0-9,-]{2,60}"), t("That is not a kind of processor: {0}", draft.arch()));
        check(draft.key().isBlank() || ADDRESS.matcher(draft.key().strip()).matches(),
                t("The address of its key starts with http:// or https:// and has no spaces"));
        return given("name", name) + given("uri", draft.uri().strip()) + given("suite", suite) + given("parts", parts)
                + given("arch", draft.arch().strip()) + given("key", draft.key().strip()) + given("file", "") + given("ring", "") + given("from", "")
                + "\n" + SOURCE;
    }

    /** Puts another key in the place of the one a source is checked with, and puts that one back when the source refuses it. */
    static String renew(String file, String ring, String key) {
        check(SOURCE_FILE.matcher(file).matches(), t("That is not one of apt's own source files: {0}", file));
        check(ring.matches("/[A-Za-z0-9._/-]{3,200}") && !ring.contains("/../"), t("That is not a file of keys: {0}", ring));
        check(ADDRESS.matcher(key.strip()).matches(), t("The address of its key starts with http:// or https:// and has no spaces"));
        return given("name", "") + given("uri", key.strip()) + given("suite", "") + given("parts", "") + given("arch", "")
                + given("key", key.strip()) + given("file", file) + given("ring", ring) + given("from", "") + "\n" + SOURCE;
    }

    /** Has a source follow this version of the system, and puts back what was written when it has nothing for it. */
    static String follows(String file, int line, String from, String to) {
        check(SOURCE_FILE.matcher(file).matches(), t("That is not one of apt's own source files: {0}", file));
        check(line > 0 && line < 100000, t("That is not a line number: {0}", line));
        check(from.matches("[a-z][a-z0-9]{1,30}") && to.matches("[a-z][a-z0-9]{1,30}"), t("A suite is a name such as bookworm or stable"));
        return given("name", "") + given("uri", "") + given("suite", "") + given("parts", "") + given("arch", "") + given("key", "")
                + given("ring", "") + given("file", file) + given("line", String.valueOf(line)) + given("from", from) + given("to", to)
                + "\n" + SOURCE;
    }

    private static String given(String name, String value) {
        return name + "=" + ShellQuote.quote(value) + " ";
    }

    private static void check(boolean right, String otherwise) {
        if (!right) {
            throw new IllegalArgumentException(otherwise);
        }
    }
}
