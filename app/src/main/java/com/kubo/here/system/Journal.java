package com.kubo.here.system;

import com.kubo.here.Here;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;

import java.io.IOException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** The journals of Windows, asked as {@code journalctl} is. */
public abstract class Journal {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssxx");
    private static final DateTimeFormatter PRECISE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxx");
    private static final DateTimeFormatter SHORT = DateTimeFormatter.ofPattern("MMM dd HH:mm:ss", Locale.ENGLISH);
    private static final Pattern AGO = Pattern.compile("(\\d+) ?(s|sec|second|min|minute|h|hour|d|day|week)s? ago");

    public record Line(long at, String who, String pid, String said) {
    }

    private final Readings system;

    protected Journal(Readings system) {
        this.system = system;
    }

    public int journalctl(Call call) throws IOException, InterruptedException {
        Set<String> units = new LinkedHashSet<>();
        Set<String> tags = new LinkedHashSet<>();
        String form = "short";
        Pattern like = null;
        long since = 0;
        long until = 0;
        int most = 1000;
        boolean back = false;
        boolean kernel = false;
        boolean follow = false;
        boolean quiet = false;
        List<String> args = call.args();
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            int equal = arg.startsWith("--") ? arg.indexOf('=') : -1;
            String key = equal > 0 ? arg.substring(0, equal) : arg.length() > 2 && arg.matches("-[untogS].+") ? arg.substring(0, 2) : arg;
            String given = equal > 0 ? arg.substring(equal + 1) : key.length() < arg.length() ? arg.substring(2) : null;
            boolean takes = key.matches("-[untogSU]|--(unit|lines|identifier|output|grep|since|until|file)");
            if (takes && given == null) {
                given = i + 1 < args.size() ? args.get(++i) : "";
            }
            switch (key) {
                case "-u", "--unit" -> units.add(given);
                case "-t", "--identifier" -> tags.add(given);
                case "-n", "--lines" -> most = given.matches("\\d+") ? Integer.parseInt(given) : most;
                case "-o", "--output" -> form = given;
                case "-g", "--grep" -> like = Pattern.compile(given, Pattern.CASE_INSENSITIVE);
                case "-S", "--since" -> since = moment(given);
                case "-U", "--until" -> until = moment(given);
                case "-r", "--reverse" -> back = true;
                case "-k", "--dmesg" -> kernel = true;
                case "-b", "--boot" -> since = Math.max(since, system.boot());
                case "-f", "--follow" -> follow = true;
                case "-q", "--quiet" -> quiet = true;
                case "--rotate" -> { }
                default -> {
                    if (key.startsWith("--vacuum")) {
                        return call.fail(system.machine("kernel") + " keeps its journals to a size of its own");
                    }
                }
            }
        }
        if (most == 0) {
            return 0;
        }
        List<Line> lines = read(units, tags, kernel, Math.min(most, 5000), since, until);
        if (!back) {
            Collections.reverse(lines);
        }
        if (lines.isEmpty() && !quiet && !follow) {
            call.line("-- No entries --");
        }
        long last = System.currentTimeMillis();
        for (Line line : lines) {
            last = Math.max(last, line.at());
            tell(call, line, form, like);
        }
        while (follow) {
            call.out().flush();
            call.check();
            Thread.sleep(1500);
            List<Line> more = read(units, tags, kernel, 500, last + 1, 0);
            Collections.reverse(more);
            for (Line line : more) {
                last = Math.max(last, line.at());
                tell(call, line, form, like);
            }
        }
        return 0;
    }

    /**
     * What was written, the newest first.
     *
     * @param since in milliseconds, or 0
     */
    protected abstract List<Line> read(Set<String> units, Set<String> tags, boolean kernel, int most, long since, long until) throws IOException, InterruptedException;

    private static void tell(Call call, Line line, String form, Pattern like) throws IOException {
        if (like != null && !like.matcher(line.said()).find()) {
            return;
        }
        String said = line.said().replace("\u0001", "\n");
        if (form.equals("cat")) {
            call.line(said);
            return;
        }
        OffsetDateTime at = Instant.ofEpochMilli(line.at()).atZone(ZoneId.systemDefault()).toOffsetDateTime();
        String when = switch (form) {
            case "short-iso" -> ISO.format(at);
            case "short-iso-precise" -> PRECISE.format(at);
            case "short-unix" -> line.at() / 1000 + "." + String.format("%03d000", line.at() % 1000);
            default -> SHORT.format(at);
        };
        String head = when + " " + Bytes.in(Here.name()) + " " + line.who() + (line.pid().isEmpty() || line.pid().equals("0") ? "" : "[" + line.pid() + "]") + ": ";
        call.line(head + said.replace("\n", "\n" + " ".repeat(4)));
    }

    /** A moment as journalctl takes them: {@code @1700000000}, {@code 14 days ago} or a date. */
    private long moment(String said) {
        String text = said.strip();
        if (text.startsWith("@")) {
            return (long) (Double.parseDouble(text.substring(1)) * 1000);
        }
        Matcher ago = AGO.matcher(text);
        if (ago.matches()) {
            long one = switch (ago.group(2)) {
                case "min", "minute" -> 60;
                case "h", "hour" -> 3600;
                case "d", "day" -> 86_400;
                case "week" -> 604_800;
                default -> 1;
            };
            return System.currentTimeMillis() - 1000 * one * Long.parseLong(ago.group(1));
        }
        try {
            return java.time.LocalDateTime.parse(text.replace(' ', 'T') + (text.length() == 10 ? "T00:00:00" : "")).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
        } catch (java.time.DateTimeException odd) {
            return text.equals("today") ? java.time.LocalDate.now().atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() : 0;
        }
    }
}
