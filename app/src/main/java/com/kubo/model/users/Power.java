package com.kubo.model.users;

import com.kubo.model.users.Reach.Pass;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.Reach.Verdict;

/** What an account can do to the server once it is in, the most first. */
public enum Power {
    /** All there is, one way or another: root itself, sudo, a group as strong as root, a command that opens a root shell. */
    ROOT,
    /** Some commands as root. */
    SOME,
    /** What its own folder and its groups hold. */
    OWN,
    /** Only root can tell. */
    UNREAD,
    /** Nothing: nobody gets in as it. */
    SHUT;

    public static Power of(UsersReport report, Account account) {
        return of(account, Reach.of(report, account));
    }

    public static Power of(Account account, Reach reach) {
        if (account.root()) {
            return ROOT;
        }
        if (reach.verdict() == Verdict.NO_ENTRY) {
            return SHUT;
        }
        // Its keys open what they are held to, and nothing of what the account may do.
        if (reach.verdict() == Verdict.HELD || reach.verdict() == Verdict.TUNNELS_ONLY) {
            return OWN;
        }
        if (reach.ups().stream().anyMatch(up -> Reach.givesRoot(up) || up.kind() == UpKind.SUDO && up.pass() == Pass.PASSWORD)) {
            return ROOT;
        }
        if (reach.ups().stream().anyMatch(up -> up.kind() == UpKind.COMMAND && up.pass() == Pass.FREE)) {
            return SOME;
        }
        return reach.ups().stream().anyMatch(up -> up.kind() == UpKind.SUDO && up.pass() == Pass.UNKNOWN) ? UNREAD : OWN;
    }
}
