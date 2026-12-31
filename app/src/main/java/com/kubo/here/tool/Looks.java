package com.kubo.here.tool;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Facts;
import com.kubo.platform.Host;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The commands that tell of files without changing them. */
final class Looks {

    private static final boolean WINDOWS = Host.isWindows();
    private static final long CLUSTER = 4096;

    private Looks() {
    }

    // Names

    static int basename(Call call) throws IOException {
        Options options = Options.of(call, "+as:z", "suffix>s", "multiple>a");
        List<String> rest = options.rest();
        if (rest.isEmpty()) {
            return call.fail("missing operand");
        }
        String suffix = options.get("s") != null ? options.get("s") : rest.size() > 1 && !options.has("a") ? rest.get(1) : "";
        for (String one : options.has("a") || options.has("s") ? rest : rest.subList(0, 1)) {
            String plain = one.length() > 1 ? one.replaceAll("(?<=.)/+$", "") : one;
            String name = plain.equals("/") ? plain : plain.substring(plain.lastIndexOf('/') + 1);
            call.line(name.length() > suffix.length() && name.endsWith(suffix) ? name.substring(0, name.length() - suffix.length()) : name);
        }
        return 0;
    }

    static int dirname(Call call) throws IOException {
        Options options = Options.of(call, "+z");
        if (options.rest().isEmpty()) {
            return call.fail("missing operand");
        }
        for (String one : options.rest()) {
            String plain = one.replaceAll("(?<=.)/+$", "");
            int slash = plain.lastIndexOf('/');
            String folder = slash < 0 ? "." : plain.substring(0, slash).replaceAll("(?<=.)/+$", "");
            call.line(folder.isEmpty() ? "/" : folder);
        }
        return 0;
    }

    static int readlink(Call call) throws IOException {
        Options options = Options.of(call, "femnqsz", "canonicalize>f", "canonicalize-existing>e", "canonicalize-missing>m", "no-newline>n",
                "zero>z", "no-symlinks>s", "strip>s");
        if (options.wrong() != null || options.rest().isEmpty()) {
            return call.fail(options.wrong() == null ? "missing operand" : options.wrong());
        }
        boolean link = call.name().equals("readlink") && !options.has("f") && !options.has("e") && !options.has("m");
        String end = options.has("n") ? "" : options.has("z") ? "\0" : "\n";
        int status = 0;
        for (String one : options.rest()) {
            String path = call.path(one);
            if (link) {
                Facts facts = call.disk().facts(path, false);
                if (facts == null || facts.kind() != 'l') {
                    status = 1;
                } else {
                    call.say(facts.target() + end);
                }
                continue;
            }
            try {
                boolean there = options.has("e") && !call.disk().there(path);
                if (there || !options.has("m") && call.disk().facts(parent(path), true) == null) {
                    throw new java.nio.file.NoSuchFileException(path);
                }
                call.say((options.has("s") ? path : call.disk().real(path, true)) + end);
            } catch (IOException e) {
                status = call.name().equals("realpath") && !options.has("q") ? call.fail(one + ": " + Disk.why(e)) : 1;
            }
        }
        return status;
    }

    private static String parent(String path) {
        int slash = path.lastIndexOf('/');
        return slash <= 0 ? "/" : path.substring(0, slash);
    }

    // What a file is

    static String kind(Facts facts) {
        return switch (facts.kind()) {
            case 'd' -> "directory";
            case 'l' -> "symbolic link";
            case 'c' -> "character special file";
            case 'b' -> "block special file";
            case 'p' -> "fifo";
            case 's' -> "socket";
            default -> facts.size() == 0 ? "regular empty file" : "regular file";
        };
    }

