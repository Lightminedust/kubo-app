package com.kubo.model.users;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * One account read as a chain, the way an intruder would walk it: every way in, each key and the password, through
 * the SSH door to the account; then every way on from the account, to root through sudo or around it through
 * docker, and to the parts of the system its groups open.
 *
 * <p>The verdict is the shortest walk from outside to root: "a key is enough for root" when a key gets in and sudo
 * asks nothing, or the account is in docker. Only what was read decides it; a part that needs root to be read
 * leaves the verdict unknown rather than fine.
 *
 * @param ways    the ways in, keys first, the password last
 * @param gate    what the account itself lets past the door
 * @param ups     the ways on from the account, root first
 * @param verdict the shortest walk to root, in one word
 */
public record Reach(List<Way> ways, Gate gate, List<Up> ups, Verdict verdict) {

    /** A key unused this long, by sshd's log, is drawn faint. */
    public static final Duration STALE = Duration.ofDays(14);

    public enum WayKind { KEY, PASSWORD }

    /** Where a way in stops. */
    public enum Stop {
        /** It gets in. */
        NONE,
        /** There is nothing to get in with: the password is locked. */
        SOURCE,
        /** The SSH server refuses it. */
        DOOR,
        /** The account refuses it: no shell, or its end has come. */
        ACCOUNT,
        /** The key was given an end, which has come. */
        OVER,
        /** Telling needs root. */
        UNKNOWN
    }

    /**
     * One way in.
     *
     * @param key      the key, or null for the password and for keys that need root to be read
     * @param lastUse  the last time it signed in, by sshd's log, or null
     * @param session  true for the key this very session came in with
     * @param stale    true when sshd's log shows it unused for {@link #STALE}
     */
    public record Way(WayKind kind, AuthorizedKey key, Stop stop, Instant lastUse, boolean session, boolean stale) {
    }

    /** What the account lets past the door. */
    public enum Gate {
        /** A session opens. */
        OPEN,
        /** Its shell refuses a session, but sshd still opens tunnels for whoever signs in. */
        TUNNELS,
        /** Its shell refuses a session, and sshd opens no tunnel either. */
        NO_SHELL,
        /** Its end has passed. */
        EXPIRED,
        /** Kubo suspended it. */
        SUSPENDED
    }

    public enum UpKind {
        /** sudo, for everything. */
        SUDO,
        /** sudo, for one command. */
        COMMAND,
        /** A group as strong as root: docker, lxd, disk. */
        ROOT_GROUP,
        /** A group that opens part of the system, or one people made. */
        GROUP
    }

    /** How a way on goes through the sudo wall. */
    public enum Pass {
        /** Nothing is asked. */
        FREE,
        /** Its password is asked. */
        PASSWORD,
        /** Its password is asked, and it has none that works: locked. */
        BLOCKED,
        /** sudo lets nothing through. */
        NONE,
        /** Telling needs root. */
        UNKNOWN,
        /** There is no wall: a group's door is open to its members. */
        OPEN
    }

    /**
     * One way on.
     *
     * @param command   the command, for one that sudo runs alone
     * @param group     the group it goes through, for a group
     * @param shell     true when the command gives a root shell whatever it was meant for
     * @param waits     true when it is the account's from its next sign in: its open sessions do not have it yet
     * @param lingering true when it left the account but a running process of it still holds it
     */
    public record Up(UpKind kind, Pass pass, String command, Group group, boolean shell, boolean waits,
                     boolean lingering) {
    }

    /** How bad the verdict is. */
    public enum Level { DANGER, CAUTION, FINE, CLOSED, UNKNOWN }

    public enum Verdict {
        /** Root itself, and a password gets in. */
        ROOT_BY_PASSWORD(Level.DANGER),
        /** Root itself, a key gets in. */
        ROOT_BY_KEY(Level.CAUTION),
        /** A password gets in, and then nothing more is asked to be root. */
        PASSWORD_IS_ROOT(Level.DANGER),
        /** A key gets in, and then nothing more is asked to be root. */
        KEY_IS_ROOT(Level.DANGER),
        /** Root after its password. */
        ROOT_WITH_PASSWORD(Level.CAUTION),
        /** Some commands as root without a password. */
        SOME_COMMANDS(Level.CAUTION),
        /** In, and no way to root. */
        NO_ROOT(Level.FINE),
        /** In, and only for what its keys are held to: files, one command, a port. */
        HELD(Level.FINE),
        /** Tunnels only: no session, so no sudo either. */
        TUNNELS_ONLY(Level.CAUTION),
        /** Nothing gets in. */
        NO_ENTRY(Level.CLOSED),
        /** In the sudo group, and what sudo does needs root to be read. */
        SUDO_UNREAD(Level.CAUTION),
        /** Not enough was read to tell. */
        UNKNOWN(Level.UNKNOWN);

