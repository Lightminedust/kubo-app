package com.kubo.model.services;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * What systemd says of one service besides how it stands: its files, the program it runs, what it takes, when it
 * started, and the services it is tied to.
 *
 * @param said the properties as systemd names them, without those that are not set
 */
public record UnitFacts(Map<String, String> said) {

    public static final UnitFacts UNKNOWN = new UnitFacts(Map.of());

    /** systemd writes its times in the zone it is asked for, which is UTC here. */
    private static final Pattern STAMP = Pattern.compile("(\\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2}:\\d{2}) UTC");
    private static final DateTimeFormatter STAMP_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.ROOT);
    private static final Pattern COMMAND = Pattern.compile("^\\{ path=(.*?) ; argv\\[]=(.*?)(?: ; ignore_errors=.*)?$");

    public UnitFacts {
        said = Map.copyOf(said);
    }

    public static UnitFacts of(Map<String, UnitFacts> facts, String unit) {
        return facts.getOrDefault(unit, UNKNOWN);
    }

    public String text(String property) {
        return said.getOrDefault(property, "").strip();
    }

    // Where it comes from

    public String file() {
        return text("FragmentPath");
    }

    /** The files that change what its own says. */
    public List<String> dropIns() {
        return words("DropInPaths");
    }

    /** Written on this server by somebody, not brought by a package. */
    public boolean written(String unit) {
        // snapd writes its units in the same folder: they are its own, not somebody's.
        return file().startsWith(Removal.LOCAL) && !unit.startsWith("snap.") && !unit.startsWith("snap-");
    }

    /** One of its files was written since systemd read them. */
    public boolean stale() {
        return text("NeedDaemonReload").equals("yes");
    }

    /** It can read its settings again without being stopped. */
    public boolean reloads() {
        return text("CanReload").equals("yes");
    }

    // What it runs

    /** Its program, empty when systemd names none. */
    public String program() {
        return command(1);
    }

    /** Its program with what it is given, the last one when it runs several one after another. */
    public String command() {
        return command(2);
    }

    private String command(int part) {
        String[] all = text("ExecStart").split("\n");
        Matcher command = COMMAND.matcher(all[all.length - 1].strip());
        return command.matches() ? command.group(part).strip() : "";
    }

    /** The folder it works in, empty when it was given none. */
    public String folder() {
        String folder = text("WorkingDirectory").replaceFirst("^[!-]", "");
        return folder.startsWith("/") ? folder : "";
    }

    public List<String> environment() {
        return text("EnvironmentFiles").lines().map(line -> line.replaceFirst(" \\(ignore_errors=\\w+\\)$", "").strip())
                .filter(path -> path.startsWith("/")).toList();
    }

    /** The account it runs as: root when it was given none. */
    public String account() {
        String user = text("User");
        return user.isEmpty() ? "root" : user;
    }

    /** The main process, 0 when it has none. */
    public int pid() {
        return (int) Math.max(0, number("MainPID"));
    }

    public String group() {
        return text("ControlGroup");
    }

    /** What it says of itself, in its own words. */
    public String says() {
        return text("StatusText");
    }

    // What it takes

    /** In bytes, -1 when it is not counted. */
    public long memory() {
        return bytes("MemoryCurrent");
    }

    /** The most memory it may take, -1 for no limit. */
    public long memoryLimit() {
        return bytes("MemoryMax");
    }

    /** systemd answers the largest number it has for what it does not count. */
    private long bytes(String property) {
        long bytes = number(property);
        return bytes < 0 || bytes > 1L << 50 ? -1 : bytes;
    }

    /** How long processors worked for it since it started, null when that is not counted. */
    public Duration worked() {
        long nanos = number("CPUUsageNSec");
        return nanos < 0 ? null : Duration.ofNanos(nanos);
    }

    /** The most it may take of the processors, in cores; 0 for no limit. */
    public double coresLimit() {
        Duration each = Lasting.parse(text("CPUQuotaPerSecUSec"));
        return each == null ? 0 : each.toNanos() / 1e9;
    }

    /** How many threads and processes it has, 0 when that is not counted. */
    public int tasks() {
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, number("TasksCurrent")));
    }

    // How it went

    /** When it last started, null when it never did. */
    public Instant since() {
        return moment("ActiveEnterTimestamp");
    }

    /** When it last stopped, null when it never did. */
    public Instant stopped() {
        return moment("InactiveEnterTimestamp");
    }

    /** When it last read its settings: when it started, or was last asked to read them again. */
    public Instant settled() {
        Instant since = since();
        Instant changed = moment("StateChangeTimestamp");
        return since == null || changed != null && changed.isAfter(since) ? changed : since;
    }

    /** When it was asked to start with the server, counted from its kernel; null when that was later, or never. */
    public Duration began(long booted) {
        return startup(booted) == null ? null : Duration.ofNanos(number("InactiveExitTimestampMonotonic") * 1000);
    }

    /** How long it took to start with the server, null when it started otherwise since, or did not take any time. */
    public Duration startup(long booted) {
        long began = number("InactiveExitTimestampMonotonic");
        long done = number("ActiveEnterTimestampMonotonic");
        return began <= 0 || done <= began || booted > 0 && began > booted ? null : Duration.ofNanos((done - began) * 1000);
    }

    /** systemd's word for how it ended: "success", "exit-code", "oom-kill"… */
    public String result() {
        String result = text("Result");
        return result.isEmpty() ? "success" : result;
    }

    /** What its program ended with: a code, or the number of a signal when {@link #killed}. */
    public int status() {
        return (int) Math.max(0, number("ExecMainStatus"));
    }

    /** A signal ended its program: it did not end by itself. */
    public boolean killed() {
        return number("ExecMainCode") >= 2;
    }

    /** What systemd does when it dies: "no", "always", "on-failure"…; empty when that was not read. */
    public String policy() {
        return text("Restart");
    }

    /** How long systemd waits before it starts it again. */
    public Duration pause() {
        return Lasting.parse(text("RestartUSec"));
    }

    /** How long systemd waits for it to be up: a minute and a half when nobody said otherwise. */
    public Duration patience() {
        Duration given = Lasting.parse(text("TimeoutStartUSec"));
        return given == null ? Duration.ofSeconds(90) : given;
    }

    /** How many times systemd started it again since somebody last did. */
    public int restarts() {
        return (int) Math.max(0, number("NRestarts"));
    }

    // What it is tied to

    /** The timers, sockets and paths that start it. */
    public List<String> starters() {
        return words("TriggeredBy");
    }

    /** The services it does not run without. */
    public List<String> needs() {
        return services("Requires", "BindsTo", "Requisite");
    }

    /** The services that stop when it does. */
    public List<String> holds() {
        return services("RequiredBy", "RequisiteOf", "BoundBy", "ConsistsOf", "PropagatesStopTo");
    }

    private List<String> services(String... properties) {
        Set<String> names = new LinkedHashSet<>();
        for (String property : properties) {
            words(property).stream().filter(name -> name.endsWith(".service")).forEach(names::add);
        }
        return List.copyOf(names);
    }

    private List<String> words(String property) {
        return Stream.of(text(property).split("\\s+")).filter(word -> !word.isEmpty()).toList();
    }

    private long number(String property) {
        try {
            return Long.parseLong(text(property));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private Instant moment(String property) {
        return moment(text(property), 0);
    }

    private static Instant moment(String text, int from) {
        Matcher stamp = STAMP.matcher(text);
        try {
            return stamp.find(from) ? LocalDateTime.parse(stamp.group(1), STAMP_FORMAT).toInstant(ZoneOffset.UTC) : null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** A time as systemd writes it, null when it is none. */
    public static Instant parseMoment(String text) {
        return text == null ? null : moment(text, 0);
    }

    /** Every file of its command and of its environment, whole, in the order they are named. */
    public List<String> reads() {
        List<String> paths = new ArrayList<>(environment());
        String[] words = command().split("\\s+");
        for (int i = 1; i < words.length; i++) {
            String word = words[i].replaceFirst("^-{1,2}[A-Za-z][\\w.-]*=", "").replaceFirst("^@", "");
            if (word.startsWith("/")) {
                paths.add(word);
            } else if (!folder().isEmpty() && word.matches("(\\./)?[\\w][\\w./-]*\\.\\w+")) {
                paths.add(folder() + "/" + word.replaceFirst("^\\./", ""));
            }
        }
        return paths;
    }
}
