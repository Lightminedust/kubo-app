package com.kubo.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.NoAnswer;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.i18n.Words;
import com.kubo.model.packages.AptSource;
import com.kubo.model.packages.Changelog;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.SigningKey;
import com.kubo.model.packages.SourceDraft;
import com.kubo.model.packages.Trust;
import com.kubo.model.packages.Uses;
import com.kubo.packages.PackageReading.Found;
import com.kubo.privilege.Privilege;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Reads the packages of a server and, when it is asked to, has apt change them.
 *
 * <p>Reading needs nothing special, but for what others have in memory; changing needs root. What apt does goes on apart
 * from the connection: a line that is cut stops nothing, and what is at work is followed again from where it was.
 *
 * <p>Methods block: call them off the UI thread.
 */
public final class PackageService {

    private static final Duration READ = Duration.ofSeconds(60);
    private static final Duration QUICK = Duration.ofSeconds(30);
    /** A key to fetch, then a list: each may take its time to say that it is not there. */
    private static final Duration SOURCE = Duration.ofSeconds(150);
    /** A slow mirror and a big upgrade take their time. */
    private static final Duration WORK = Duration.ofHours(2);
    /** For how long a line that does not come back is asked again before what is at work is left to itself. */
    private static final Duration AWAY = Duration.ofMinutes(20);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;

    /** @param privilege how root is reached, null to read as the account whatever is on */
    public PackageService(ServerConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
    }

    /** Something can be changed, now or once the password is given. */
    public boolean available() {
        return privilege != null && privilege.available();
    }

    public boolean needsPassword() {
        return privilege != null && privilege.needsPassword();
    }

    private boolean rootOn() {
        return available() && !needsPassword();
    }

