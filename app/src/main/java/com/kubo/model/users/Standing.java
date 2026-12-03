package com.kubo.model.users;

import java.time.LocalDate;
import java.util.List;

/**
 * What only root can read about an account: when it stops working, and what sudo lets it do.
 *
 * @param expires      the day the account stops signing in, null when it never does or it was not read
 * @param expiry       what is known of that day
 * @param sudo         how sudo treats the account
 * @param freeCommands the commands sudo runs for it without a password, when only some are; "ALL" for all
 * @param freeIn       the sudoers files that hold a rule without a password for it, or for a group it is in
 * @param own          the rule Kubo wrote for it in its own sudoers file, or {@link SudoFile#NONE}
 * @param asksAll      true when sudo also makes it root with its password, beside the commands it runs freely
 */
public record Standing(Expiry expiry, LocalDate expires, Sudo sudo, List<String> freeCommands, List<String> freeIn,
                       SudoFile own, boolean asksAll) {

    /** Whether the account expires. */
    public enum Expiry {
        /** It never expires. */
        NEVER,
        /** It expires on a day still to come. */
        ON,
        /** That day has passed: it cannot sign in any more, whatever its keys. */
        EXPIRED,
        /**
         * Its end is set to the second day of 1970, the way usermod(8) says to shut an account entirely: Kubo's
         * suspension. Nothing gets in, keys included, until the end is taken away.
         */
        SUSPENDED,
        /** Reading it needs root. */
        UNKNOWN
    }

    /** What sudo does for the account. */
    public enum Sudo {
        /** Sudo lets it run nothing. */
        NONE,
        /** Sudo lets it become root, and asks its password first. */
        ASKS,
        /** Sudo runs some commands for it without asking anything. */
        FREE_SOME,
        /** Sudo makes it root without asking anything: its key alone is root. */
        FREE_ALL,
        /** Reading it needs root, or sudo is not there. */
        UNKNOWN
    }

    public static final Standing UNKNOWN = new Standing(Expiry.UNKNOWN, null, Sudo.UNKNOWN, List.of());

    /** The day number in shadow that suspends an account: the second of January 1970. */
    public static final long SUSPENDED_DAY = 1;

    public Standing {
        expiry = expiry == null ? Expiry.UNKNOWN : expiry;
        sudo = sudo == null ? Sudo.UNKNOWN : sudo;
        freeCommands = freeCommands == null ? List.of() : List.copyOf(freeCommands);
        freeIn = freeIn == null ? List.of() : List.copyOf(freeIn);
        own = own == null ? SudoFile.NONE : own;
    }

    public Standing(Expiry expiry, LocalDate expires, Sudo sudo, List<String> freeCommands) {
        this(expiry, expires, sudo, freeCommands, List.of(), SudoFile.NONE, sudo == Sudo.ASKS);
    }

    public Standing withExpiry(Expiry expiry, LocalDate expires) {
        return new Standing(expiry, expires, sudo, freeCommands, freeIn, own, asksAll);
    }

    public Standing withSudo(Sudo sudo, List<String> freeCommands, boolean asksAll) {
        return new Standing(expiry, expires, sudo, freeCommands, freeIn, own, asksAll);
    }

    public Standing withSudo(Sudo sudo, List<String> freeCommands) {
        return withSudo(sudo, freeCommands, sudo == Sudo.ASKS);
    }

    public Standing withSources(List<String> freeIn, SudoFile own) {
        return new Standing(expiry, expires, sudo, freeCommands, freeIn, own, asksAll);
    }

    /** True when sudo runs anything at all for it without its password. */
    public boolean sudoWithoutPassword() {
        return sudo == Sudo.FREE_ALL || sudo == Sudo.FREE_SOME;
    }

    /** True when nothing lets it sign in because of its end: passed, or Kubo's suspension. */
    public boolean ended() {
        return expiry == Expiry.EXPIRED || expiry == Expiry.SUSPENDED;
    }
}