        private final Level level;

        Verdict(Level level) {
            this.level = level;
        }

        public Level level() {
            return level;
        }
    }

    public Reach {
        ways = List.copyOf(ways);
        ups = List.copyOf(ups);
    }

    /** The ways that get in. */
    public List<Way> entering() {
        return ways.stream().filter(way -> way.stop() == Stop.NONE).toList();
    }

    /** True when the way on gives root: sudo asking nothing, a command that is a shell, or a root-strong group. */
    public static boolean givesRoot(Up up) {
        if (up.lingering()) {
            return false;
        }
        return switch (up.kind()) {
            case SUDO -> up.pass() == Pass.FREE;
            case COMMAND -> up.pass() == Pass.FREE && up.shell();
            case ROOT_GROUP -> true;
            case GROUP -> false;
        };
    }

    /** Reads one account of a reading. */
    public static Reach of(UsersReport report, Account account) {
        return of(report, account, report.standing(account.name()));
    }

    /** Reads one account as it would be with this standing: what a suspension or a sudo rule would leave. */
    public static Reach of(UsersReport report, Account account, Standing standing) {
        SshdSettings sshd = report.sshd();
        Gate gate = gate(sshd, standing, account);
        List<Way> ways = new ArrayList<>();
        boolean log = report.signInsFrom().equals("sshd's log");

        // The keys.
        if (!account.keysReadable()) {
            ways.add(new Way(WayKind.KEY, null, Stop.UNKNOWN, null, false, false));
        }
        for (AuthorizedKey key : account.keys()) {
            Stop stop;
            if (KeyLimits.of(key).over(LocalDateTime.ofInstant(report.now(), report.offset()))) {
                stop = Stop.OVER;
            } else if (!key.sentTo().isEmpty() || sshd.readable() && (!sshd.keys() || account.root() && !sshd.rootKey(key))) {
                stop = Stop.DOOR;
            } else if (account.root() && !sshd.readable()) {
                // Whether root may come in at all is sshd's to say, and sshd -T needs root.
                stop = Stop.UNKNOWN;
            } else if (gate == Gate.OPEN || gate == Gate.TUNNELS) {
                stop = Stop.NONE;
            } else {
                stop = Stop.ACCOUNT;
            }
            Instant used = log ? Account.lastUse(account.name(), key.fingerprint(), report.logins()) : null;
            boolean stale = log && (used == null || Duration.between(used, report.now()).compareTo(STALE) > 0);
            boolean session = account.name().equals(report.login()) && key.fingerprint().equals(report.sessionKey());
            ways.add(new Way(WayKind.KEY, key, stop, used, session, stale && !session));
        }

        // The password.
        Stop password = switch (account.password()) {
            case LOCKED -> Stop.SOURCE;
            case UNKNOWN -> Stop.UNKNOWN;
            case SET, EMPTY -> {
                boolean refusedHere = account.password() == Account.Password.EMPTY && !sshd.emptyPasswords();
                if (!sshd.readable()) {
                    yield Stop.UNKNOWN;
                }
                if (!sshd.passwordsAccepted() || refusedHere
                        || account.root() && !sshd.rootPassword()) {
                    yield Stop.DOOR;
                }
                yield gate == Gate.OPEN || gate == Gate.TUNNELS ? Stop.NONE : Stop.ACCOUNT;
            }
        };
        Instant typed = null;
        if (log) {
            for (Login login : report.logins()) {
                if (login.ok() && login.user().equals(account.name()) && login.key().isEmpty()
                        && (login.method().startsWith("password") || login.method().startsWith("keyboard"))
                        && (typed == null || login.at().isAfter(typed))) {
                    typed = login.at();
                }
            }
        }
        boolean typedSession = account.name().equals(report.login()) && report.sessionKey() == null;
        ways.add(new Way(WayKind.PASSWORD, null, password, typed, typedSession, false));

        List<Up> ups = account.root() ? List.of() : ups(report, account, standing);
        return new Reach(ways, gate, ups, verdict(account, gate, ways, ups));
    }

