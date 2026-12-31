package com.kubo.users;

import static com.kubo.i18n.Words.t;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.Session;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.Privilege;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads and changes who can sign in to the server: accounts, their keys and passwords, sudo, and the SSH
 * server's own settings.
 *
 * <p>Every change that could shut out the person using Kubo is refused here as well as on the screen, so no
 * screen can forget to ask: see {@link Lockout}. Methods block: call them off the UI thread.
 */
public final class UserService {

    private static final Duration READ = Duration.ofSeconds(30);
    private static final Duration CHECK = Duration.ofSeconds(20);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;
    /** How long the two weeks of the log are good for: it is long to read, and says little new each time. */
    private static final long LONG_EVERY = Duration.ofMinutes(4).toNanos();
    private String longRead;
    private long longAt;
    private boolean longAsRoot;
    /** The accounts and groups there were then. */
    private String longStanding = "";

    public UserService(ServerConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
    }

    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), CHECK);
    }

    public boolean needsPassword() {
        return privilege != null && privilege.available() && privilege.needsPassword();
    }

    public boolean rootPossible() {
        return privilege != null && privilege.available();
    }

    public boolean rootOn() {
        return privilege != null && privilege.available() && !privilege.needsPassword();
    }

    public UsersReport read() {
        return read(true);
    }

    /**
     * @param whole false to only read how the accounts stand and who is there: the two weeks of the log and what sudo lets
     *              each account do are then those of the last whole reading, unless it is old or the accounts changed since
     */
    public UsersReport read(boolean whole) {
        return OnlyReading.of(() -> readNow(whole));
    }

    private UsersReport readNow(boolean whole) {
        List<String> notes = new ArrayList<>();
        long now = System.nanoTime();
        boolean all = whole || longRead == null || longAsRoot != rootOn() || now - longAt > LONG_EVERY;
        CommandEntry entry = runAsRoot(all ? UserCommands.READ : UserCommands.STANDS, READ).answered();
        String output = entry.output();
        String standing = UserCommands.section(output, "passwd") + UserCommands.section(output, "allgroups");
        if (!all && !output.isBlank() && !standing.equals(longStanding)) {
            CommandEntry more = runAsRoot(UserCommands.LONG, READ).answered();
            longRead = more.output();
            all = true;
        } else if (all) {
            int from = output.indexOf("\n@@journal");
            longRead = from < 0 ? null : output.substring(from + 1);
        }
        if (all) {
            longAt = now;
            longAsRoot = rootOn();
            longStanding = standing;
        }
        output = output.contains("\n@@journal") || longRead == null ? output : output + "\n" + longRead;
        if (output.isBlank()) {
            notes.add(entry.error().isBlank() ? t("the server did not answer") : entry.error().strip().lines()
                    .findFirst().orElse(""));
        }
        ZoneOffset offset = UserCommands.offset(output);
        List<Account> accounts = UserCommands.accounts(output);
        // Through ssh there is always one, whatever it is called there.
        SshdSettings sshd = connection.here() && UserCommands.doorless(output) ? SshdSettings.ABSENT : SshdSettings.of(UserCommands.sshd(output),
                UserCommands.readsDropIns(output), UserCommands.section(output, "kubo"));
        java.time.Instant clock = UserCommands.now(output);
        boolean asRoot = rootOn();
        UserCommands.SignIns signIns = UserCommands.signIns(output, clock, offset);
        if (!sshd.readable()) {
            notes.add("the ssh server's settings need root to be read");
        }
        String login = UserCommands.section(output, "login").strip();
        return new UsersReport(clock, offset, login,
                connection.keyFingerprint().orElse(null), accounts, sshd, signIns.logins(), signIns.failures(),
                signIns.failuresRead(), UserCommands.sudoGroup(UserCommands.groups(output)), notes, asRoot,
                signIns.from(), UserCommands.allGroups(output), UserCommands.shells(output),
                UserCommands.standings(output, java.time.LocalDate.ofInstant(clock, java.time.ZoneOffset.UTC)),
                UserCommands.services(output), UserCommands.activity(output), UserCommands.activityRead(output),
                UserCommands.tools(output), UserCommands.comings(output, signIns.logins(), clock, offset));
    }

    /** Ends a session, and what runs in it. One of its own an account ends itself. */
    public CommandEntry end(UsersReport report, Session session) {
        String refusal = Lockout.ending(session);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        String command = Presence.end(session);
        return session.user().equals(report.login()) && !rootOn() ? run(command, READ) : runAsRoot(command, READ);
    }

    // Suspending, and what runs

    /** Shuts an account entirely, and with {@code endSessions} ends what runs as it. */
    public CommandEntry suspend(UsersReport report, Account account, boolean endSessions) {
        String refusal = Lockout.suspending(report, account);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return runAsRoot(UserCommands.suspend(account.name(), endSessions), READ);
    }

    public CommandEntry resume(UsersReport report, Account account) {
        return runAsRoot(UserCommands.resume(account.name()), READ);
    }

    /** Ends everything that runs as an account. */
    public CommandEntry endAll(UsersReport report, Account account) {
        String refusal = Lockout.endingAll(report, account);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return runAsRoot(UserCommands.endSessions(account.name()), READ);
    }

    /** Ends one process of an account. */
    public CommandEntry endProcess(UsersReport report, Account account, com.kubo.model.users.Running.Process process) {
        String refusal = Lockout.endingProcess(report, account, process);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        boolean own = account.name().equals(report.login());
        String command = UserCommands.endProcess(account.name(), process.pid());
        return own && !rootOn() ? run(command, READ) : runAsRoot(command, READ);
    }

    /** The processes of an account, each one's share of a core measured over a second. */
    public com.kubo.model.users.Running sample(Account account) {
        return OnlyReading.of(() -> sampleNow(account));
    }

    private com.kubo.model.users.Running sampleNow(Account account) {
        CommandEntry entry = runQuietly(UserCommands.sample(account.name())).answered();
        return UserCommands.running(entry.output());
    }

    // sudo

    /**
     * Writes the rule Kubo keeps for an account in its own sudoers file, checked by visudo before and after it is
     * in place; an empty rule takes the file away.
     */
    public CommandEntry writeSudo(UsersReport report, Account account, com.kubo.model.users.SudoFile rule) {
        String refusal = Lockout.writingSudo(report, account);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        for (String command : rule.commands()) {
            String problem = com.kubo.model.users.SudoFile.problem(command);
            if (problem != null) {
                throw new IllegalArgumentException(command + ": " + problem);
            }
        }
        if (!rule.any()) {
            return runAsRoot(UserCommands.removeSudo(account.name()), READ);
        }
        return writing(UserCommands.writeSudo(account.name()), rule.text(account.name()), true);
    }

    // Folders shared with a group

    /** What a folder is, before it is given to a group; null when it is not a folder that could be read. */
    public com.kubo.model.users.Sharing.Facts folderFacts(String path) {
        return OnlyReading.of(() -> folderFactsNow(path));
    }

    private com.kubo.model.users.Sharing.Facts folderFactsNow(String path) {
        CommandEntry entry = runAsRoot(UserCommands.folderFacts(path), READ).answered();
        return entry.success() ? UserCommands.facts(entry.output()) : null;
    }

    public CommandEntry share(UsersReport report, com.kubo.model.users.Sharing sharing) {
        if (report.group(sharing.group()) == null) {
            throw new IllegalStateException(t("there is no group {0} on this server",
                    sharing.group()));
        }
        return runAsRoot(UserCommands.share(sharing), Duration.ofMinutes(5));
    }

    /** Lists a folder of the server, for the picker that walks to the folder a group is given. */
    public com.kubo.model.files.DirectoryListing list(String path) {
        return OnlyReading.of(() -> listNow(path));
    }

    private com.kubo.model.files.DirectoryListing listNow(String path) {
        CommandEntry entry = runAsRoot(com.kubo.files.ListingParser.command(path), READ);
        if (!entry.ran()) {
            return com.kubo.model.files.DirectoryListing.unread(path, entry.error());
        }
        return com.kubo.files.ListingParser.parse(path, entry.output(), entry.error());
    }

    // Keys

    public CommandEntry addKey(UsersReport report, Account account, String key) {
        return addKey(report, account, key, KeyLimits.NONE);
    }

    /** @param limits what it is held to from the start */
    public CommandEntry addKey(UsersReport report, Account account, String key, KeyLimits limits) {
        String problem = AuthorizedKey.problem(key) != null ? AuthorizedKey.problem(key) : limits.problem();
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        String fingerprint = AuthorizedKey.fingerprint(key.strip().split("\\s+")[1]);
        if (account.holds(fingerprint)) {
            throw new IllegalStateException(t("{0} already has this key", account.name()));
        }
        boolean own = account.name().equals(report.login()) && !rootOn();
        String line = limits.any() ? AuthorizedKey.parse(0, key).line(limits) : key.strip();
        return writing(UserCommands.addKey(account.name(), account.home(), own), line + "\n", !own);
    }

    public CommandEntry removeKey(UsersReport report, Account account, AuthorizedKey key) {
        String refusal = Lockout.removingKey(report, account, key);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return rewriting(report, account, UserCommands.withoutLine(account.keyFile(), key.line()));
    }

    /** Holds a key to this, whatever it was held to before. */
    public CommandEntry limitKey(UsersReport report, Account account, AuthorizedKey key, KeyLimits limits) {
        String refusal = Lockout.limitingKey(report, account, key);
        if (refusal == null) {
            refusal = limits.problem();
        }
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return rewriting(report, account, UserCommands.withLine(account.keyFile(), key.line(), key.line(limits)));
    }

    /** Writes the keys of an account, when they are still the ones that were read. */
    private CommandEntry rewriting(UsersReport report, Account account, String keys) {
        boolean own = account.name().equals(report.login()) && !rootOn();
        String check = UserCommands.readKeys(account.home(), own);
        CommandEntry now = (own ? run(check, READ) : runAsRoot(check, READ)).answered();
        if (!normal(now.output()).equals(normal(account.keyFile()))) {
            throw new IllegalStateException(t("the keys of {0} changed: read them again",
                    account.name()));
        }
        return writing(UserCommands.writeKeys(account.name(), account.home(), own), keys, !own);
    }

    private static String normal(String text) {
        return text == null ? "" : text.replace("\r", "").replaceAll("\\s+$", "");
    }

    // Passwords and sudo

    public CommandEntry lock(UsersReport report, Account account, boolean lock) {
        if (lock) {
            String refusal = Lockout.locking(report, account);
            if (refusal != null) {
                throw new IllegalStateException(refusal);
            }
        }
        return runAsRoot(lock ? UserCommands.lock(account.name()) : UserCommands.unlock(account.name()), READ);
    }

    public CommandEntry sudo(UsersReport report, Account account, boolean give) {
        if (!give) {
            String refusal = Lockout.removingSudo(report, account);
            if (refusal != null) {
                throw new IllegalStateException(refusal);
            }
        }
        if (report.sudoGroup().isEmpty()) {
            throw new IllegalStateException(t("this server has no sudo, wheel or admin group"));
        }
        return runAsRoot(UserCommands.sudo(account.name(), report.sudoGroup(), give), READ);
    }

    // The account itself

    /** Sets a password. It goes on chpasswd's standard input and is wiped once sent. */
    public CommandEntry setPassword(Account account, char[] password) {
        byte[] input = UserCommands.passwordInput(account.name(), password);
        try {
            return writingBytes(UserCommands.SET_PASSWORD, input);
        } finally {
            java.util.Arrays.fill(input, (byte) 0);
            java.util.Arrays.fill(password, '\0');
        }
    }

    public CommandEntry rename(UsersReport report, Account account, String newName, boolean moveHome) {
        String refusal = Lockout.renaming(report, account);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        if (report.account(newName) != null || report.group(newName) != null && !newName.equals(account.name())) {
            throw new IllegalStateException(t("{0} is already taken on this server", newName));
        }
        return runAsRoot(UserCommands.rename(account.name(), newName, moveHome), READ);
    }

    public CommandEntry member(UsersReport report, Account account, String group, boolean add) {
        if (!add) {
            String refusal = Lockout.leaving(report, account, group);
            if (refusal != null) {
                throw new IllegalStateException(refusal);
            }
        }
        if (report.group(group) == null) {
            throw new IllegalStateException(t("there is no group {0} on this server", group));
        }
        return runAsRoot(UserCommands.member(account.name(), group, add), READ);
    }

    /** Makes a group people can put accounts in. */
    public CommandEntry createGroup(UsersReport report, String name) {
        if (report.group(name) != null || report.account(name) != null) {
            throw new IllegalStateException(t("{0} is already taken on this server", name));
        }
        return runAsRoot(UserCommands.createGroup(name), READ);
    }

    /**
     * Deletes a group people made, once nobody is in it. The system's own groups stay: something on the server
     * relies on each of them.
     */
    public CommandEntry deleteGroup(UsersReport report, String name) {
        com.kubo.model.users.Group group = report.group(name);
        if (group == null) {
            throw new IllegalStateException(t("there is no group {0} on this server", name));
        }
        if (group.gid() < 1000 || group.gid() >= 65534) {
            throw new IllegalStateException(t("{0} is one of the system's groups", name));
        }
        if (!group.members().isEmpty()) {
            throw new IllegalStateException(t("{0} still has {1}", name, String.join(", ", group.members())));
        }
        if (report.account(name) != null) {
            throw new IllegalStateException(t("{0} is the own group of this account", name));
        }
        return runAsRoot(UserCommands.deleteGroup(name), READ);
    }

    public CommandEntry shell(UsersReport report, Account account, String shell) {
        String refusal = Lockout.shell(report, account, shell);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        if (!report.shells().contains(shell) && !shell.endsWith("/nologin")) {
            throw new IllegalStateException(t("{0} is not a shell this server lists", shell));
        }
        return runAsRoot(UserCommands.shell(account.name(), shell), READ);
    }

    /**
     * An account for somebody.
     *
     * @param keys     what it signs in with, as authorized_keys has them
     * @param password empty for none; wiped once it is set
     * @param end      the first day it no longer gets in, or null
     */
    public record Invitation(String name, String shell, List<String> keys, char[] password, List<String> groups,
                             java.time.LocalDate end) {
    }

    /**
     * What came of an invitation.
     *
     * @param made    whether the account is there
     * @param trouble what did not take, null when all did
     * @param prints  the keys the server shows who comes for the first time, as ssh tells them
     */
    public record Invited(boolean made, String trouble, List<String> prints) {
    }

    /** Makes the account, with its end before anything that lets in: nobody gets in without the end that was asked. */
    public Invited invite(UsersReport report, Invitation wanted) {
        String name = wanted.name();
        boolean made = false;
        try {
            if (report.account(name) != null || report.group(name) != null) {
                return new Invited(false, t("{0} is taken", name), List.of());
            }
            CommandEntry entry = runAsRoot(UserCommands.create(name, wanted.shell()), READ);
            if (!entry.success()) {
                return new Invited(false, problem(entry), List.of());
            }
            made = true;
            UsersReport now = read(true);
            Account account = now.account(name);
            if (account == null) {
                return new Invited(true, t("it could not be read"), List.of());
            }
            List<String> troubles = new ArrayList<>();
            if (wanted.end() != null) {
                CommandEntry ended = expire(now, account, wanted.end());
                if (!ended.success()) {
                    return new Invited(true, problem(ended), List.of());
                }
            }
            if (wanted.password().length > 0) {
                note(troubles, setPassword(account, wanted.password()));
            }
            for (String key : wanted.keys()) {
                note(troubles, addKey(now, account, key));
            }
            for (String group : wanted.groups()) {
                note(troubles, member(now, account, group, true));
            }
            return new Invited(true, troubles.isEmpty() ? null : String.join("; ", troubles), hostPrints());
        } catch (RuntimeException e) {
            if (!made) {
                throw e;
            }
            return new Invited(true, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), List.of());
        } finally {
            java.util.Arrays.fill(wanted.password(), '\0');
        }
    }

    private static void note(List<String> troubles, CommandEntry entry) {
        if (!entry.success()) {
            troubles.add(problem(entry));
        }
    }

    /** The keys of the server itself. Their public halves are there for anybody to read. */
    public List<String> hostPrints() {
        return UserCommands.hostPrints(run(UserCommands.HOST_PRINTS, CHECK).output());
    }

    /** Sets the day an account stops signing in; null takes the end away. */
    public CommandEntry expire(UsersReport report, Account account, java.time.LocalDate day) {
        String refusal = Lockout.expiring(report, account, day);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return runAsRoot(UserCommands.expire(account.name(), day), READ);
    }

    /**
     * Deletes an account after putting its home folder in an archive under {@link UserCommands#ARCHIVES}.
     *
     * @param stamp names the archive, as {@code yyyyMMdd-HHmm}
     */
    public CommandEntry deleteArchiving(UsersReport report, Account account, String stamp) {
        String refusal = Lockout.deleting(report, account);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return runAsRoot(UserCommands.archiveAndDelete(account.name(), account.home(), stamp), READ);
    }

    public CommandEntry delete(UsersReport report, Account account, boolean removeHome) {
        String refusal = Lockout.deleting(report, account);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        return runAsRoot(UserCommands.delete(account.name(), removeHome), READ);
    }

    private static String problem(CommandEntry entry) {
        String text = entry.error().isBlank() ? entry.output() : entry.error();
        return text == null || text.isBlank() ? t("it failed without saying why") : firstLine(text);
    }

    // The SSH server

    /**
     * Changes who the SSH server lets in, through Kubo's own files in sshd_config.d, then checks the whole
     * configuration, reloads, and reads back what sshd really does. Anything that fails puts the files back as
     * they were, so the server is never left with a configuration it refuses.
     *
     * @param passwords whether a password gets in, or null to leave that as it is
     * @param root      what PermitRootLogin becomes, or null to leave it
     * @return null when it took effect, or what happened instead
     */
    public String setSshd(UsersReport report, Boolean passwords, String root) {
        SshdSettings sshd = report.sshd();
        if (!sshd.dropIns()) {
            throw new IllegalStateException(t("sshd_config does not include sshd_config.d"));
        }
        String refusal = Boolean.FALSE.equals(passwords) ? Lockout.passwordsOff(report) : null;
        if (refusal == null && "no".equals(root)) {
            refusal = Lockout.rootLoginOff(report);
        }
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        Map<String, String> before = SshdFiles.read(sshd.kuboFile());
        Map<String, String> settings = new LinkedHashMap<>();
        Map<String, String> expected = new LinkedHashMap<>();
        if (passwords != null) {
            String value = passwords ? "yes" : "no";
            settings.put("PasswordAuthentication", value);
            // The other door a password comes through: closed with it, or it stays open behind a "no".
            settings.put("KbdInteractiveAuthentication", value);
            expected.put("PasswordAuthentication", value);
        }
        if (root != null) {
            settings.put("PermitRootLogin", root);
            expected.put("PermitRootLogin", root);
        }
        Map<String, String> after = SshdFiles.with(before, settings);
        CommandEntry written = runAsRoot(SshdFiles.write(before, after) + " && sshd -t", READ);
        if (!written.success()) {
            runAsRoot(SshdFiles.write(after, before), READ);
            return t("sshd refused, reverted: {0}", firstLine(written.error().isBlank() ? written.output() : written.error()));
        }
        CommandEntry reloaded = runAsRoot(UserCommands.RELOAD_SSHD, READ);
        if (!reloaded.success()) {
            runAsRoot(SshdFiles.write(after, before), READ);
            runAsRoot(UserCommands.RELOAD_SSHD, READ);
            return t("sshd did not reload, reverted: {0}", firstLine(reloaded.error()));
        }
        String other = UserCommands.notTaken(runAsRoot(UserCommands.CHECK_SSHD, READ).output(), expected);
        return other == null ? null : t("written and reloaded, but another file sets it first: look for {0} in /etc/ssh/sshd_config", other);
    }

    // Running

    /**
     * A read made every few seconds while its tab is open, as root when root is on, kept out of the journal so it
     * does not bury the commands that changed something.
     */
    private CommandEntry runQuietly(String command) {
        if (!rootOn()) {
            return connection.exec(AdminPath.with(command), null, READ);
        }
        Privilege.Command wrapped = privilege.asRoot(AdminPath.with(command));
        return connection.exec(wrapped.command(), wrapped.input(), READ);
    }

    private CommandEntry run(String command, Duration timeout) {
        CommandEntry raw = connection.exec(AdminPath.with(command), null, timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.USERS);
        return entry;
    }

    private CommandEntry runAsRoot(String command, Duration timeout) {
        if (!rootOn()) {
            return run(command, timeout);
        }
        Privilege.Command wrapped = privilege.asRoot(AdminPath.with(command));
        CommandEntry raw = connection.exec(wrapped.command(), wrapped.input(), timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.USERS);
        return entry;
    }

    private CommandEntry writing(String command, String content, boolean asRoot) {
        byte[] bytes = content.getBytes(StandardCharsets.UTF_8);
        CommandEntry raw;
        boolean root = asRoot && rootOn();
        if (root) {
            Privilege.Command wrapped = privilege.asRootReadingInput(AdminPath.with(command));
            raw = connection.exec(wrapped.command(), join(wrapped.input(), bytes), READ);
        } else {
            raw = connection.exec(AdminPath.with(command), bytes, READ);
        }
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, root, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.USERS);
        return entry;
    }

    /** A command run as root with bytes on its standard input that are not a string, such as a password. */
    private CommandEntry writingBytes(String command, byte[] content) {
        CommandEntry raw;
        boolean root = rootOn();
        byte[] input = null;
        try {
            if (root) {
                Privilege.Command wrapped = privilege.asRootReadingInput(AdminPath.with(command));
                input = join(wrapped.input(), content);
                raw = connection.exec(wrapped.command(), input, READ);
            } else {
                raw = connection.exec(AdminPath.with(command), content, READ);
            }
        } finally {
            if (input != null && input != content) {
                java.util.Arrays.fill(input, (byte) 0);
            }
        }
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, root, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.USERS);
        return entry;
    }

    private static byte[] join(byte[] first, byte[] second) {
        if (first == null) {
            return second;
        }
        byte[] both = new byte[first.length + second.length];
        System.arraycopy(first, 0, both, 0, first.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    private static String firstLine(String text) {
        return text == null ? "" : text.strip().lines().findFirst().orElse("");
    }

}
