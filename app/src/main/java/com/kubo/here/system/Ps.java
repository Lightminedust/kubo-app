package com.kubo.here.system;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Tool;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

/** {@code ps}, from what this system says of its processes. */
public final class Ps implements Tool {

    private static final DateTimeFormatter LONG = DateTimeFormatter.ofPattern("EEE MMM ppd HH:mm:ss yyyy", Locale.ENGLISH);

    private final Readings readings;
    private final long memory;

    /** @param memory all there is in this computer, in bytes */
    public Ps(Readings readings, long memory) {
        this.readings = readings;
        this.memory = memory;
    }

    /** A column: what it is asked by, and what is written over it. */
    private record Column(String key, String head) {
    }

    @Override
    public int run(Call call) throws IOException, InterruptedException {
        List<Column> columns = new ArrayList<>();
        List<Predicate<Task>> kept = new ArrayList<>();
        List<String> sorts = new ArrayList<>();
        boolean every = false;
        boolean bare = false;
        boolean users = false;
        boolean full = false;
        List<String> args = call.args();
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.startsWith("--")) {
                int equal = arg.indexOf('=');
                String name = equal < 0 ? arg : arg.substring(0, equal);
                switch (name) {
                    case "--no-headers", "--no-heading", "--noheaders" -> bare = true;
                    case "--sort" -> sorts.addAll(List.of((equal < 0 ? args.get(++i) : arg.substring(equal + 1)).split(",")));
                    case "--ppid" -> kept.add(parents(equal < 0 ? args.get(++i) : arg.substring(equal + 1)));
                    case "--pid" -> kept.add(pids(equal < 0 ? args.get(++i) : arg.substring(equal + 1)));
                    default -> {
                    }
                }
                continue;
            }
            boolean dash = arg.startsWith("-");
            for (int at = dash ? 1 : 0; at < arg.length(); at++) {
                char c = arg.charAt(at);
                if (dash ? "opCuUgGt".indexOf(c) >= 0 : "opU".indexOf(c) >= 0) {
                    String value = at + 1 < arg.length() ? arg.substring(at + 1) : ++i < args.size() ? args.get(i) : "";
                    switch (c) {
                        case 'o' -> columns(value, columns);
                        case 'p' -> kept.add(pids(value));
                        case 'C' -> kept.add(names(value));
                        case 'u', 'U' -> kept.add(users(value));
                        default -> {
                        }
                    }
                    break;
                }
                switch (c) {
                    case 'e', 'A' -> every |= dash;
                    case 'a', 'x' -> every |= !dash || arg.contains("x");
                    case 'u' -> users = true;
                    case 'h' -> bare = true;
                    case 'f' -> full |= dash;
                    default -> {
                        if (!dash && Character.isDigit(c)) {
                            kept.add(pids(arg.substring(at)));
                            at = arg.length();
                        }
                    }
                }
            }
        }
        if (columns.isEmpty()) {
            columns(users ? "user,pid,%cpu,%mem,vsz,rss,tty,stat,start,time,args" : full ? "user,pid,ppid,c,stime,tty,time,cmd" : "pid,tty,time,comm",
                    columns);
        }
        List<Task> all = new ArrayList<>();
        for (Task task : readings.tasks()) {
            boolean wanted = kept.isEmpty() ? every || task.user().equals(Bytes.in(com.kubo.here.Here.account())) : kept.stream().anyMatch(one -> one.test(task));
            if (wanted) {
                all.add(task);
            }
        }
        long now = System.currentTimeMillis();
        for (int i = sorts.size() - 1; i >= 0; i--) {
            String key = sorts.get(i);
            boolean down = key.startsWith("-");
            String of = key.replaceFirst("^[+-]", "");
            Comparator<Task> order = numeric(of) ? Comparator.comparingDouble(task -> number(task, of, now)) : Comparator.comparing(task -> value(task, of, now));
            all.sort(down ? order.reversed() : order);
        }
        List<String[]> rows = new ArrayList<>();
        if (!bare && columns.stream().anyMatch(one -> !one.head().isEmpty())) {
            rows.add(columns.stream().map(Column::head).toArray(String[]::new));
        }
        for (Task task : all) {
            rows.add(columns.stream().map(one -> value(task, one.key(), now)).toArray(String[]::new));
        }
        int[] widths = new int[columns.size()];
        rows.forEach(row -> {
            for (int i = 0; i < row.length; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        });
        for (String[] row : rows) {
            StringBuilder line = new StringBuilder();
            for (int i = 0; i < row.length; i++) {
                String pad = " ".repeat(widths[i] - row[i].length());
                boolean right = numeric(columns.get(i).key());
                line.append(i == 0 ? "" : " ").append(right ? pad + row[i] : row[i] + (i == row.length - 1 ? "" : pad));
            }
            call.line(line.toString());
        }
        return all.isEmpty() ? 1 : 0;
    }

    private static void columns(String list, List<Column> to) {
        // name=TITLE takes all that follows as the title.
        int equal = list.indexOf('=');
        String names = equal < 0 ? list : list.substring(0, equal);
        String[] parts = names.split("[, ]+");
        for (int i = 0; i < parts.length; i++) {
            if (!parts[i].isEmpty()) {
                boolean titled = equal >= 0 && i == parts.length - 1;
                String title = titled ? list.substring(equal + 1) : head(parts[i]);
                // pid=,ppid=,comm= is as many columns without a title.
                if (titled && title.startsWith(",")) {
                    to.add(new Column(parts[i], ""));
                    columns(title.substring(1), to);
                    return;
                }
                to.add(new Column(parts[i], title));
            }
        }
    }

    private static String head(String key) {
        return switch (key) {
            case "args", "cmd", "command" -> key.equals("args") ? "COMMAND" : key.equals("cmd") ? "CMD" : "COMMAND";
            case "comm", "ucmd" -> "COMMAND";
            case "pcpu", "%cpu" -> "%CPU";
            case "pmem", "%mem" -> "%MEM";
            case "etime", "etimes" -> "ELAPSED";
            case "cputime", "time", "cputimes", "times" -> "TIME";
            case "lstart" -> "STARTED";
            case "start", "start_time", "stime" -> key.equals("stime") ? "STIME" : "START";
            case "state", "s" -> "S";
            case "tt", "tty", "tname" -> "TTY";
            case "euser", "user", "uname" -> "USER";
            default -> key.toUpperCase(Locale.ROOT);
        };
    }

    private static Set<String> list(String value) {
        return new HashSet<>(List.of(value.strip().split("[, ]+")));
    }

    private static Predicate<Task> pids(String value) {
        Set<String> all = list(value);
        return task -> all.contains(Long.toString(task.pid()));
    }

    private static Predicate<Task> parents(String value) {
        Set<String> all = list(value);
        return task -> all.contains(Long.toString(task.parent()));
    }

    private static Predicate<Task> names(String value) {
        Set<String> all = list(value);
        return task -> all.contains(task.name());
    }

    private static Predicate<Task> users(String value) {
        Set<String> all = list(value);
        return task -> all.contains(task.user()) || task.user().equals(Bytes.in(com.kubo.here.Here.account())) && all.contains(Integer.toString(Ids.mine()));
    }

    private static boolean numeric(String key) {
        return switch (key) {
            case "pid", "ppid", "pgid", "sid", "uid", "pcpu", "%cpu", "c", "pmem", "%mem", "rss", "rssize", "vsz", "vsize", "sz", "etimes", "etime",
                 "cputimes", "times", "nlwp", "thcount", "ni", "pri", "psr", "time", "cputime" -> true;
            default -> false;
        };
    }

    private double number(Task task, String key, long now) {
        double age = Math.max(1, now - task.born());
        return switch (key) {
            case "ppid" -> task.parent();
            case "pcpu", "%cpu", "c" -> task.busy() * 100.0 / age;
            case "pmem", "%mem", "rss", "rssize" -> task.resident();
            case "vsz", "vsize", "sz" -> task.virtual();
            case "etimes", "etime" -> age;
            case "cputimes", "times", "time", "cputime" -> task.busy();
            case "nlwp", "thcount" -> task.threads();
            default -> task.pid();
        };
    }

    private String value(Task task, String key, long now) {
        long age = task.born() == 0 ? 0 : Math.max(0, (now - task.born()) / 1000);
        return switch (key) {
            case "pid", "pgid", "tgid", "lwp", "tid" -> Long.toString(task.pid());
            case "ppid" -> Long.toString(task.parent());
            case "sid", "sess", "session" -> Integer.toString(task.session());
            case "user", "euser", "uname", "ruser" -> task.user();
            case "group", "egroup" -> task.user();
            case "uid", "euid" -> Integer.toString(Ids.of(task.user()));
            case "comm", "ucmd", "ucomm" -> task.name();
            case "args", "cmd", "command" -> task.line();
            case "exe" -> task.path();
            case "pcpu", "%cpu" -> String.format(Locale.ROOT, "%.1f", task.busy() * 100.0 / Math.max(1, now - task.born()));
            case "c" -> Long.toString(Math.round(task.busy() * 100.0 / Math.max(1, now - task.born())));
            case "pmem", "%mem" -> String.format(Locale.ROOT, "%.1f", task.resident() * 100.0 / Math.max(1, memory));
            case "rss", "rssize", "rsz" -> Long.toString(task.resident() / 1024);
            case "vsz", "vsize" -> Long.toString(task.virtual() / 1024);
            case "sz" -> Long.toString(task.virtual() / 4096);
            case "etimes" -> Long.toString(age);
            case "etime" -> span(age);
            case "cputimes", "times" -> Long.toString(task.busy() / 1000);
            case "time", "cputime" -> whole(task.busy() / 1000);
            // Neither says whether it waits or runs: it is there.
            case "stat", "state", "s" -> "S";
            case "nlwp", "thcount" -> Integer.toString(task.threads());
            case "tty", "tt", "tname" -> "?";
            case "lstart" -> LONG.format(at(task.born()));
            case "start", "start_time", "stime", "bsdstart" -> age < 86_400 ? String.format("%tR", at(task.born())) : String.format(Locale.ENGLISH, "%1$tb%1$td", at(task.born()));
            case "ni" -> "0";
            case "pri" -> "19";
            case "unit" -> task.unit().isEmpty() ? "-" : task.unit();
            case "cgroup" -> task.unit().isEmpty() ? "-" : "0::/system.slice/" + task.unit();
            default -> "-";
        };
    }

    private static LocalDateTime at(long moment) {
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(moment), ZoneId.systemDefault());
    }

    /** {@code [[dd-]hh:]mm:ss}. */
    private static String span(long seconds) {
        long days = seconds / 86_400;
        long hours = seconds / 3600 % 24;
        String rest = String.format("%02d:%02d", seconds / 60 % 60, seconds % 60);
        return days > 0 ? String.format("%d-%02d:%s", days, hours, rest) : hours > 0 ? String.format("%02d:%s", hours, rest) : rest;
    }

    private static String whole(long seconds) {
        long days = seconds / 86_400;
        return (days > 0 ? days + "-" : "") + String.format("%02d:%02d:%02d", seconds / 3600 % 24, seconds / 60 % 60, seconds % 60);
    }
}