    private static Gate gate(SshdSettings sshd, Standing standing, Account account) {
        if (standing.expiry() == Standing.Expiry.SUSPENDED) {
            return Gate.SUSPENDED;
        }
        if (standing.expiry() == Standing.Expiry.EXPIRED) {
            return Gate.EXPIRED;
        }
        if (account.canSignIn()) {
            return Gate.OPEN;
        }
        boolean something = account.keysReadable() && !account.keys().isEmpty()
                || account.password() == Account.Password.SET;
        return sshd.readable() && sshd.forwarding() && something ? Gate.TUNNELS : Gate.NO_SHELL;
    }

    private static List<Up> ups(UsersReport report, Account account, Standing standing) {
        List<Up> ups = new ArrayList<>();
        // sudo for everything: free, after its password, blocked by a locked one, or nothing.
        Pass asked = switch (account.password()) {
            case LOCKED -> Pass.BLOCKED;
            // An empty password is no question: sudo takes it as it is.
            case EMPTY -> Pass.FREE;
            default -> Pass.PASSWORD;
        };
        switch (standing.sudo()) {
            case FREE_ALL -> ups.add(new Up(UpKind.SUDO, Pass.FREE, null, null, true, false, false));
            case ASKS -> ups.add(new Up(UpKind.SUDO, asked, null, null, true, false, false));
            case FREE_SOME -> {
                if (standing.asksAll()) {
                    ups.add(new Up(UpKind.SUDO, asked, null, null, true, false, false));
                }
                for (String command : standing.freeCommands()) {
                    ups.add(new Up(UpKind.COMMAND, Pass.FREE, command, null, SudoFile.escapes(command), false,
                            false));
                }
            }
            case NONE -> ups.add(new Up(UpKind.SUDO, Pass.NONE, null, null, false, false, false));
            case UNKNOWN -> ups.add(new Up(UpKind.SUDO, Pass.UNKNOWN, null, null, false, false, false));
        }
        // The groups: root-strong ones first, then the ones that open something.
        for (Group.Kind wanted : List.of(Group.Kind.ROOT, Group.Kind.ACCESS, Group.Kind.PROJECT)) {
            for (Group group : report.groups()) {
                if (group.sudoGroup() || report.kindOf(group) != wanted) {
                    continue;
                }
                boolean in = group.members().contains(account.name())
                        || wanted == Group.Kind.PROJECT && report.primary(account, group);
                boolean lingering = report.keepsAfterLeaving(account, group);
                if (!in && !lingering) {
                    continue;
                }
                ups.add(new Up(wanted == Group.Kind.ROOT ? UpKind.ROOT_GROUP : UpKind.GROUP, Pass.OPEN, null, group,
                        wanted == Group.Kind.ROOT, report.waitsForSignIn(account, group), lingering));
            }
        }
        return ups;
    }

    private static Verdict verdict(Account account, Gate gate, List<Way> ways, List<Up> ups) {
        boolean byKey = ways.stream().anyMatch(way -> way.kind() == WayKind.KEY && way.stop() == Stop.NONE
                && KeyLimits.of(way.key()).opens() == KeyLimits.Opens.ALL);
        boolean held = ways.stream().anyMatch(way -> way.kind() == WayKind.KEY && way.stop() == Stop.NONE);
        boolean byPassword = ways.stream().anyMatch(way -> way.kind() == WayKind.PASSWORD
                && way.stop() == Stop.NONE);
        boolean unknown = ways.stream().anyMatch(way -> way.stop() == Stop.UNKNOWN);
        if (!byKey && !byPassword) {
            return unknown ? Verdict.UNKNOWN : held ? Verdict.HELD : Verdict.NO_ENTRY;
        }
        if (account.root()) {
            return byPassword ? Verdict.ROOT_BY_PASSWORD : Verdict.ROOT_BY_KEY;
        }
        if (gate == Gate.TUNNELS) {
            return Verdict.TUNNELS_ONLY;
        }
        if (ups.stream().anyMatch(Reach::givesRoot)) {
            return byPassword ? Verdict.PASSWORD_IS_ROOT : Verdict.KEY_IS_ROOT;
        }
        if (ups.stream().anyMatch(up -> up.kind() == UpKind.SUDO && up.pass() == Pass.PASSWORD)) {
            return Verdict.ROOT_WITH_PASSWORD;
        }
        if (ups.stream().anyMatch(up -> up.kind() == UpKind.COMMAND && up.pass() == Pass.FREE)) {
            return Verdict.SOME_COMMANDS;
        }
        if (ups.stream().anyMatch(up -> up.kind() == UpKind.SUDO && up.pass() == Pass.UNKNOWN)) {
            return account.sudo() ? Verdict.SUDO_UNREAD : Verdict.UNKNOWN;
        }
        return Verdict.NO_ROOT;
    }
}
