package com.kubo.model.users;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Everything one reading of the accounts says: who can sign in and how, who did, and who tried.
 *
 * @param login        the account this session signed in as
 * @param sessionKey   the fingerprint of the key this session signed in with, or null for a password
 * @param accounts     the accounts of people: root, and the range login.defs gives people (1000 and up)
 * @param sudoGroup    the group that gives sudo here: sudo, wheel or admin, or empty when none exists
 * @param failuresRead false when the failed attempts could not be read
 * @param asRoot       true when it was read as root: what stayed closed then is not there at all
 * @param signInsFrom  where the sign ins come from, in a few words: "sshd's log", "last", or empty for nowhere
 * @param standings    each account's expiry and what sudo does for it, by name; read as root only
 * @param services     the accounts the system and its programs run as: below the people's range, and nobody
 * @param activity     what runs as each account, by name
 * @param activityRead false when /proc hides other accounts' processes from this one: their activity is unknown
 * @param tools        where systemctl and nologin are on this server
 */
public record UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                          SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                          String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom,
                          List<Group> groups, List<String> shells, Map<String, Standing> standings,
                          List<Account> services, Map<String, Activity> activity, boolean activityRead,
                          Tools tools, Comings comings) {

    /** Where two programs Kubo writes into commands are, as {@code command -v} found them; empty when not found. */
    public record Tools(String systemctl, String nologin) {

        public static final Tools UNKNOWN = new Tools("", "");

        public Tools {
            systemctl = systemctl == null ? "" : systemctl;
            nologin = nologin == null ? "" : nologin;
        }
    }

    public static final UsersReport EMPTY = new UsersReport(Instant.EPOCH, ZoneOffset.UTC, "", null, List.of(),
            SshdSettings.UNKNOWN, List.of(), List.of(), false, "", List.of());

    public UsersReport {
        Objects.requireNonNull(now, "now");
        offset = offset == null ? ZoneOffset.UTC : offset;
        login = login == null ? "" : login;
        accounts = List.copyOf(accounts);
        sshd = sshd == null ? SshdSettings.UNKNOWN : sshd;
        logins = List.copyOf(logins);
        failures = List.copyOf(failures);
        sudoGroup = sudoGroup == null ? "" : sudoGroup;
        notes = List.copyOf(notes);
        signInsFrom = signInsFrom == null ? "" : signInsFrom;
        groups = groups == null ? List.of() : List.copyOf(groups);
        shells = shells == null ? List.of() : List.copyOf(shells);
        standings = standings == null ? Map.of() : Map.copyOf(standings);
        services = services == null ? List.of() : List.copyOf(services);
        activity = activity == null ? Map.of() : Map.copyOf(activity);
        tools = tools == null ? Tools.UNKNOWN : tools;
        comings = comings == null ? Comings.NONE : comings;
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom,
                       List<Group> groups, List<String> shells, Map<String, Standing> standings,
                       List<Account> services, Map<String, Activity> activity, boolean activityRead, Tools tools) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes, asRoot,
                signInsFrom, groups, shells, standings, services, activity, activityRead, tools, Comings.NONE);
    }

    /** The day it is for the end of an account: Linux counts those in UTC, wherever the server is. */
    public LocalDate expiryDay() {
        return LocalDate.ofInstant(now, ZoneOffset.UTC);
    }

    /** The last whole day, on the clock of the server, that an account gets in when it ends on that one. */
    public LocalDate lastDay(LocalDate end) {
        return LocalDate.ofInstant(end.atStartOfDay(ZoneOffset.UTC).toInstant(), offset).minusDays(1);
    }

    /** The same accounts, with who is there. */
    public UsersReport with(Comings there) {
        return new UsersReport(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes,
                asRoot, signInsFrom, groups, shells, standings, services, activity, activityRead, tools, there);
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom,
                       List<Group> groups, List<String> shells, Map<String, Standing> standings) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes, asRoot,
                signInsFrom, groups, shells, standings, List.of(), Map.of(), false, Tools.UNKNOWN);
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom,
                       List<Group> groups, List<String> shells) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes, asRoot,
                signInsFrom, groups, shells, Map.of());
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes, asRoot,
                signInsFrom, List.of(), List.of());
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes,
                false, "");
    }

    /** What root read of this account's expiry and sudo; unknown when it was not read. */
    public Standing standing(String name) {
        return standings.getOrDefault(name, Standing.UNKNOWN);
    }

    /** What runs as this account; nothing when nothing does or it was not read. */
    public Activity activity(String name) {
        return activity.getOrDefault(name, Activity.NONE);
    }

    /** True when what runs as this account was read: always for the account itself, for others unless hidden. */
    public boolean activityKnown(Account account) {
        return activityRead || account.name().equals(login);
    }

    /** The people's accounts, then the services. */
    public List<Account> everyone() {
        List<Account> all = new ArrayList<>(accounts);
        all.addAll(services);
        return all;
    }

    /** True for an account the system or one of its programs runs as. */
    public boolean service(Account account) {
        return services.stream().anyMatch(other -> other.name().equals(account.name()));
    }

    /** True when this group is the account's primary group: it is in it without being listed. */
    public boolean primary(Account account, Group group) {
        return account.gid() >= 0 && account.gid() == group.gid();
    }

    /** The accounts whose primary group this is. */
    public List<Account> primaryMembers(Group group) {
        return everyone().stream().filter(account -> primary(account, group)).toList();
    }

    /** What the group is for, among this server's accounts. */
    public Group.Kind kindOf(Group group) {
        return group.kind(everyone());
    }

    /**
     * True when the account is in the group now but none of its running processes holds it: its open sessions get
     * it when they sign in again.
     */
    public boolean waitsForSignIn(Account account, Group group) {
        Activity running = activity(account.name());
        return activityKnown(account) && running.running() && group.members().contains(account.name())
                && !running.liveGids().contains(group.gid());
    }

    /** True when the account left the group but a process of it still holds it: it keeps that power until it ends. */
    public boolean keepsAfterLeaving(Account account, Group group) {
        Activity running = activity(account.name());
        return activityKnown(account) && !group.members().contains(account.name()) && !primary(account, group)
                && running.liveGids().contains(group.gid());
    }

    /** The group of this name, or null. */
    public Group group(String name) {
        return groups.stream().filter(group -> group.name().equals(name)).findFirst().orElse(null);
    }

    /** The account of this name, a person's or a service's, or null. */
    public Account account(String name) {
        for (Account account : accounts) {
            if (account.name().equals(name)) {
                return account;
            }
        }
        for (Account account : services) {
            if (account.name().equals(name)) {
                return account;
            }
        }
        return null;
    }

    /** The accounts that sign in and hold no key: a password is their only way in. */
    public List<Account> withoutKeys() {
        return accounts.stream().filter(account -> account.canSignIn() && account.keysReadable()
                && account.keys().isEmpty()).toList();
    }

    /**
     * The services that a person could sign in as: a shell that opens a session, and a password or a key to open
     * it with. A service is meant to be run, not signed in to.
     */
    public List<Account> openServices() {
        return services.stream().filter(account -> account.canSignIn()
                && (account.password() == Account.Password.SET || account.password() == Account.Password.EMPTY
                || account.keysReadable() && !account.keys().isEmpty())).toList();
    }
}
