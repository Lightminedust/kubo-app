package com.kubo.model.users;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/**
 * Everything one reading of the accounts says: who can sign in and how, who did, and who tried.
 *
 * @param login       the account this session signed in as
 * @param sessionKey  the fingerprint of the key this session signed in with, or null for a password
 * @param sudoGroup   the group that gives sudo here: sudo, wheel or admin, or empty when none exists
 * @param failuresRead false when the failed attempts could not be read
 * @param asRoot       true when it was read as root: what stayed closed then is not there at all
 * @param signInsFrom  where the sign ins come from, in a few words: "sshd's log", "last", or empty for nowhere
 */
public record UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                          SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                          String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom,
                          List<Group> groups, List<String> shells) {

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
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes, boolean asRoot, String signInsFrom) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes, asRoot,
                signInsFrom, List.of(), List.of());
    }

    /** The groups an account is in, by name, its primary group aside. */
    public List<String> groupsOf(Account account) {
        return groups.stream().filter(group -> group.members().contains(account.name())).map(Group::name).toList();
    }

    /** The group of this name, or null. */
    public Group group(String name) {
        return groups.stream().filter(group -> group.name().equals(name)).findFirst().orElse(null);
    }

    public UsersReport(Instant now, ZoneOffset offset, String login, String sessionKey, List<Account> accounts,
                       SshdSettings sshd, List<Login> logins, List<Login> failures, boolean failuresRead,
                       String sudoGroup, List<String> notes) {
        this(now, offset, login, sessionKey, accounts, sshd, logins, failures, failuresRead, sudoGroup, notes,
                false, "");
    }

    public Account account(String name) {
        for (Account account : accounts) {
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

    /** Failed attempts since this instant. */
    public long failuresSince(Instant since) {
        return failures.stream().filter(login -> !login.at().isBefore(since)).count();
    }
}