    /** Checks a sudo password with a harmless command, without recording it. */
    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), QUICK);
    }

    // Reading

    public PackagesReport read() {
        return PackageReading.report(whole(PackageReading.READ, "read every package with dpkg-query, apt list and apt-get --print-uris",
                READ));
    }

    /** Who has them in memory: {@link Uses#UNREAD} without root, only its owner sees what a program has there. */
    public Uses uses(PackagesReport report) {
        return !rootOn() || !report.apt() ? Uses.UNREAD : PackageReading.uses(whole(PackageReading.USES,
                "look at the files of the packages that are in memory"), report.machine().arch());
    }

    /**
     * One package from close, on this server or only in its sources.
     *
     * @param others the other packages of the same program, for what they put on the server
     */
    public PackageLook look(String name, List<String> others) {
        return PackageReading.look(whole(PackageCommands.look(name, others), "apt-cache policy " + name + ", apt-cache show " + name));
    }

    /** What the sources offer under these words, the closest names first. */
    public List<Found> search(String words) {
        return OnlyReading.of(() -> PackageReading.found(run(PackageCommands.search(words), "apt-cache search " + words, QUICK)
                .answered().output(), words));
    }

    /** What apt would do, before anything is done. */
    public Forecast forecast(Job job) {
        return OnlyReading.of(() -> Forecast.read(run(PackageCommands.plan(job), "apt-get --print-uris "
                + PackageCommands.words(job), READ).answered().output()));
    }

    /** What changed since the version that is here, as those who keep the package wrote it. */
    public Changelog changes(String name, String from) {
        CommandEntry answer = OnlyReading.of(() -> run(PackageCommands.changelog(name), "apt-get changelog " + name, READ).answered());
        Changelog read = Changelog.read(answer.output(), from);
        if (read.entries().isEmpty() && !answer.error().isBlank()) {
            // Where it was looked for comes first, and why it could not be had in brackets after it.
            throw new IllegalStateException(answer.error().strip().lines().reduce((one, other) -> other).orElseThrow()
                    .replaceFirst("^E: ", "").replaceFirst("^.*Changelog unavailable for \\S+ \\((.+)\\)$", "$1")
                    .replaceFirst("(?<=\\w[.:]) {2,}.*$", ""));
        }
        return read;
    }

    /** Whom the packages come from: the keys, when each source last published, and what each of them offers. */
    public Trust trust() {
        return PackageReading.trust(whole(PackageCommands.TRUST, "gpg --show-keys, apt-cache policy of every package", READ));
    }

    /** What is not the same any more once the packages were changed, by whomever. Not told in the journal: nothing was asked. */
    public String stamp(List<String> units) {
        return OnlyReading.of(() -> connection.exec(AdminPath.with(PackageCommands.stamp(units)), null, QUICK).answered().output());
    }

    // Changing

    public CommandEntry hold(List<String> names, boolean stays) {
        return asRoot(PackageCommands.hold(names, stays), null, null, QUICK);
    }

    public CommandEntry clean() {
        return asRoot(PackageCommands.CLEAN, null, null, QUICK);
    }

    /** The server installs the corrections of security on its own, or not any more. */
    public CommandEntry habits(boolean on) {
        return asRoot(PackageCommands.habits(on), null, null, QUICK);
    }

    public CommandEntry settle(String path, boolean take) {
        return asRoot(PackageCommands.settle(path, take), null, null, QUICK);
    }

    public CommandEntry switchSource(String file, int line, boolean enable) {
        return asRoot(PackageCommands.switchSource(file, line, enable), null, null, QUICK);
    }

    public CommandEntry dropSource(AptSource source) {
        return asRoot(PackageCommands.drop(source.file(), Trust.ring(source)), null, null, QUICK);
    }

    /**
     * A source the server would not take, and nothing of it is left.
     */
    public static final class Refused extends IllegalStateException {

        private final String needs;

        Refused(String words, String needs) {
            super(words);
            this.needs = needs;
        }

        /** The package that has to be there first, empty when that is not what is wrong. */
        public String needs() {
            return needs;
        }
    }

    /**
     * Adds a source with its key, and asks it what it has.
     *
     * @return the keys it is signed with, as far as they can be read
     * @throws Refused when it did not answer as it should: it is not there
     */
    public List<SigningKey> addSource(SourceDraft draft) {
        return added(asRoot(PackageCommands.source(draft), "add " + draft.uri() + " to /etc/apt/sources.list.d", null, SOURCE));
    }

    /** Puts another key in the place of the one this source is checked with, in the file {@code ring}. */
    public List<SigningKey> renewKey(AptSource source, String ring, String key) {
        return added(asRoot(PackageCommands.renew(source.file(), ring, key), "fetch " + key + " into " + ring, null, SOURCE));
    }

    /** Has a source follow the version of the system that is there now. Left as it was when it has nothing for it. */
    public void follows(AptSource source, String from, String to) {
        added(asRoot(PackageCommands.follows(source.file(), source.line(), from, to), "write " + to + " for " + from + " in " + source.file(),
                null, SOURCE));
    }

    private static List<SigningKey> added(CommandEntry entry) {
        List<String> lines = entry.output().lines().toList();
        String first = lines.isEmpty() ? "" : lines.get(0);
        if (first.startsWith("@@added")) {
            return SigningKey.parse(entry.output());
        }
        if (first.startsWith("@@there ")) {
            throw new Refused(t("{0} is already there", first.substring(8)), "");
        }
        String why = String.join("\n", lines.stream().skip(1).filter(line -> !line.startsWith("W: Some index files")).map(line ->
                line.replaceFirst("^[EW]: ", "")).toList());
        throw switch (first) {
            case "@@wrong certificates" -> new Refused(t("this server cannot check an https address"), "ca-certificates");
            case "@@wrong tool" -> new Refused(t("this server cannot add a ppa"), "software-properties-common");
            case "@@wrong fetch" -> new Refused(t("its key was not had: {0}", why), "");
            case "@@wrong key" -> new Refused(t("there is no key at that address"), "");
            case "@@wrong form" -> new Refused(t("that key is not written as the one it replaces"), "");
            case "@@wrong write" -> new Refused(t("nothing could be written in /etc/apt"), "");
            case "@@wrong answer" -> new Refused(why, "");
            default -> new Refused(entry.ran() ? first(entry) : t("the server did not answer"), "");
        };
    }

    /** The answer is the line that is cut. */
    public CommandEntry reboot() {
        return asRoot(PackageCommands.REBOOT, null, null, QUICK);
    }

    // At work

    /** What is told while something is at work. Called on a thread of its own, never on that of the screen. */
    public interface Watcher {

        /** What it was asked, as {@link PackageCommands#steps} wrote it: once, before anything else. */
        default void what(String line) {
        }

        void line(String line);

        /** @param away true when the line was cut: the work goes on, nothing is heard of it until the line is back */
        default void line(boolean away) {
        }
    }

    /** @param code how it ended, less than 0 when that is not known; {@code said} why, when that is */
    public record Ended(int code, String said) {

        public boolean well() {
            return code == 0;
        }
    }

    /**
     * Has apt do something and follows it to its end.
     *
     * @param stays  the packages that stay at their version once it is done
     * @param again  the services to start again after that
     * @param server starts the whole server again instead
     */
    public Ended work(Job job, List<String> stays, List<String> again, boolean server, Watcher watcher, BooleanSupplier left) {
        return begin(PackageCommands.steps(job, stays, again, server), "apt-get " + PackageCommands.words(job), watcher, left);
    }

    /** Starts these services again, one after the other, as after an installation. */
    public Ended startAgain(List<String> services, Watcher watcher, BooleanSupplier left) {
        return begin(PackageCommands.steps(services), "systemctl restart " + String.join(" ", services), watcher, left);
    }

    private Ended begin(String steps, String said, Watcher watcher, BooleanSupplier left) {
        CommandEntry started = asRoot(PackageCommands.WORK, said, steps, QUICK);
        if (started.output().contains("@@already")) {
            return new Ended(-1, t("something is already at work here"));
        }
        if (!started.output().contains("@@started")) {
            // A line that was cut right then may have started it: what is there says so.
            if (started.ran()) {
                return new Ended(-1, first(started));
            }
        }
        return follow(watcher, left);
    }

    /**
     * Follows what is at work, from its beginning, until it ends. A line that is cut is taken up again where it was.
     *
     * @param left true once nobody looks any more: the work goes on without anybody
     */
    public Ended follow(Watcher watcher, BooleanSupplier left) {
        long[] at = {0};
        String[] end = {null};
        boolean[] told = {false};
        long since = 0;
        while (!left.getAsBoolean()) {
            CommandEntry entry = watch(PackageCommands.follow(at[0]), line -> {
                if (line.startsWith("@@at ")) {
                    at[0] = Long.parseLong(line.substring(5).strip());
                } else if (line.startsWith("@@what ")) {
                    if (!told[0]) {
                        told[0] = true;
                        watcher.what(line.substring(7));
                    }
                    watcher.line(false);
                } else if (line.startsWith("@@")) {
                    end[0] = line.strip();
                } else {
                    watcher.line(line);
                }
            });
            if (end[0] != null) {
                return ended(end[0]);
            }
            if (entry.ran()) {
                return new Ended(-1, first(entry));
            }
            long now = System.nanoTime();
            since = since == 0 ? now : since;
            if (now - since > AWAY.toNanos()) {
                break;
            }
            watcher.line(true);
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        return new Ended(-1, Words.t("the line did not come back: it goes on there"));
    }

    private Ended ended(String line) {
        if (line.startsWith("@@code ")) {
            asRoot(PackageCommands.FORGET, null, null, QUICK);
            int code;
            try {
                code = Integer.parseInt(line.substring(7).strip());
            } catch (NumberFormatException e) {
                code = -1;
            }
            return new Ended(code, "");
        }
        return new Ended(-1, line.equals("@@died") ? t("it stopped before its end") : t("nothing is at work"));
    }

    private CommandEntry watch(String script, Consumer<String> onLine) {
        String sent = AdminPath.with(script);
        CommandEntry raw;
        if (rootOn()) {
            Privilege.Command wrapped = privilege.asRoot(sent);
            raw = connection.execWatching(wrapped.command(), wrapped.input(), onLine, WORK);
        } else {
            raw = connection.execWatching(sent, null, onLine, WORK);
        }
        note(raw, "# follow what apt writes", rootOn(), "");
        return raw;
    }

    // Sending

    /** What one of the scripts printed, down to its last line: half an answer is none. */
    private String whole(String script, String said, Duration patience) {
        return OnlyReading.of(() -> {
            CommandEntry raw = rootOn() ? sent(script, null, patience) : connection.exec(AdminPath.with(script), null, patience);
            note(raw, "# " + said, rootOn(), "");
            if (!raw.answered().output().stripTrailing().endsWith("@@end")) {
                throw new NoAnswer(raw.error().isBlank() ? t("the server did not answer") : first(raw));
            }
            return raw.output();
        });
    }

    private String whole(String script, String said) {
        return whole(script, said, QUICK);
    }

    private CommandEntry run(String command, String said, Duration patience) {
        CommandEntry raw = connection.exec(AdminPath.with(command), null, patience);
        note(raw, said, false, raw.output());
        return raw;
    }

    /**
     * As root when it is on, as the account otherwise: the server then says itself that it may not.
     *
     * @param said  what the journal of commands shows of it, null for the command itself
     * @param input what the command reads, null for nothing: it never goes to the journal
     */
    private CommandEntry asRoot(String command, String said, String input, Duration patience) {
        boolean root = rootOn();
        CommandEntry raw = root ? sent(command, input, patience) : connection.exec(AdminPath.with(command), input == null ? null
                : input.getBytes(StandardCharsets.UTF_8), patience);
        note(raw, said == null ? command : said, root, raw.output());
        return raw;
    }

    private CommandEntry sent(String command, String input, Duration patience) {
        String whole = AdminPath.with(command);
        if (input == null) {
            Privilege.Command wrapped = privilege.asRoot(whole);
            return connection.exec(wrapped.command(), wrapped.input(), patience);
        }
        Privilege.Command wrapped = privilege.asRootReadingInput(whole);
        byte[] first = wrapped.input() == null ? new byte[0] : wrapped.input();
        byte[] data = input.getBytes(StandardCharsets.UTF_8);
        byte[] both = java.util.Arrays.copyOf(first, first.length + data.length);
        System.arraycopy(data, 0, both, first.length, data.length);
        return connection.exec(wrapped.command(), both, patience);
    }

    private void note(CommandEntry raw, String command, boolean asRoot, String output) {
        commands.add(new CommandEntry(raw.executedAt(), command, asRoot, raw.exitCode(), output, raw.error(), raw.duration()),
                Origin.PACKAGES);
    }

    /** The first thing the server said was wrong. */
    static String first(CommandEntry entry) {
        String text = entry.error().isBlank() ? entry.output() : entry.error();
        return text.strip().lines().filter(line -> line.startsWith("E: ")).findFirst().or(() -> text.strip().lines().findFirst())
                .orElse(t("the server did not answer")).replaceFirst("^E: ", "");
    }
}
