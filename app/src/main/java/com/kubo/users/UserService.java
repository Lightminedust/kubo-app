package com.kubo.users;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.model.users.Account;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Lockout;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.privilege.Privilege;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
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

    private final SshConnection connection;
    private final CommandService commands;
    private final Privilege privilege;

    public UserService(SshConnection connection, CommandService commands, Privilege privilege) {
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
        List<String> notes = new ArrayList<>();
        CommandEntry entry = runAsRoot(UserCommands.READ, READ);
        String output = entry.output();
        if (output.isBlank()) {
            notes.add(entry.error().isBlank() ? "the server did not answer" : entry.error().strip().lines()
                    .findFirst().orElse(""));
        }
        ZoneOffset offset = UserCommands.offset(output);
        List<Account> accounts = UserCommands.accounts(output);
        SshdSettings sshd = SshdSettings.of(UserCommands.sshd(output), UserCommands.readsDropIns(output),
                UserCommands.section(output, "kubo"));
        java.time.Instant now = UserCommands.now(output);
        boolean asRoot = rootOn();
        UserCommands.SignIns signIns = UserCommands.signIns(output, now, offset);
        if (!sshd.readable()) {
            notes.add("the ssh server's settings need root to be read");
        }
        String login = UserCommands.section(output, "login").strip();
        return new UsersReport(now, offset, login,
                connection.keyFingerprint().orElse(null), accounts, sshd, signIns.logins(), signIns.failures(),
                signIns.failuresRead(), UserCommands.sudoGroup(UserCommands.groups(output)), notes, asRoot,
                signIns.from(), UserCommands.allGroups(output), UserCommands.shells(output),
                UserCommands.standings(output, java.time.LocalDate.ofInstant(now, offset)),
                UserCommands.services(output), UserCommands.activity(output), UserCommands.activityRead(output),
                UserCommands.tools(output));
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
        CommandEntry entry = runQuietly(UserCommands.sample(account.name()));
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
        CommandEntry entry = runAsRoot(UserCommands.folderFacts(path), READ);
        return entry.success() ? UserCommands.facts(entry.output()) : null;
    }

    public CommandEntry share(UsersReport report, com.kubo.model.users.Sharing sharing) {
        if (report.group(sharing.group()) == null) {
            throw new IllegalStateException("there is no group " + sharing.group() + " on this server");
        }
        return runAsRoot(UserCommands.share(sharing), Duration.ofMinutes(5));
    }

    /** Lists a folder of the server, for the picker that walks to the folder a group is given. */
    public com.kubo.model.files.DirectoryListing list(String path) {
        CommandEntry entry = runAsRoot(com.kubo.files.ListingParser.command(path), READ);
        if (!entry.ran()) {
            return com.kubo.model.files.DirectoryListing.failed(path, entry.error());
        }
        return com.kubo.files.ListingParser.parse(path, entry.output(), entry.error());
    }

    // Keys

    public CommandEntry addKey(UsersReport report, Account account, String key) {
        String problem = AuthorizedKey.problem(key);
        if (problem != null) {
            throw new IllegalArgumentException(problem);
        }
        String fingerprint = AuthorizedKey.fingerprint(key.strip().split("\\s+")[1]);
        if (account.holds(fingerprint)) {
            throw new IllegalStateException(account.name() + " already has this key");
        }
        boolean own = account.name().equals(report.login()) && !rootOn();
        return writing(UserCommands.addKey(account.name(), account.home(), own), key.strip() + "\n", !own);
    }

    public CommandEntry removeKey(UsersReport report, Account account, AuthorizedKey key) {
        String refusal = Lockout.removingKey(report, account, key);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        boolean own = account.name().equals(report.login()) && !rootOn();
        String check = UserCommands.readKeys(account.home(), own);
        CommandEntry now = own ? run(check, READ) : runAsRoot(check, READ);
        if (!normal(now.output()).equals(normal(account.keyFile()))) {
            throw new IllegalStateException("the keys of " + account.name() + " changed: read them again");
        }
        return writing(UserCommands.writeKeys(account.name(), account.home(), own),
                UserCommands.withoutLine(account.keyFile(), key.line()), !own);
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
            throw new IllegalStateException("this server has no sudo, wheel or admin group");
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
            throw new IllegalStateException(newName + " is already taken on this server");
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
            throw new IllegalStateException("there is no group " + group + " on this server");
        }
        return runAsRoot(UserCommands.member(account.name(), group, add), READ);
    }

    /** Makes a group people can put accounts in. */
    public CommandEntry createGroup(UsersReport report, String name) {
        if (report.group(name) != null || report.account(name) != null) {
            throw new IllegalStateException(name + " is already taken on this server");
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
            throw new IllegalStateException("there is no group " + name + " on this server");
        }
        if (group.gid() < 1000 || group.gid() >= 65534) {
            throw new IllegalStateException(name + " is one of the system's groups");
        }
        if (!group.members().isEmpty()) {
            throw new IllegalStateException(name + " still has " + String.join(", ", group.members()));
        }
        if (report.account(name) != null) {
            throw new IllegalStateException(name + " is the account " + name + "'s own group");
        }
        return runAsRoot(UserCommands.deleteGroup(name), READ);
    }

    public CommandEntry shell(UsersReport report, Account account, String shell) {
        String refusal = Lockout.shell(report, account, shell);
        if (refusal != null) {
            throw new IllegalStateException(refusal);
        }
        if (!report.shells().contains(shell) && !shell.endsWith("/nologin")) {
            throw new IllegalStateException(shell + " is not a shell this server lists");
        }
        return runAsRoot(UserCommands.shell(account.name(), shell), READ);
    }

    /**
     * Makes an account: its home folder, its shell, its password when one is given (else it signs in with a key
     * only), and sudo when asked.
     *
     * @return null when everything took, or what did not
     */
    public String create(UsersReport report, String name, String shell, char[] password, boolean sudo) {
        if (report.account(name) != null || report.group(name) != null) {
            return name + " is already taken on this server";
        }
        CommandEntry made = runAsRoot(UserCommands.create(name, shell), READ);
        if (!made.success()) {
            return problem(made);
        }
        Account account = new Account(name, 1000, "/home/" + name, shell, false, false, Account.Password.LOCKED,
                List.of(), true, "");
        if (password != null && password.length > 0) {
            CommandEntry set = setPassword(account, password);
            if (!set.success()) {
                return "the account is made, but its password was not set: " + problem(set);
            }
        }
        if (sudo && !report.sudoGroup().isEmpty()) {
            CommandEntry given = runAsRoot(UserCommands.member(name, report.sudoGroup(), true), READ);
            if (!given.success()) {
                return "the account is made, but not given sudo: " + problem(given);
            }
        }
        return null;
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
        return text == null || text.isBlank() ? "it failed without saying why" : firstLine(text);
    }

    // The SSH server

    /**
     * Changes one setting of the SSH server, through Kubo's own file in sshd_config.d, then checks the whole
     * configuration, reloads, and reads back what sshd really does. Anything that fails puts the file back as
     * it was, so the server is never left with a configuration it refuses.
     *
     * @return null when it took effect, or what happened instead
     */
    public String setSshd(UsersReport report, String key, String value) {
        SshdSettings sshd = report.sshd();
        if (!sshd.dropIns()) {
            throw new IllegalStateException("sshd_config does not include sshd_config.d");
        }
        if (key.equalsIgnoreCase("PasswordAuthentication") && value.equals("no")) {
            String refusal = Lockout.passwordsOff(report);
            if (refusal != null) {
                throw new IllegalStateException(refusal);
            }
        }
        if (key.equalsIgnoreCase("PermitRootLogin") && value.equals("no")) {
            String refusal = Lockout.rootLoginOff(report);
            if (refusal != null) {
                throw new IllegalStateException(refusal);
            }
        }
        String before = sshd.kuboFile();
        String after = UserCommands.withSetting(before, key, value);
        if (key.equalsIgnoreCase("PasswordAuthentication")) {
            // The other door a password comes through: closed with it, or it stays open behind a "no".
            after = UserCommands.withSetting(after, "KbdInteractiveAuthentication", value);
        }
        CommandEntry written = writing(UserCommands.WRITE_SSHD, after, true);
        if (!written.success()) {
            restore(before);
            return "sshd refused, reverted: "
                    + firstLine(written.error().isBlank() ? written.output() : written.error());
        }
        CommandEntry reloaded = runAsRoot(UserCommands.RELOAD_SSHD, READ);
        if (!reloaded.success()) {
            restore(before);
            runAsRoot(UserCommands.RELOAD_SSHD, READ);
            return "sshd did not reload, reverted: " + firstLine(reloaded.error());
        }
        String now = runAsRoot(UserCommands.CHECK_SSHD, READ).output().toLowerCase(java.util.Locale.ROOT);
        String expected = key.toLowerCase(java.util.Locale.ROOT) + " " + value.toLowerCase(java.util.Locale.ROOT);
        if (!now.contains(expected)) {
            return "written and reloaded, but sshd still says otherwise: another file sets it first. "
                    + "Look for " + key + " in /etc/ssh/sshd_config.";
        }
        return null;
    }

    private void restore(String before) {
        if (before == null || before.isBlank()) {
            runAsRoot(UserCommands.REMOVE_SSHD, READ);
        } else {
            writing(UserCommands.RESTORE_SSHD, before, true);
        }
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
