package com.kubo.model.users;

import static com.kubo.i18n.Words.t;

/**
 * The changes that would shut the person using Kubo out of their own server, refused rather than confirmed.
 *
 * <p>A server reached only over SSH has no second door. Taking away the key this session signed in with, the
 * password it signs in with, or the sudo it becomes root with, leaves the server running and nobody able to
 * reach it. Being sure is not the problem there; a mis-click is. Each refusal says why, and where to do it from
 * instead when it really is meant.
 */
public final class Lockout {

    private Lockout() {
    }

    /** Why this key may not be removed, or null. */
    public static String removingKey(UsersReport report, Account account, AuthorizedKey key) {
        if (account.name().equals(report.login()) && key.fingerprint().equals(report.sessionKey())) {
            return t("This session signed in with this key.");
        }
        return null;
    }

    /** Why this key may not be held to less, or null: a mistake in it would leave Kubo outside. */
    public static String limitingKey(UsersReport report, Account account, AuthorizedKey key) {
        return removingKey(report, account, key);
    }

    /** Why this session may not be ended, or null. */
    public static String ending(Session session) {
        return session.kubo() ? t("Kubo reads the server through this session.") : session.console()
                ? t("Somebody is at the machine itself.") : null;
    }

    /** Why password sign ins may not be turned off, or null. */
    public static String passwordsOff(UsersReport report) {
        if (report.sessionKey() == null) {
            return t("This session signed in with a password: connect with a key first.");
        }
        Account own = report.account(report.login());
        if (own == null || !own.holds(report.sessionKey())) {
            return t("This session's key is not in the authorized keys of {0}.", report.login());
        }
        return null;
    }

    /** Why root's sign in may not be turned off, or null. */
    public static String rootLoginOff(UsersReport report) {
        if (report.login().equals("root")) {
            return t("This session is root.");
        }
        return null;
    }

    /** Why this account's password may not be locked, or null. */
    public static String locking(UsersReport report, Account account) {
        if (account.name().equals(report.login())) {
            return t("Kubo is signed in as this account.");
        }
        return null;
    }

    /** Why this account may not be renamed, or null. */
    public static String renaming(UsersReport report, Account account) {
        if (account.root()) {
            return t("root keeps its name.");
        }
        if (account.name().equals(report.login())) {
            return t("Kubo is signed in as this account.");
        }
        return null;
    }

    /** Why this account may not be deleted, or null. */
    public static String deleting(UsersReport report, Account account) {
        if (account.root()) {
            return t("root cannot be deleted.");
        }
        if (account.name().equals(report.login())) {
            return t("Kubo is signed in as this account.");
        }
        if (account.uid() < 1000) {
            return t("A system account.");
        }
        return null;
    }

    /**
     * Why this account may not be given this end, or null. Root never expires: an expired root is a server
     * nobody administers. The account Kubo signs in as may get an end, but not one that has come already.
     */
    public static String expiring(UsersReport report, Account account, java.time.LocalDate day) {
        if (day == null) {
            return null;
        }
        if (account.root()) {
            return t("root does not expire.");
        }
        if (account.name().equals(report.login())
                && !day.isAfter(report.expiryDay())) {
            return t("Kubo is signed in as this account.");
        }
        return null;
    }

    /** Why this account may not be suspended, or null: root, and the account Kubo is signed in as, never. */
    public static String suspending(UsersReport report, Account account) {
        if (account.root()) {
            return t("root is never suspended.");
        }
        if (account.name().equals(report.login())) {
            return t("Kubo is signed in as this account.");
        }
        return null;
    }

    /** Why everything that runs as this account may not be ended, or null. */
    public static String endingAll(UsersReport report, Account account) {
        if (account.root()) {
            return t("root runs the server.");
        }
        if (account.name().equals(report.login())) {
            return t("Kubo is signed in as this account.");
        }
        return null;
    }

    /**
     * Why this process may not be ended, or null. Root's are the server's own, and an SSH session of the account Kubo
     * is signed in as may be this very one.
     */
    public static String endingProcess(UsersReport report, Account account, Running.Process process) {
        if (account.root()) {
            return t("root runs the server.");
        }
        if (account.name().equals(report.login()) && process.session()) {
            return t("This may be Kubo's own session.");
        }
        return null;
    }

    /** Why this account's sudo rule may not be written, or null. */
    public static String writingSudo(UsersReport report, Account account) {
        if (account.root()) {
            return t("root does not need sudo.");
        }
        return null;
    }

    /** Why this account may not be given this shell, or null. */
    public static String shell(UsersReport report, Account account, String shell) {
        String base = shell.substring(shell.lastIndexOf('/') + 1);
        if (account.name().equals(report.login()) && (base.equals("nologin") || base.equals("false"))) {
            return t("Kubo is signed in as this account.");
        }
        return null;
    }

    /** Why this account may not leave this group, or null. */
    public static String leaving(UsersReport report, Account account, String group) {
        if (group.equals(report.sudoGroup())) {
            return removingSudo(report, account);
        }
        return null;
    }

    /** Why this account may not lose sudo, or null. */
    public static String removingSudo(UsersReport report, Account account) {
        if (account.name().equals(report.login())) {
            return t("Kubo is signed in as this account.");
        }
        if (account.root()) {
            return t("root does not need sudo.");
        }
        return null;
    }
}
