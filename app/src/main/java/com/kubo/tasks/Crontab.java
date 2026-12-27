package com.kubo.tasks;

import com.kubo.model.tasks.CronJob;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.model.tasks.CronSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of a crontab or of a system cron file: its lines read, and one of them changed. Every other line stays as it
 * was, down to its spaces.
 */
public final class Crontab {

    private static final Pattern ENV = Pattern.compile("^([A-Za-z_][A-Za-z0-9_]*)\\s*=\\s*(.*)$");
    private static final Pattern WORD = Pattern.compile("\\S+");
    /** What a name written above a line may be: longer, it is a remark and not a name. */
    private static final int NAME = 60;
    /** Where the programs of a server are. */
    private static final String FOLDERS = "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin";

    public enum Change { OFF, ON, DELETE }

    private Crontab() {
    }

    // Reading

    /**
     * The lines of one source that cron runs, the ones Kubo turned off, and the ones cron would not take, which make it
     * leave out the whole file on Debian. A comment just above a line names it, the way people label their crontabs.
     */
    public static List<CronJob> jobs(CronSource source) {
        List<CronJob> jobs = new ArrayList<>();
        List<String> lines = source.lines();
        Map<String, String> env = new LinkedHashMap<>();
        String comment = "";
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).strip();
            boolean off = isOff(line);
            if (off) {
                line = line.substring(CronJob.OFF.strip().length()).strip();
            }
            if (line.isEmpty()) {
                comment = "";
                continue;
            }
            if (!off && line.startsWith("#")) {
                comment = isName(line, source.kind()) ? line.replaceFirst("^#+", "").strip() : "";
                continue;
            }
            Matcher setting = ENV.matcher(line);
            if (!off && setting.matches()) {
                env.put(setting.group(1), unquoted(setting.group(2)));
                comment = "";
                continue;
            }
            jobs.add(job(source, i, line, comment, off).with(env));
            comment = "";
        }
        return jobs;
    }

    /** What the lines of a source set for whatever is written at its end: PATH, MAILTO. */
    public static Map<String, String> settings(CronSource source) {
        Map<String, String> env = new LinkedHashMap<>();
        for (String line : source.lines()) {
            Matcher setting = ENV.matcher(line.strip());
            if (setting.matches()) {
                env.put(setting.group(1), unquoted(setting.group(2)));
            }
        }
        return env;
    }

    private static boolean isOff(String line) {
        return line.startsWith(CronJob.OFF.strip());
    }

    /** A comment that names the line under it, and not a line somebody turned off by hand. */
    private static boolean isName(String line, CronSource.Kind kind) {
        String text = line.replaceFirst("^#+", "").strip();
        if (text.isEmpty() || text.length() > NAME) {
            return false;
        }
        CronJob job = job(new CronSource(kind, "-", ""), 0, text, "", false);
        return job.command().isEmpty() || job.parsedSchedule() == null;
    }

    private static CronJob job(CronSource source, int index, String line, String title, boolean off) {
        boolean file = source.kind() == CronSource.Kind.FILE;
        int fields = (line.startsWith("@") ? 1 : 5) + (file ? 1 : 0);
        int end = after(line, fields);
        List<String> taken = List.of(line.substring(0, end).strip().split("\\s+"));
        if (taken.size() < fields) {
            return new CronJob(source, index, file ? "root" : source.name(), line, "", title, off);
        }
        return new CronJob(source, index, file ? taken.get(fields - 1) : source.name(),
                String.join(" ", file ? taken.subList(0, fields - 1) : taken), line.substring(end).strip(), title, off);
    }

    /** Where the words of the schedule, and of the user, end. */
    private static int after(String line, int fields) {
        Matcher words = WORD.matcher(line);
        int end = 0;
        for (int i = 0; i < fields && words.find(); i++) {
            end = words.end();
        }
        return end;
    }

    private static String unquoted(String value) {
        String text = value.strip();
        return text.length() >= 2 && (text.startsWith("\"") && text.endsWith("\"") || text.startsWith("'") && text.endsWith("'"))
                ? text.substring(1, text.length() - 1) : text;
    }

    /**
     * A crontab as {@code crontab -l} gives it. Read straight from the spool, Debian's and Ubuntu's carry three lines of
     * header that {@code crontab -l} leaves out and {@code crontab -} writes back itself: kept, the text would never
     * match a fresh reading, and every change would be refused as made meanwhile.
     */
    static String withoutHeader(String text) {
        if (text == null || !text.startsWith("# DO NOT EDIT THIS FILE")) {
            return text;
        }
        String[] lines = text.split("\n", -1);
        int skip = 1;
        while (skip < 3 && skip < lines.length && lines[skip].startsWith("# (")) {
            skip++;
        }
        return String.join("\n", Arrays.copyOfRange(lines, skip, lines.length));
    }

    static String ended(String text) {
        String trimmed = text.replaceAll("\\s+$", "");
        return trimmed.isEmpty() ? "" : trimmed + "\n";
    }

    // Changing

    /** The text with one line turned off, on again, or gone. */
    public static String with(String text, int index, Change change) {
        List<String> lines = lines(text, index);
        String line = lines.get(index);
        switch (change) {
            case OFF -> {
                if (!isOff(line.strip())) {
                    lines.set(index, CronJob.OFF + line.strip());
                }
            }
            case ON -> lines.set(index, isOff(line.strip()) ? line.strip().substring(CronJob.OFF.strip().length()).strip()
                    : line);
            case DELETE -> {
                lines.remove(index);
                // The name written just above it goes with it, unless it heads other lines too.
                boolean named = index > 0 && isComment(lines.get(index - 1))
                        && lines.get(index - 1).strip().replaceFirst("^#+", "").strip().length() <= NAME;
                boolean alone = index >= lines.size() || lines.get(index).isBlank() || isComment(lines.get(index));
                if (named && alone) {
                    lines.remove(index - 1);
                }
            }
        }
        return ended(String.join("\n", lines));
    }

    /** The text with a line put in place of another, the name above it kept or written. */
    public static String replaced(String text, int index, String title, String line) {
        List<String> lines = lines(text, index);
        lines.set(index, line);
        if (title != null && !title.isBlank()) {
            if (index > 0 && isComment(lines.get(index - 1))) {
                lines.set(index - 1, "# " + title.strip());
            } else {
                lines.add(index, "# " + title.strip());
            }
        }
        return ended(String.join("\n", lines));
    }

    /** The text with another command on this line, its schedule, its user and whether it is off left as they are. */
    public static String withCommand(String text, int index, CronSource.Kind kind, String command) {
        List<String> lines = lines(text, index);
        String line = lines.get(index);
        String before = isOff(line.strip()) ? CronJob.OFF : "";
        String bare = before.isEmpty() ? line : line.strip().substring(CronJob.OFF.strip().length()).strip();
        int fields = (bare.strip().startsWith("@") ? 1 : 5) + (kind == CronSource.Kind.FILE ? 1 : 0);
        int end = after(bare, fields);
        String gap = bare.substring(end).replaceFirst("(?s)^(\\s*).*$", "$1");
        lines.set(index, before + bare.substring(0, end) + (gap.isEmpty() ? " " : gap) + command);
        return ended(String.join("\n", lines));
    }

    /** The text with a new line at the end, its name written above it. */
    public static String added(String text, String title, String line) {
        StringBuilder out = new StringBuilder(ended(text));
        if (out.length() > 0) {
            out.append('\n');
        }
        if (title != null && !title.isBlank()) {
            out.append("# ").append(title.strip()).append('\n');
        }
        return out.append(line).append('\n').toString();
    }

    /** The text with this folder among the ones where cron looks for the programs of this line, and of the ones below. */
    public static String withFolder(String text, int index, String folder) {
        List<String> lines = lines(text, index);
        for (int i = index - 1; i >= 0; i--) {
            Matcher setting = ENV.matcher(lines.get(i).strip());
            if (setting.matches() && setting.group(1).equals("PATH")) {
                String value = setting.group(2).strip();
                boolean quoted = value.endsWith("\"") || value.endsWith("'");
                if (!List.of(unquoted(value).split(":")).contains(folder)) {
                    lines.set(i, "PATH=" + (quoted ? value.substring(0, value.length() - 1) + ":" + folder
                            + value.charAt(value.length() - 1) : value + ":" + folder));
                }
                return ended(String.join("\n", lines));
            }
        }
        lines.add(0, "PATH=" + FOLDERS + (List.of(FOLDERS.split(":")).contains(folder) ? "" : ":" + folder));
        return ended(String.join("\n", lines));
    }

    private static boolean isComment(String line) {
        return line.strip().startsWith("#") && !isOff(line.strip());
    }

    private static List<String> lines(String text, int index) {
        List<String> lines = new ArrayList<>(List.of(text.split("\\R", -1)));
        if (index < 0 || index >= lines.size()) {
            throw new IllegalArgumentException("That line is not in the file any more");
        }
        return lines;
    }

    /** A line from its parts; the user only in a system file. */
    public static String line(String schedule, String user, String command) {
        return schedule.strip() + (user == null || user.isBlank() ? "" : " " + user.strip()) + " " + command.strip();
    }

    /**
     * What is wrong with a line about to be written, or null. A schedule cron would not take, a command over several
     * lines, a name that would break the comment above it.
     */
    public static String problem(String schedule, String command, String title) {
        try {
            CronSchedule.parse(schedule);
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        if (command == null || command.isBlank()) {
            return "it needs something to run";
        }
        if (command.contains("\n") || command.contains("\r")) {
            return "the command stays on one line";
        }
        return title != null && (title.contains("\n") || title.contains("\r")) ? "the name stays on one line" : null;
    }
}
