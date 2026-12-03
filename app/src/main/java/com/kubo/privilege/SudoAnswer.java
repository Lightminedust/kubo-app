package com.kubo.privilege;

import com.kubo.command.CommandEntry;

import java.util.Locale;

/**
 * What sudo answered to a password: taken, a wrong password, an account sudo will not serve whatever the password, or
 * no answer at all because the server did not reply. The four are told apart, since what to do next differs: type
 * it again, stop asking, or look at the connection.
 */
public enum SudoAnswer {

    ACCEPTED,
    WRONG_PASSWORD,
    /** The password was right, and sudo still refuses this account: it is not in the sudoers. */
    NOT_ALLOWED,
    /** The command never came back: the connection, not the account. */
    NO_ANSWER,
    /** Something else sudo said, such as an account locked or expired: its own words are shown. */
    OTHER;

    /** Reads what the check returned; sudo is asked in the C locale, so its words are English. */
    public static SudoAnswer of(CommandEntry entry) {
        if (entry == null || !entry.ran()) {
            return NO_ANSWER;
        }
        if (entry.success()) {
            return ACCEPTED;
        }
        String said = (entry.error() + "\n" + entry.output()).toLowerCase(Locale.ROOT);
        if (said.contains("not in the sudoers") || said.contains("is not allowed to")
                || said.contains("may not run sudo")) {
            return NOT_ALLOWED;
        }
        if (said.contains("incorrect password") || said.contains("try again") || said.contains("no password was provided")
                || said.contains("authentication failure") || said.contains("password is required")) {
            return WRONG_PASSWORD;
        }
        return OTHER;
    }

    /** The first line sudo printed, for {@link #OTHER}. */
    public static String said(CommandEntry entry) {
        String text = entry == null ? "" : entry.error().isBlank() ? entry.output() : entry.error();
        return text.strip().lines().map(String::strip).filter(line -> !line.isEmpty()).findFirst().orElse("")
                .replaceFirst("^sudo:\\s*", "");
    }
}
