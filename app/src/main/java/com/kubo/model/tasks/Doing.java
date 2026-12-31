package com.kubo.model.tasks;

import com.kubo.shell.ScriptReading;
import com.kubo.shell.ScriptReading.Act;
import com.kubo.shell.ScriptReading.Role;
import com.kubo.shell.ScriptReading.Touch;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a task does, step by step, read from its command and from the script it runs: which program, and what it does to
 * what. It is what the text says, not what was seen: a script in a language Kubo does not read is one step, itself.
 *
 * @param script the script it runs, empty when it runs none
 * @param folder the folder it goes to first, empty when it stays where it is started
 * @param log    the file what it writes goes to, empty when it goes to none
 * @param facts  what the server says of the paths, by {@link Step#pattern}
 */
public record Doing(List<Step> steps, String script, String folder, String log, Reading reading, Map<String, Fact> facts) {

    /** What is known of the script. */
    public enum Reading {
        /** It runs none: the line says everything. */
        NONE,
        /** It has not come yet. */
        WAITING, READ,
        /** Not there, or closed to this account. */
        CLOSED,
        /** Written in a language Kubo does not read. */
        OTHER
    }

    public enum Verb {
        READS, WRITES, LOGS, DELETES, SENDS, FETCHES, CALLS, USES, STARTS, STOPS, RESTARTS, RELOADS, RENEWS, UPDATES,
        CLEANS, REBOOTS, RUNS
    }

    public enum Thing {
        FILE, DATABASE, CONTAINER, SERVICE, SITE, SERVER, MAIL, CERTIFICATES, PACKAGES,
        /** What docker keeps and nothing uses. */
        UNUSED,
        MACHINE, SCRIPT,
        /** Only the program is known. */
        NOTHING
    }

    /**
     * One thing one program does.
     *
     * @param name what it is done to; empty when that has no name
     * @param more where that is, such as the container a database is in; for what is deleted in a folder, the names
     *             it takes; for a program that does what it is asked, such as artisan, what it is asked
     * @param days how old what it deletes is, -1 for any age
     * @param line the line of the script, 0 for the cron line itself
     */
    public record Step(String program, Verb verb, Thing thing, String name, String more, int days, int line) {

        Step(String program, Verb verb, Thing thing, String name) {
            this(program, verb, thing, name, "", -1, 0);
        }

        private Step at(int line) {
            return new Step(program, verb, thing, name, more, days, line);
        }

        private Step named(String other) {
            return new Step(program, verb, thing, other, more, days, line);
        }

        /** The path with a star where only the run knows what is there, null when there is none to look at. */
        public String pattern() {
            if (thing != Thing.FILE && thing != Thing.SCRIPT) {
                return null;
            }
            String path = Paths.starred(verb == Verb.DELETES && !more.isEmpty() ? name + "/" + more : name);
            return path.matches("/[A-Za-z0-9._@%+=:,~/*? -]{1,400}") && !path.startsWith("/*") ? path : null;
        }

        /** Whether what it reads is a copy it takes of it, to send it away. */
        public boolean saved() {
            return verb == Verb.READS && thing == Thing.FILE && (CLOUDS.contains(program) || COPIERS.contains(program));
        }
    }

    /**
     * What the server says of a path.
     *
     * @param path  the last one written, when the name stands for several
     * @param count how many there are
     */
    public record Fact(Kind kind, String path, long size, Instant at, int count) {

        public enum Kind { FILE, FOLDER, MISSING, CLOSED }
    }

    private static final Set<String> DUMPS = Set.of("pg_dump", "pg_dumpall", "mysqldump", "mariadb-dump", "mongodump",
            "sqlite3");
    private static final Set<String> LOADS = Set.of("pg_restore", "mongorestore");
    /** What puts a database in order, and takes nothing out of it. */
    private static final Set<String> TIDIERS = Set.of("vacuumdb", "reindexdb", "mysqlcheck", "mariadb-check", "mysqloptimize");
    private static final Pattern BASE = Pattern.compile("\\s(?:-d\\s*|--dbname[= ]|--databases\\s+)([\\w.-]+)");
    private static final Set<String> COPIERS = Set.of("rsync", "scp", "sftp");
    private static final Set<String> CLOUDS = Set.of("aws", "gsutil", "rclone", "s3cmd", "restic", "borg", "borgmatic");
    private static final Map<String, String> PACKERS = Map.of("gzip", ".gz", "pigz", ".gz", "bzip2", ".bz2", "xz", ".xz",
            "zstd", ".zst");
    private static final Set<String> SILENT = Set.of("test", "[", "[[", "command", "which", "type", "sleep", "set", "date",
            "basename", "dirname", "seq", "trap", "true", "false", ":", "mkdir", "touch", "mktemp", "shift", "getopts",
            "for", "unset", "ulimit", "umask", "shopt", "wait", "id", "hostname", "break", "continue", "logger", "exit",
            "return", "export", "error", "warn", "warning", "info", "debug", "die", "fail", "usage", "log");
    private static final Pattern EXEC = Pattern.compile("\\b(?:docker|podman)(?:(?:-|\\s+)compose(?:\\s+(?:-[fp]|--file|"
            + "--project-name)\\s+\\S+|\\s+--\\S+)*)?\\s+(?:container\\s+)?exec\\s+((?:-[euw]\\s+\\S+\\s+|-{1,2}\\S+\\s+)*)"
            + "([\\w.-]+)\\s+(.+)$");
    private static final Pattern SHELL = Pattern.compile("^(?:/bin/)?(?:ba|da)?sh\\s+-l?c\\s+(['\"])(.*)\\1.*$");
    /** What a command is called by; the choices of a "case" and the values given to names look like none. */
    private static final Pattern CALLED = Pattern.compile(">|(?!.*://)[\\w~$./{][\\w~$./{}+@:-]*");
    private static final Pattern AGE = Pattern.compile("-mtime\\s+\\+(\\d+)");
    private static final Pattern NAMED = Pattern.compile("-i?name\\s+(?:\"([^\"]+)\"|'([^']+)'|(\\S+))");
    private static final Pattern ADDRESS = Pattern.compile("[\\w.+-]+@[\\w-]+\\.[\\w.-]+");
    private static final Pattern FAR = Pattern.compile("(?:(?:s3|gs|b2|sftp|rest|https?|ssh)(?:://|:)\\S+|\\b[\\w-]+:[\\w./-]*)");
    /** The word a program that saves is asked with, and what follows it on the line. */
    private static final Pattern SAVES = Pattern.compile("(?:^|\\s)(?:backup|create|cp|sync|copy|move|mv|put|rsync|scp)(?=\\s|$)"
            + "((?:\\s+[^\\s|;&<>]+)*)");
    /** What takes the next word of the line for itself. */
    private static final Pattern VALUED = Pattern.compile("-[rpeoHCiF]|--(?:repo|password-\\w+|i?exclude[\\w-]*|i?include[\\w-]*|"
            + "files-from[\\w-]*|filter[\\w-]*|tag|host|time|cache-dir|cacert|option|limit-\\w+|compression|comment|rsh|"
            + "chunker-params|config|transfers|checkers|bwlimit|log-\\w+|backup-dir|suffix|m(?:ax|in)-\\w+|profile|region|"
            + "endpoint-url|storage-class|acl|expires|pack-size|read-concurrency|link-dest)");
    /** What stands before a command and changes nothing of what it does. */
    private static final Pattern BEFORE = Pattern.compile("(^|&&|\\|\\||;)\\s*(?:(?:/usr)?/s?bin/)?(?:"
            + "flock(?:\\s+-[nxseFo]+|\\s+-[wE]\\s*\\d+|\\s+--\\S+)*\\s+(?!-)\\S+(?:\\s+-[nx])*"
            + "|timeout(?:\\s+-[ks]\\s*\\S+|\\s+--\\S+)*\\s+[\\d.]+[smhd]?"
            + "|nice(?:\\s+-n\\s*-?\\d+|\\s+-{1,2}\\d+)?|ionice(?:\\s+-[cn]\\s*\\d+)*|chronic|nohup|setsid"
            + "|sudo(?:\\s+-[ug]\\s+\\S+|\\s+-[nEHi]+)*)\\s+");
    /** A command given whole to a shell, or to somebody else's. */
    private static final Pattern GIVEN = Pattern.compile("^(?:-c|(?:/bin/)?(?:ba|da)?sh\\s+-l?c|su\\s+(?:-l?\\s+)?[\\w.-]+\\s+-c)"
            + "\\s+(['\"])(.*)\\1(.*)$");
    /** Where the script itself is. */
    private static final Pattern BESIDE = Pattern.compile(".*dirname.*(?:\\$0|\\$\\{?BASH_SOURCE).*");
    /** Compressed, nothing still takes a few bytes. */
    private static final Pattern PACKED = Pattern.compile(".*\\.(?:gz|tgz|xz|bz2|zst)$");
    /** What reads a script that is not for a shell, and the names such scripts have. */
    private static final String READER = "(?:^|[\\s/;&|(])(?:node(?:js)?|bun|deno|tsx|ts-node|python[\\d.]*|php[\\d.]*|ruby[\\d.]*"
            + "|perl|lua[\\d.]*|Rscript|java)\\s[^;&|]*";
    private static final Pattern FOREIGN = Pattern.compile(".*\\.(?:[cm]?js|[cm]?ts|py|php|rb|pl|lua|R|jar)$");
    private static final Pattern SAVED = Pattern.compile(".*\\.(?:sql|dump|tar|zip|bak|db|sqlite|archive|gz|tgz|xz|bz2|zst)$");
    private static final int MOST = 24;

    public Doing {
        steps = List.copyOf(steps);
        facts = Map.copyOf(facts);
    }

    /**
     * What the command itself says.
     *
     * @param start the folder it is started in
     * @param home  the home of the user it runs as, empty when that is not known
     */
    static Doing of(String command, String start, String home) {
        String bare = bare(command);
        ScriptReading reading = ScriptReading.read(bare, "");
        String folder = reading.touches().stream().filter(touch -> touch.role() == Role.WORKS_IN)
                .map(touch -> Paths.whole(touch.path(), start, home)).filter(path -> path.length() > 1).findFirst()
                .orElse("");
        String from = folder.isEmpty() ? start : folder;
        String script = reading.touches().stream().filter(touch -> touch.role() == Role.RUNS)
                .map(touch -> Paths.whole(touch.path(), from, home)).filter(Doing::written).findFirst().orElse("");
        List<Step> steps = tidied(steps(bare, reading, "", start, home, 0));
        return new Doing(steps, script, folder, logOf(steps), script.isEmpty() ? Reading.NONE : foreign(script, bare)
                ? Reading.OTHER : Reading.WAITING, Map.of());
    }

    /** Whether something else than a shell reads it, as its name says, or what it is given to. */
    private static boolean foreign(String script, String bare) {
        return FOREIGN.matcher(script).matches()
                || Pattern.compile(READER + Pattern.quote(Paths.base(script)) + "(?:\\s|$)").matcher(bare).find();
    }

    /** What runs the scripts of a folder, one step each. */
    static Doing of(TasksReport.Folder folder) {
        List<Step> steps = new ArrayList<>();
        for (TasksReport.Script script : folder.scripts()) {
            if (script.runs()) {
                steps.add(new Step(script.name(), Verb.RUNS, Thing.SCRIPT, folder.path() + "/" + script.name()));
            }
        }
        return new Doing(steps, "", folder.path(), "", Reading.NONE, Map.of());
    }

    /** A place on a disk of Windows, by the letters its disks have: {@code s:\n:} is how sed is told things. */
    private static final Pattern DISK = Pattern.compile("(?<![\\w/])([A-Zc-e]):[\\\\/](?=[\\w$. -])");

    /** The command without what stands before it: a lock, a time it may take, a lower priority. */
    static String bare(String command) {
        String text = DISK.matcher(command).find() ? DISK.matcher(command).replaceAll("/$1:/").replace('\\', '/') : command;
        for (int i = 0; i < 4; i++) {
            String less = BEFORE.matcher(text).replaceAll("$1 ").strip();
            if (less.equals(text)) {
                break;
            }
            text = less;
        }
        Matcher given = GIVEN.matcher(text);
        return given.matches() ? bare(given.group(2) + given.group(3)) : text;
    }

    /** A script and not a program: what a person wrote, and could open. */
    private static boolean written(String path) {
        return Paths.plain(path) && !path.matches("/(?:usr/)?(?:local/)?s?bin/[^./]+") && !path.startsWith("/usr/lib/")
                && !path.startsWith("/snap/bin/");
    }

    /**
     * The same, once its script has come. What the line does with what the script writes, such as a log, is kept after
     * what the script does itself.
     *
     * @param command the line it was made of, for what it gives its script to work with
     */
    Doing with(Findings findings, String home, String command) {
        if (script.isEmpty() || reading == Reading.OTHER || !findings.read()) {
            return new Doing(steps, script, folder, log, reading, findings.facts());
        }
        String text = findings.scripts().get(script);
        if (text == null || !shell(text)) {
            return new Doing(steps, script, folder, log, text == null ? Reading.CLOSED : Reading.OTHER, findings.facts());
        }
        String filled = Given.filled(text, Given.to(script, bare(command)));
        List<Step> inside = steps(filled, ScriptReading.read(filled, script), script, folder.isEmpty() ? home : folder, home, 0);
        List<Step> all = new ArrayList<>();
        for (Step step : steps) {
            if (step.verb() == Verb.RUNS && step.thing() == Thing.SCRIPT && step.name().equals(script)) {
                all.addAll(inside);
            } else {
                all.add(step);
            }
        }
        List<Step> tidy = tidied(all);
        return new Doing(tidy, script, folder, log.isEmpty() ? logOf(tidy) : log, Reading.READ, findings.facts());
    }

    public Fact fact(Step step) {
        String pattern = step.pattern();
        return pattern == null ? null : facts.get(pattern);
    }

    /** The paths the server is asked about. */
    public List<String> patterns() {
        return steps.stream().map(Step::pattern).filter(Objects::nonNull).distinct().limit(MOST).toList();
    }

    /** What it saved last and has nothing in it, null when all is well or nobody knows. */
    Fact empty() {
        for (Step step : steps) {
            Fact fact = step.verb() == Verb.WRITES ? fact(step) : null;
            if (fact != null && fact.kind() == Fact.Kind.FILE && SAVED.matcher(fact.path()).matches()
                    && (fact.size() == 0 || fact.size() < 40 && PACKED.matcher(fact.path()).matches())) {
                return fact;
            }
        }
        return null;
    }

    /** Whether a shell reads it: what it says on its first line, or nothing at all. */
    static boolean shell(String text) {
        String first = text.lines().findFirst().orElse("");
        return text.indexOf('\0') < 0 && (!first.startsWith("#!") || first.matches("#!.*\\b(?:ba|da|z|k)?sh\\b.*"));
    }

    private static String logOf(List<Step> steps) {
        return steps.stream().filter(step -> step.verb() == Verb.LOGS && Paths.plain(step.name())).map(Step::name)
                .findFirst().orElse("");
    }

    // Reading

    /** @param script the script the text is, empty when it is the line itself */
    private static List<Step> steps(String text, ScriptReading reading, String script, String start, String home, int depth) {
        String[] lines = text.split("\n", -1);
        Map<Integer, String> last = new LinkedHashMap<>();
        for (Act act : reading.acts()) {
            if (!act.command().equals(">") && !SILENT.contains(act.command())) {
                Matcher exec = EXEC.matcher(act.line() <= lines.length ? lines[act.line() - 1] : "");
                last.put(act.line(), act.kind() == Act.Kind.CONTAINER && exec.find() ? within(exec.group(3)) : act.command());
            }
        }
        String folder = start;
        List<Step> steps = new ArrayList<>();
        // What a line sends to a file comes after what the line does, though it is read before.
        List<Act> acts = new ArrayList<>(reading.acts());
        acts.sort(java.util.Comparator.<Act>comparingInt(Act::line).thenComparing(act -> act.command().equals(">")));
        for (Act act : acts) {
            String raw = act.line() >= 1 && act.line() <= lines.length ? lines[act.line() - 1] : "";
            if (act.kind() == Act.Kind.GOES && !act.targets().isEmpty()) {
                String to = act.targets().get(0);
                folder = BESIDE.matcher(to).matches() ? script.isEmpty() ? "" : ScriptReading.normal(script + "/..")
                        : Paths.whole(to, folder, home);
                continue;
            }
            List<Step> found = new ArrayList<>();
            read(act, raw, last.getOrDefault(act.line(), act.command()), reading, found, depth);
            for (Step step : found) {
                Step whole = step.thing() == Thing.FILE || step.thing() == Thing.SCRIPT ? step.named(placed(step.name(),
                        folder, home)) : step;
                if (step.program().equals("mv")) {
                    whole = new Step("mv", whole.verb(), whole.thing(), whole.name(), placed(step.more(), folder, home), -1, 0);
                }
                // A name only the run gives, such as one of a temporary file, says nothing.
                if (!whole.name().matches("\\$\\{?\\w+}?")) {
                    steps.add(script.isEmpty() ? whole : whole.at(act.line()));
                }
            }
        }
        return steps;
    }

    /** The program a command starts with, once out of the shell it is given to. */
    private static String within(String command) {
        Matcher shell = SHELL.matcher(command.strip());
        return Paths.base(bare(shell.matches() ? shell.group(2) : command).strip().split("\\s+")[0]);
    }

    private static String placed(String path, String folder, String home) {
        String whole = path.isEmpty() ? "" : Paths.whole(path, folder, home);
        return whole.isEmpty() ? path : whole;
    }

    /** Each thing said once, and what a script makes and removes itself left out. */
    private static List<Step> tidied(List<Step> steps) {
        List<Step> kept = new ArrayList<>();
        for (Step step : steps) {
            boolean said = kept.stream().anyMatch(one -> one.verb() == step.verb() && one.thing() == step.thing()
                    && one.name().equals(step.name()) && one.more().equals(step.more())
                    && (!step.name().isEmpty() || one.program().equals(step.program())));
            if (said) {
                continue;
            }
            boolean made = kept.stream().anyMatch(one -> one.verb() == Verb.WRITES && !one.name().isEmpty()
                    && one.name().equals(step.name()));
            // What it just wrote and now sends, or the folder that is in, is known for that.
            if (step.saved() && kept.stream().anyMatch(one -> one.verb() == Verb.WRITES && (one.name() + "/").startsWith(
                    step.name().replaceAll("/+$", "") + "/"))) {
                continue;
            }
            if (step.verb() == Verb.DELETES && made) {
                kept.removeIf(one -> one.verb() == Verb.WRITES && one.name().equals(step.name()));
                continue;
            }
            String packed = PACKERS.get(step.program());
            if (packed != null && step.verb() == Verb.WRITES) {
                kept.removeIf(one -> one.verb() == Verb.WRITES && (one.name() + packed).equals(step.name()));
            }
            // Written somewhere first and put in its place once whole.
            Step before = step.program().equals("mv") && !step.more().isEmpty() ? kept.stream().filter(one ->
                    one.verb() == Verb.WRITES && one.name().equals(step.more())).findFirst().orElse(null) : null;
            if (before != null) {
                kept.set(kept.indexOf(before), before.named(step.name()));
                continue;
            }
            kept.add(step.program().equals("mv") ? new Step("mv", step.verb(), step.thing(), step.name(), "", -1, step.line())
                    : step);
        }
        return kept.size() > MOST ? kept.subList(0, MOST) : kept;
    }

    private static void read(Act act, String raw, String last, ScriptReading reading, List<Step> steps, int depth) {
        String program = act.command();
        if (SILENT.contains(program) || reading.functions().contains(program) || !CALLED.matcher(program).matches()) {
            return;
        }
        if (program.equals("git") && act.kind() != Act.Kind.READS) {
            Matcher folder = Pattern.compile("\\s-C\\s+(\\S+)").matcher(raw);
            steps.add(raw.matches(".*\\s(?:pull|fetch|reset|checkout)\\b.*") ? new Step(program, Verb.UPDATES, Thing.FILE,
                    folder.find() ? folder.group(1) : ".") : itself(program, raw));
            return;
        }
        switch (act.kind()) {
            case DATABASE -> {
                String name = act.targets().stream().filter(target -> !target.contains("/") && !target.isBlank()
                        && !target.startsWith("$") && !target.contains(" ")).findFirst().orElse("");
                Verb verb = DUMPS.contains(program) ? Verb.READS : LOADS.contains(program) ? Verb.WRITES : Verb.USES;
                steps.add(new Step(program, verb, Thing.DATABASE, name.isEmpty() ? engine(program) : name));
            }
            case CONTAINER -> container(act, raw, reading, steps, depth);
            case SERVICE -> reading.units().stream().filter(unit -> unit.lines().contains(act.line())
                    && act.targets().contains(unit.name())).forEach(unit -> steps.add(new Step(program,
                    verbOf(unit.verb()), Thing.SERVICE, unit.name().replaceAll("\\.service$", ""))));
            case NETWORK -> network(act, raw, reading, steps);
            case PACKAGES -> {
                boolean updates = raw.matches(".*\\b(?:update|upgrade|dist-upgrade|full-upgrade|install)\\b.*")
                        && program.matches("apt|apt-get|dnf|yum|zypper|pacman|apk|snap");
                steps.add(updates ? new Step(program, Verb.UPDATES, Thing.PACKAGES, "") : itself(program, raw));
            }
            case POWER -> steps.add(new Step(program, program.equals("reboot") || raw.contains("-r") ? Verb.REBOOTS
                    : Verb.STOPS, Thing.MACHINE, ""));
            case DELETES -> {
                List<String> gone = touched(act, reading, Role.DELETES);
                (gone.isEmpty() ? List.of("") : gone).forEach(path -> steps.add(new Step(program, Verb.DELETES, Thing.FILE,
                        path, program.equals("find") ? namesIn(raw) : "", age(raw), 0)));
            }
            case MOVES, COPIES, PACKS, WRITES -> written(act, raw, last, reading, steps);
            case RUNS -> {
                String target = act.targets().stream().filter(one -> !one.contains(" ")).findFirst().orElse("");
                if (program.equals("source") || program.equals(".")) {
                    if (Paths.plain(target) || target.startsWith("~")) {
                        steps.add(new Step(program, Verb.READS, Thing.FILE, target));
                    }
                } else if (target.isEmpty() && !program.contains(".")) {
                    // A few words of code given on the line, such as a wait of a random length.
                    if (!raw.matches(".*\\b" + Pattern.quote(program) + "\\s+-[er]\\b.*")) {
                        steps.add(new Step(program, Verb.RUNS, Thing.NOTHING, ""));
                    }
                } else {
                    String called = target.isEmpty() ? pathOf(program, reading) : target;
                    steps.add(new Step(program, Verb.RUNS, Thing.SCRIPT, called, SPEAKING.matcher(Paths.base(called)).matches()
                            ? asked(raw, Paths.base(called)).strip() : "", -1, 0));
                }
            }
            case OTHER -> {
                if (CLOUDS.contains(program)) {
                    away(program, raw, steps);
                } else if (TIDIERS.contains(program)) {
                    Matcher base = BASE.matcher(raw);
                    steps.add(new Step(program, Verb.CLEANS, Thing.DATABASE, base.find() ? base.group(1) : engine(program)));
                } else if (!program.equals("run-parts") && !program.contains("$") && !looks(program)) {
                    String path = pathOf(program, reading);
                    steps.add(path.isEmpty() || !written(path) && path.startsWith("/")
                            ? itself(program, raw)
                            : new Step(program, Verb.RUNS, Thing.SCRIPT, path));
                }
            }
            default -> {
            }
        }
    }

    /** Whether a program only looks at things or says something: nothing of what it does stays. */
    private static boolean looks(String program) {
        Act.Kind kind = ScriptReading.kindOf(program);
        return kind == Act.Kind.READS || kind == Act.Kind.PRINTS;
    }

    /** The path a program was called by, empty when it was called by its name. */
    private static String pathOf(String program, ScriptReading reading) {
        return reading.touches().stream().filter(touch -> touch.role() == Role.RUNS && touch.path().contains("/")
                && Paths.base(touch.path()).equals(program)).map(Touch::path).findFirst().orElse("");
    }

    private static void written(Act act, String raw, String last, ScriptReading reading, List<Step> steps) {
        String program = act.command();
        String by = program.equals(">") ? last.equals(">") ? "" : last : program;
        String packed = PACKERS.get(program);
        if (packed != null) {
            act.targets().stream().filter(path -> !path.endsWith(packed) && !raw.matches(".*\\s-\\w*[dc]\\w*\\s.*"))
                    .forEach(path -> steps.add(new Step(program, Verb.WRITES, Thing.FILE, path + packed)));
            return;
        }
        if (COPIERS.contains(program)) {
            if (remote(act, raw, reading, steps)) {
                return;
            }
            List<String> said = operands(program, raw);
            said.stream().limit(Math.max(0, said.size() - 1)).filter(Doing::here).forEach(path -> steps.add(new Step(program,
                    Verb.READS, Thing.FILE, path)));
        }
        List<String> logs = touched(act, reading, Role.LOGS);
        logs.forEach(path -> steps.add(new Step(by, Verb.LOGS, Thing.FILE, path)));
        // What is written and then moved or removed is known for that: this act still wrote it.
        boolean first = program.equals(">") || program.equals("tar") && raw.matches(".*\\btar\\s+-?\\w*c.*|.*--create.*");
        List<String> made = !act.targets().isEmpty() && first ? List.of(act.targets().get(0))
                : touched(act, reading, Role.WRITES);
        String from = program.equals("mv") && act.targets().size() == 2 ? act.targets().get(0) : "";
        made.stream().filter(path -> !path.contains(":") && !logs.contains(path)).forEach(path ->
                steps.add(new Step(by, Verb.WRITES, Thing.FILE, path, from, -1, 0)));
    }

    private static void container(Act act, String raw, ScriptReading reading, List<Step> steps, int depth) {
        Matcher exec = EXEC.matcher(raw);
        if (exec.find() && depth < 2) {
            String where = exec.group(2);
            String inner = exec.group(3).replaceFirst("\\s*(?:\\||(?<![\\w&])>|2>|&&|;).*$", "").strip();
            Matcher shell = SHELL.matcher(exec.group(3).strip());
            if (shell.matches()) {
                inner = shell.group(2);
            }
            for (Step step : steps(inner, ScriptReading.read(inner, ""), "", "", "", depth + 1)) {
                boolean program = step.thing() == Thing.NOTHING || step.thing() == Thing.SCRIPT;
                // Its files are the container's: the server cannot be asked about them.
                steps.add(new Step(step.program(), step.verb(), program ? Thing.CONTAINER : step.thing(), !program ? step.name()
                        : step.name().isEmpty() ? step.program() : (Paths.base(step.name()) + " " + step.more()).strip(), where,
                        step.days(), 0));
            }
            return;
        }
        if (raw.matches(".*\\bprune\\b.*")) {
            steps.add(new Step(act.command(), Verb.CLEANS, Thing.UNUSED, ""));
            return;
        }
        List<ScriptReading.Unit> units = reading.units().stream().filter(unit -> unit.lines().contains(act.line())
                && !unit.name().equals("compose")).toList();
        for (ScriptReading.Unit unit : units) {
            steps.add(new Step(act.command(), verbOf(unit.verb()), Thing.CONTAINER, unit.name()));
        }
        if (units.isEmpty()) {
            Verb verb = verbOf(act.targets().isEmpty() ? "" : act.targets().get(0));
            steps.add(new Step(act.command(), verb == Verb.USES ? Verb.RUNS : verb, Thing.NOTHING, ""));
        }
    }

    private static void network(Act act, String raw, ScriptReading reading, List<Step> steps) {
        String program = act.command();
        if (program.equals("certbot")) {
            steps.add(new Step(program, Verb.RENEWS, Thing.CERTIFICATES, ""));
        } else if (Set.of("mail", "sendmail", "mutt").contains(program)) {
            Matcher address = ADDRESS.matcher(raw);
            steps.add(new Step(program, Verb.SENDS, Thing.MAIL, address.find() ? address.group() : ""));
        } else if (CLOUDS.contains(program)) {
            away(program, raw, steps);
        } else if (!remote(act, raw, reading, steps)) {
            steps.add(new Step(program, Verb.RUNS, Thing.NOTHING, ""));
        }
        touched(act, reading, Role.WRITES).forEach(path -> steps.add(new Step(program, Verb.WRITES, Thing.FILE, path)));
    }

    /** The machine or the site this act reaches, and which way things go. False when it reaches none. */
    private static boolean remote(Act act, String raw, ScriptReading reading, List<Step> steps) {
        String program = act.command();
        List<String> hosts = reading.remotes().stream().filter(one -> one.lines().contains(act.line()))
                .map(ScriptReading.Remote::host).filter(host -> act.targets().stream().anyMatch(target ->
                        target.contains(host))).toList();
        for (String host : hosts) {
            if (COPIERS.contains(program)) {
                String text = raw.replaceAll("\\s*(?:>|2>|\\||&&|;).*$", "").strip();
                String[] words = text.split("\\s+");
                boolean sends = words[words.length - 1].contains(host);
                List<String> own = operands(program, raw).stream().filter(Doing::here).toList();
                if (sends) {
                    own.forEach(path -> steps.add(new Step(program, Verb.READS, Thing.FILE, path)));
                }
                steps.add(new Step(program, sends ? Verb.SENDS : Verb.FETCHES, Thing.SERVER, host));
                if (!sends) {
                    own.forEach(path -> steps.add(new Step(program, Verb.WRITES, Thing.FILE, path)));
                }
            } else if (program.equals("ssh")) {
                steps.add(new Step(program, Verb.USES, Thing.SERVER, host));
            } else {
                steps.add(new Step(program, Verb.CALLS, Thing.SITE, host));
            }
        }
        return !hosts.isEmpty();
    }

    /** What saves to a place of its own: what it takes, and where that goes when the line says it. */
    private static void away(String program, String raw, List<Step> steps) {
        if (!SAVES.matcher(raw).find()) {
            steps.add(itself(program, raw));
            return;
        }
        List<String> said = operands(program, raw);
        if (program.equals("borg") && !said.isEmpty()) {
            // Where the copies are kept comes first, with the name of the new one.
            String kept = said.get(0).replaceAll("::.*$", "");
            said.stream().skip(1).forEach(path -> steps.add(new Step(program, Verb.READS, Thing.FILE, path)));
            steps.add(here(kept) ? new Step(program, Verb.WRITES, Thing.FILE, kept) : new Step(program, Verb.SENDS, Thing.SITE,
                    kept));
            return;
        }
        Matcher far = FAR.matcher(raw);
        String place = far.find() ? far.group().replaceAll("[\"']", "") : "";
        if (said.size() == 2 && !here(said.get(0)) && here(said.get(1))) {
            // The other way: it brings back what is there.
            steps.add(new Step(program, Verb.FETCHES, Thing.SITE, place));
            steps.add(new Step(program, Verb.WRITES, Thing.FILE, said.get(1)));
            return;
        }
        List<String> taken = said.stream().filter(Doing::here).toList();
        taken.forEach(path -> steps.add(new Step(program, Verb.READS, Thing.FILE, path)));
        if (!place.isEmpty() || taken.isEmpty()) {
            steps.add(new Step(program, Verb.SENDS, Thing.SITE, place));
        }
    }

    /** A program that is only known by what it is asked. */
    private static Step itself(String program, String raw) {
        return new Step(program, Verb.RUNS, Thing.NOTHING, SPEAKING.matcher(program).matches() ? program + asked(raw, program)
                : "");
    }

    /** What a program that copies is given, without its options nor what these take. */
    private static List<String> operands(String program, String raw) {
        Matcher asked = SAVES.matcher(raw.substring(Math.max(0, raw.indexOf(program))));
        List<String> given = new ArrayList<>();
        String before = "";
        for (String word : asked.find() ? asked.group(1).strip().split("\\s+") : new String[0]) {
            if (!word.isEmpty() && !word.startsWith("-") && !VALUED.matcher(before).matches()) {
                given.add(word.replaceAll("[\"']", ""));
            }
            before = word;
        }
        return given;
    }

    /** Whether it is a place of this server, by the look of it. */
    private static boolean here(String word) {
        return word.matches("(?:/|~|\\.{1,2}/|\\$\\{?HOME)[^:]*");
    }

    private static List<String> touched(Act act, ScriptReading reading, Role role) {
        return reading.touches().stream().filter(touch -> touch.role() == role && touch.lines().contains(act.line()))
                .map(Touch::path).filter(path -> act.targets().stream().anyMatch(target ->
                        target.replaceAll("(?<=.)/+$", "").equals(path))).toList();
    }

    private static Verb verbOf(String asked) {
        String verb = asked == null ? "" : asked.replaceAll(".*, ", "");
        return switch (verb) {
            case "restart", "force-restart", "try-restart", "reload-or-restart" -> Verb.RESTARTS;
            case "reload", "force-reload", "graceful" -> Verb.RELOADS;
            case "stop", "down", "kill", "rm" -> Verb.STOPS;
            case "start", "up", "enable", "unpause", "run" -> Verb.STARTS;
            case "pull" -> Verb.FETCHES;
            default -> Verb.USES;
        };
    }

    private static String engine(String program) {
        return program.matches("pg.*|psql|vacuumdb|reindexdb") ? "postgres" : program.startsWith("mongo") ? "mongo"
                : program.startsWith("redis") ? "redis" : program.startsWith("sqlite") ? "sqlite"
                : program.startsWith("maria") ? "mariadb" : program.startsWith("mysql") ? "mysql" : program;
    }

    private static int age(String raw) {
        Matcher days = AGE.matcher(raw);
        return days.find() ? Integer.parseInt(days.group(1)) : -1;
    }

    private static String namesIn(String raw) {
        Matcher name = NAMED.matcher(raw);
        return !name.find() ? "" : name.group(1) != null ? name.group(1) : name.group(2) != null ? name.group(2)
                : name.group(3);
    }

    // Its name

    /** The words that say what such a program does, beside its own name. */
    private static final Pattern SPEAKING = Pattern.compile("^(?:docker|podman|systemctl|certbot|apt|apt-get|dnf|yum|npm|yarn|"
            + "pnpm|pm2|git|kubectl|restic|borg|rclone|aws|artisan|manage\\.py|console|wp|occ|snap|service|find|redis-cli|rails|"
            + "rake|composer|supervisorctl)$");

    /** Names that tell neither what a script does nor whose it is. */
    private static final Pattern MUTE = Pattern.compile("(?i)_*(?:run|main|index|app|start|launch|jobs?|crons?|scripts?|tasks?|"
            + "exec|entrypoint|cli|workers?|init|bin|sbin|src|lib|dist|build|current|opt|srv|www|html)_*(?:\\.\\w+)?");

    /** A script by its name, after the folder that says whose it is when that name does not: "shop/run.sh". */
    private static String named(String path) {
        String[] parts = path.split("/");
        int from = parts.length - 1;
        while (from > 0 && MUTE.matcher(parts[from]).matches()) {
            from--;
        }
        if (from == parts.length - 1) {
            return parts[from];
        }
        return from == 0 || from == 1 && parts[0].isEmpty() ? path : parts.length - from > 3
                ? parts[from] + "/…/" + parts[parts.length - 1]
                : String.join("/", List.of(parts).subList(from, parts.length));
    }

    /** A name for a command nobody named: its script, or the program and what is asked of it. */
    public static String nameOf(String command) {
        String bare = bare(command);
        Matcher parts = Pattern.compile("run-parts\\b[^()]*?(/[^\\s();}]+)").matcher(bare);
        if (parts.find()) {
            return Paths.base(parts.group(1));
        }
        Matcher exec = EXEC.matcher(bare);
        if (exec.find()) {
            Matcher shell = SHELL.matcher(exec.group(3).strip());
            return nameOf(shell.matches() ? shell.group(2) : exec.group(3)) + " (" + exec.group(2) + ")";
        }
        Doing doing = of(bare, "/", "");
        if (!doing.script().isEmpty() && !SPEAKING.matcher(Paths.base(doing.script())).matches()) {
            return named(doing.script()) + Given.told(Given.to(doing.script(), bare));
        }
        List<Act> acts = ScriptReading.read(bare, "").acts().stream().filter(act -> !act.command().equals(">")
                && !SILENT.contains(act.command()) && act.kind() != Act.Kind.GOES && !act.command().isBlank()).toList();
        Act act = acts.stream().filter(one -> !looks(one.command()) || one.kind() == Act.Kind.DELETES).filter(one ->
                doing.steps().isEmpty() || doing.steps().stream().anyMatch(step -> step.program().equals(one.command())))
                .findFirst().orElse(null);
        if (act == null) {
            String text = bare.strip();
            return text.length() > 30 ? text.substring(0, 29) + "…" : text;
        }
        String program = act.command();
        boolean reads = act.kind() == Act.Kind.RUNS && !act.targets().isEmpty() && !act.targets().get(0).contains(" ");
        String said = reads ? named(act.targets().get(0)) : program;
        if (SPEAKING.matcher(said).matches()) {
            return said + asked(bare, said);
        }
        // What it is about: the base it saves, the site it calls, the folder it packs.
        String about = doing.steps().stream().filter(step -> step.program().equals(program) && !step.name().isEmpty()
                && step.thing() != Thing.FILE && step.thing() != Thing.SCRIPT && !step.name().equals(engine(program)))
                .map(Step::name).findFirst().orElseGet(() ->
                act.targets().stream().filter(path -> path.startsWith("/") && !path.contains("$")).map(Paths::base)
                        .filter(name -> !name.isBlank()).findFirst().orElse(""));
        return reads || about.isEmpty() || about.equals(said) ? said : said + " " + about;
    }

    private static String asked(String text, String program) {
        Matcher after = Pattern.compile("(?:^|[\\s/])" + Pattern.quote(program) + "\\s+(.*)$").matcher(text);
        if (!after.find()) {
            return "";
        }
        StringBuilder words = new StringBuilder();
        int count = 0;
        boolean option = false;
        for (String word : after.group(1).split("\\s+")) {
            if (word.startsWith("-") && (count == 0 || words.toString().equals(" run")) && !program.equals("find")) {
                option = true;
                continue;
            }
            if (!word.matches(program.equals("find") ? "/[\\w./-]+" : "[A-Za-z][\\w:.@-]*") || count == 2) {
                if (option && count == 0) {
                    // What the option before it takes.
                    option = false;
                    continue;
                }
                break;
            }
            words.append(' ').append(word);
            count++;
        }
        return words.toString();
    }
}