    static int stat(Call call) throws IOException {
        Options options = Options.of(call, "c:Lft", "format>c", "printf=", "dereference>L", "file-system>f", "terse>t");
        String how = options.get("printf") != null ? options.get("printf") : options.get("c");
        if (options.wrong() != null || options.rest().isEmpty() || how == null) {
            return call.fail(options.wrong() != null ? options.wrong() : options.rest().isEmpty() ? "missing operand" : "only -c and --printf are known here");
        }
        int status = 0;
        for (String one : options.rest()) {
            String path = call.path(one);
            Facts facts;
            try {
                facts = call.disk().look(path, options.has("L"));
            } catch (IOException e) {
                status = call.fail("cannot statx '" + one + "': " + Disk.why(e));
                continue;
            }
            String said = options.has("f") ? store(call, how, one, path) : describe(call, how, one, path, facts);
            call.say(options.get("printf") != null ? AwkReader.escapes(said) : said + "\n");
        }
        return status;
    }

    private static String store(Call call, String how, String name, String path) throws IOException {
        FileStore store = Files.getFileStore(call.disk().must(path));
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < how.length(); i++) {
            char c = how.charAt(i);
            if (c != '%' || i + 1 >= how.length()) {
                out.append(c);
                continue;
            }
            out.append(switch (how.charAt(++i)) {
                case 'n' -> name;
                case 'S', 's' -> CLUSTER;
                case 'b' -> store.getTotalSpace() / CLUSTER;
                case 'f' -> store.getUnallocatedSpace() / CLUSTER;
                case 'a' -> store.getUsableSpace() / CLUSTER;
                case 'c', 'd' -> 0;
                case 'T' -> store.type().toLowerCase(java.util.Locale.ROOT);
                case '%' -> "%";
                default -> "?";
            });
        }
        return out.toString();
    }

    private static String describe(Call call, String how, String name, String path, Facts facts) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < how.length(); i++) {
            char c = how.charAt(i);
            if (c != '%' || i + 1 >= how.length()) {
                out.append(c);
                continue;
            }
            char kind = how.charAt(++i);
            out.append(switch (kind) {
                case 'n' -> name;
                case 'N' -> "'" + name + "'" + (facts.kind() == 'l' ? " -> '" + facts.target() + "'" : "");
                case 's' -> facts.size();
                case 'a' -> Integer.toOctalString(facts.mode());
                case 'A' -> facts.letters();
                case 'f' -> Integer.toHexString(facts.mode() | switch (facts.kind()) {
                    case 'd' -> 0040000;
                    case 'l' -> 0120000;
                    case 'c' -> 0020000;
                    case 'b' -> 0060000;
                    case 'p' -> 0010000;
                    case 's' -> 0140000;
                    default -> 0100000;
                });
                case 'F' -> kind(facts);
                case 'U' -> facts.owner();
                case 'G' -> facts.groupName();
                case 'u' -> facts.user();
                case 'g' -> facts.group();
                case 'h' -> facts.links();
                case 'i' -> facts.inode();
                case 'd' -> facts.device();
                case 'D' -> Long.toHexString(facts.device());
                case 'b' -> (facts.size() + CLUSTER - 1) / CLUSTER * (CLUSTER / 512);
                case 'B' -> 512;
                case 'o' -> CLUSTER;
                case 'm' -> mount(call, path);
                case 't', 'T' -> 0;
                case 'X' -> Math.floorDiv(facts.accessed(), 1_000_000_000L);
                case 'Y' -> Math.floorDiv(facts.modified(), 1_000_000_000L);
                case 'Z' -> Math.floorDiv(facts.changed(), 1_000_000_000L);
                case 'W' -> Math.floorDiv(facts.born(), 1_000_000_000L);
                case 'x', 'y', 'z', 'w' -> {
                    long at = kind == 'x' ? facts.accessed() : kind == 'y' ? facts.modified() : kind == 'z' ? facts.changed() : facts.born();
                    yield Dates.format("%Y-%m-%d %H:%M:%S.%N %z", Math.floorDiv(at, 1_000_000_000L), (int) Math.floorMod(at, 1_000_000_000L),
                            java.time.ZoneId.systemDefault());
                }
                case '%' -> "%";
                default -> "?";
            });
        }
        return out.toString();
    }

    static int ls(Call call) throws IOException {
        Options options = Options.of(call, "1aAdtrlhpFSRinosUXCgGqN", "all>a", "almost-all>A", "directory>d", "reverse>r", "color=?", "time-style=", "full-time",
                "group-directories-first");
        if (options.wrong() != null) {
            call.complain(options.wrong());
            return 2;
        }
        int status = 0;
        Map<String, Facts> plain = new LinkedHashMap<>();
        List<String> folders = new ArrayList<>();
        for (String one : options.rest().isEmpty() ? List.of(".") : options.rest()) {
            Facts facts = call.disk().facts(call.path(one), !options.has("d") && !options.has("l"));
            facts = facts == null ? call.disk().facts(call.path(one), false) : facts;
            if (facts == null) {
                call.complain("cannot access '" + one + "': No such file or directory");
                status = 2;
            } else if (facts.folder() && !options.has("d")) {
                folders.add(one);
            } else {
                plain.put(one, facts);
            }
        }
        list(call, options, plain);
        boolean named = folders.size() > 1 || !plain.isEmpty();
        folders.sort(Comparator.naturalOrder());
        boolean first = plain.isEmpty();
        for (String one : folders) {
            if (named) {
                call.say((first ? "" : "\n") + one + ":\n");
                first = false;
            }
            Map<String, Facts> inside = new LinkedHashMap<>();
            try {
                if (options.has("a")) {
                    inside.put(".", call.disk().look(call.path(one), true));
                    inside.put("..", call.disk().look(call.path(one + "/.."), true));
                }
                for (Map.Entry<String, Facts> file : call.disk().entries(call.path(one)).entrySet()) {
                    if (!file.getKey().startsWith(".") || options.has("a") || options.has("A")) {
                        inside.put(file.getKey(), file.getValue());
                    }
                }
            } catch (IOException e) {
                call.complain("cannot open directory '" + one + "': " + Disk.why(e));
                status = 2;
                continue;
            }
            list(call, options, inside);
        }
        return status;
    }

    private static void list(Call call, Options options, Map<String, Facts> files) throws IOException {
        List<Map.Entry<String, Facts>> all = new ArrayList<>(files.entrySet());
        Comparator<Map.Entry<String, Facts>> order = Map.Entry.comparingByKey();
        if (options.has("t")) {
            order = Comparator.<Map.Entry<String, Facts>>comparingLong(one -> -one.getValue().modified()).thenComparing(order);
        } else if (options.has("S")) {
            order = Comparator.<Map.Entry<String, Facts>>comparingLong(one -> -one.getValue().size()).thenComparing(order);
        }
        if (!options.has("U")) {
            all.sort(options.has("r") ? order.reversed() : order);
        }
        for (Map.Entry<String, Facts> one : all) {
            Facts facts = one.getValue();
            String mark = facts.folder() && (options.has("p") || options.has("F")) ? "/" : "";
            if (options.has("l")) {
                long at = Math.floorDiv(facts.modified(), 1_000_000_000L);
                call.say(facts.letters() + " " + facts.links() + " " + facts.owner() + " " + facts.groupName() + " "
                        + String.format("%8d", facts.size()) + " " + Dates.format("%b %e %H:%M", at, 0, java.time.ZoneId.systemDefault()) + " ");
            }
            call.line(one.getKey() + mark + (options.has("l") && facts.kind() == 'l' ? " -> " + facts.target() : ""));
        }
    }

    // How much there is

    static int du(Call call) throws IOException {
        Options options = Options.of(call, "abskhcxmHLSd:B:t:0lP", "all>a", "apparent-size", "bytes>b", "summarize>s", "human-readable>h", "total>c",
                "one-file-system>x", "max-depth>d", "block-size>B", "exclude=", "null>0", "si");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        boolean exact = options.has("b") || options.has("apparent-size");
        long unit = options.has("b") ? 1 : options.has("m") ? 1 << 20 : options.get("B") == null ? 1024 : Texts.size(options.get("B").matches("[0-9].*") ? options.get("B") : "1" + options.get("B"));
        int depth = options.has("s") ? 0 : options.get("d") == null ? Integer.MAX_VALUE : Integer.parseInt(options.get("d"));
        int[] status = new int[1];
        long[] total = new long[1];
        for (String one : options.rest().isEmpty() ? List.of(".") : options.rest()) {
            String path = call.path(one);
            Facts facts = call.disk().facts(path, options.has("L") || options.has("H"));
            if (facts == null) {
                status[0] = call.fail("cannot access '" + one + "': No such file or directory");
                continue;
            }
            total[0] += weigh(call, one, path, facts, 0, new Weights(options, exact, unit, depth, status));
        }
        if (options.has("c")) {
            told(call, options, unit, total[0], "total");
        }
        return status[0];
    }

    private record Weights(Options options, boolean exact, long unit, int depth, int[] status) {
    }

    private static long weigh(Call call, String name, String path, Facts facts, int depth, Weights how) throws IOException {
        call.check();
        long size = how.exact() ? facts.size() : facts.file() ? (facts.size() + CLUSTER - 1) / CLUSTER * CLUSTER : 0;
        if (facts.folder()) {
            Map<String, Facts> inside = Map.of();
            try {
                inside = call.disk().entries(path);
            } catch (IOException e) {
                how.status()[0] = call.fail("cannot read directory '" + name + "': " + Disk.why(e));
            }
            for (Map.Entry<String, Facts> one : inside.entrySet()) {
                if (how.options().all("exclude").stream().anyMatch(no -> com.kubo.here.sh.Patterns.matches(no, one.getKey()))) {
                    continue;
                }
                size += weigh(call, name + (name.endsWith("/") ? "" : "/") + one.getKey(), path + (path.endsWith("/") ? "" : "/") + one.getKey(),
                        one.getValue(), depth + 1, how);
            }
        }
        if (depth <= how.depth() && (depth == 0 || facts.folder() || how.options().has("a"))) {
            told(call, how.options(), how.unit(), size, name);
        }
        return size;
    }

    private static void told(Call call, Options options, long unit, long size, String name) throws IOException {
        call.say((options.has("h") ? human(size) : String.valueOf((size + unit - 1) / unit)) + "\t" + name + (options.has("0") ? "\0" : "\n"));
    }

    static String human(long size) {
        double value = size;
        int unit = 0;
        while (value >= 1024 && unit < 6) {
            value /= 1024;
            unit++;
        }
        String said = unit == 0 ? String.valueOf(size) : value < 10 ? String.format(java.util.Locale.ROOT, "%.1f", Math.ceil(value * 10) / 10)
                : String.valueOf((long) Math.ceil(value));
        return said + (unit == 0 ? "" : " KMGTPE".substring(unit, unit + 1));
    }

    /** One disk that files are kept on. */
    record Mount(String source, String type, String at, FileStore store) {
    }

    /** The disks of this computer, by where they are. */
    static List<Mount> mounts() {
        List<Mount> all = new ArrayList<>();
        if (WINDOWS) {
            for (Path root : FileSystems.getDefault().getRootDirectories()) {
                try {
                    FileStore store = Files.getFileStore(root);
                    all.add(new Mount(root.toString().substring(0, 2), store.type().toLowerCase(java.util.Locale.ROOT), Disk.named(root), store));
                } catch (IOException empty) {
                    // A reader with nothing in it.
                }
            }
            return all;
        }
        for (FileStore store : FileSystems.getDefault().getFileStores()) {
            String said = store.toString();
            int bracket = said.lastIndexOf(" (");
            String at = bracket < 0 ? said : said.substring(0, bracket);
            if (Tools.disk(store.type(), at)) {
                all.add(new Mount(Bytes.in(store.name()), store.type(), Bytes.in(at), store));
            }
        }
        return all;
    }

    private static Mount of(Call call, String path) throws IOException {
        String real = call.disk().real(path, true);
        if (WINDOWS && real.equals("/")) {
            // The disk Windows itself is on stands for all of it.
            String drive = System.getenv("SystemDrive");
            return of(call, "/" + (drive == null ? "C:" : drive));
        }
        Mount best = null;
        for (Mount one : mounts()) {
            boolean inside = one.at().equals("/") || real.equalsIgnoreCase(one.at())
                    || real.length() > one.at().length() && real.regionMatches(WINDOWS, 0, one.at() + "/", 0, one.at().length() + 1);
            if (inside && (best == null || one.at().length() > best.at().length())) {
                best = one;
            }
        }
        if (best == null && WINDOWS && real.startsWith("/tmp")) {
            return of(call, Disk.named(Path.of(System.getProperty("java.io.tmpdir"))));
        }
        return best;
    }

    private static String mount(Call call, String path) {
        try {
            Mount mount = of(call, path);
            return mount == null ? "/" : mount.at();
        } catch (IOException unknown) {
            return "?";
        }
    }

    static int df(Call call) throws IOException {
        Options options = Options.of(call, "PkTilhamB:x:t:H", "portability>P", "print-type>T", "inodes>i", "local>l", "human-readable>h", "all>a", "block-size>B",
                "exclude-type>x", "type>t", "output=?", "total", "sync", "no-sync");
        if (options.wrong() != null) {
            return call.fail(options.wrong());
        }
        long unit = options.get("B") == null ? options.has("m") ? 1 << 20 : 1024
                : Texts.size(options.get("B").matches("[0-9].*") ? options.get("B") : "1" + options.get("B"));
        List<Mount> all = new ArrayList<>();
        int status = 0;
        if (options.rest().isEmpty()) {
            all.addAll(mounts());
        }
        for (String one : options.rest()) {
            Mount mount = !(WINDOWS && call.path(one).equals("/")) && call.disk().facts(call.path(one), true) == null ? null : of(call, call.path(one));
            if (mount == null) {
                status = call.fail(one + ": No such file or directory");
            } else {
                all.add(mount);
            }
        }
        all.removeIf(one -> options.all("x").contains(one.type()) || options.get("t") != null && !options.all("t").contains(one.type()));
        if (all.isEmpty()) {
            return status == 0 ? call.fail("no file systems processed") : status;
        }
        boolean human = options.has("h");
        boolean inodes = options.has("i");
        List<String[]> rows = new ArrayList<>();
        String size = human ? "Size" : unit == 1024 ? options.has("P") ? "1024-blocks" : "1K-blocks" : unit == 1 ? options.has("P") ? "1-blocks" : "1B-blocks" : unit / 1048576 + "M-blocks";
        rows.add(inodes ? new String[]{"Filesystem", "Type", "Inodes", "IUsed", "IFree", "IUse%", "Mounted on"}
                : new String[]{"Filesystem", "Type", size, "Used", options.has("P") || !human ? "Available" : "Avail", options.has("P") ? "Capacity" : "Use%", "Mounted on"});
        for (Mount one : all) {
            long total = 0;
            long free = 0;
            long usable = 0;
            try {
                total = one.store().getTotalSpace();
                free = one.store().getUnallocatedSpace();
                usable = one.store().getUsableSpace();
            } catch (IOException unread) {
                // Shown as empty, as df does for what tells nothing.
            }
            if (inodes) {
                // These disks count no inodes: there is no such limit to reach.
                rows.add(new String[]{one.source(), one.type(), "0", "0", "0", "-", one.at()});
                continue;
            }
            long used = total - free;
            long part = used + usable == 0 ? -1 : (used * 100 + used + usable - 1) / (used + usable);
            rows.add(new String[]{one.source(), one.type(), human ? human(total) : up(total, unit), human ? human(used) : up(used, unit),
                    human ? human(usable) : String.valueOf(usable / unit), part < 0 ? "-" : part + "%", one.at()});
        }
        int[] widths = new int[7];
        for (String[] row : rows) {
            for (int i = 0; i < 6; i++) {
                widths[i] = Math.max(widths[i], row[i].length());
            }
        }
        for (String[] row : rows) {
            StringBuilder line = new StringBuilder(row[0] + " ".repeat(widths[0] - row[0].length()));
            if (options.has("T")) {
                line.append(' ').append(row[1]).append(" ".repeat(widths[1] - row[1].length()));
            }
            for (int i = 2; i < 6; i++) {
                line.append(' ').append(" ".repeat(widths[i] - row[i].length())).append(row[i]);
            }
            call.line(line + " " + row[6]);
        }
        return status;
    }

    private static String up(long size, long unit) {
        return String.valueOf((size + unit - 1) / unit);
    }
}
