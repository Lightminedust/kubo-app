package com.kubo.model.users;

/**
 * The changes that would shut the person using Kubo out of their own server, refused rather than confirmed.
 *
 * <p>A server reached only over SSH has no second door. Taking away the key this session signed in with, the
 * password it signs in with, or the sudo it becomes root with, leaves the server running and nobody able to
 * reach it. Being sure is not the problem there; a mis-click is. Each refusal says why, and where to do it from
 * instead when it really is meant.
 */
public final class Lockout {

    private static final String ELSEWHERE = " If you really mean to, do it from another session that does not "
            + "depend on it, or from the provider's console.";

    private Lockout() {
    }

    /** Why this key may not be removed, or null. */
    public static String removingKey(UsersReport report, Account account, AuthorizedKey key) {
        if (account.name().equals(report.login()) && key.fingerprint().equals(report.sessionKey())) {
            return "This is the key this session signed in with. Without it, the next connection is refused."
                    + ELSEWHERE;
        }
        return null;
    }

    /** Why password sign ins may not be turned off, or null. */
    public static String passwordsOff(UsersReport report) {
        if (report.sessionKey() == null) {
            return "This session signed in with a password. Turned off, the next connection would be refused. "
                    + "Add a key to " + report.login() + " and connect with it first.";
        }
        Account own = report.account(report.login());
        if (own == null || !own.holds(report.sessionKey())) {
            return "The key this session uses is not in the authorized keys of " + report.login()
                    + " as kubo read them, so kubo cannot tell it would still get in." + ELSEWHERE;
        }
        return null;
    }

    /** Why root's sign in may not be turned off, or null. */
    public static String rootLoginOff(UsersReport report) {
        if (report.login().equals("root")) {
            return "This session is root. Turned off, the next connection as root would be refused." + ELSEWHERE;
        }
        return null;
    }

    /** Why this account's password may not be locked, or null. */
    public static String locking(UsersReport report, Account account) {
        if (account.name().equals(report.login())) {
            return "This is the account kubo is signed in as. Its password is what sudo asks for, and maybe what "
                    + "it signs in with." + ELSEWHERE;
        }
        return null;
    }

    /** Why this account may not be renamed, or null. */
    public static String renaming(UsersReport report, Account account) {
        if (account.root()) {
            return "root keeps its name: everything on the server expects it.";
        }
        if (account.name().equals(report.login())) {
            return "This is the account kubo is signed in as: renamed, the next connection under its old name is "
                    + "refused, and the session running now goes with it." + ELSEWHERE;
        }
        return null;
    }

    /** Why this account may not be deleted, or null. */
    public static String deleting(UsersReport report, Account account) {
        if (account.root()) {
            return "root cannot be deleted.";
        }
        if (account.name().equals(report.login())) {
            return "This is the account kubo is signed in as." + ELSEWHERE;
        }
        if (account.uid() < 1000) {
            return "This account belongs to the system: something installed relies on it.";
        }
        return null;
    }

    /** Why this account may not be given this shell, or null. */
    public static String shell(UsersReport report, Account account, String shell) {
        String base = shell.substring(shell.lastIndexOf('/') + 1);
        if (account.name().equals(report.login()) && (base.equals("nologin") || base.equals("false"))) {
            return "This is the account kubo is signed in as: with no shell, no connection as it works any more."
                    + ELSEWHERE;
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
            return "This is the account kubo is signed in as: without sudo, nothing here could become root again."
                    + ELSEWHERE;
        }
        if (account.root()) {
            return "root does not need sudo.";
        }
        return null;
    }
}
