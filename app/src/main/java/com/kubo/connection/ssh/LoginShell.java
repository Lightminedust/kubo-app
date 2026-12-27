package com.kubo.connection.ssh;

import com.kubo.files.ShellQuote;

import java.nio.charset.StandardCharsets;
import java.util.Base64;

/**
 * The shell of an account, which the server gives every command to. Kubo writes its commands for sh, and an account may
 * have one that reads them otherwise: zsh stops at a pattern that matches nothing and keeps a list in one piece, fish and
 * csh have a language of their own. Those are only asked to hand the command to sh. What somebody types is left to the
 * shell they chose.
 */
enum LoginShell {

    /** sh itself, and those that read what is written for it: bash, dash, ash, ksh. */
    SH,
    ZSH,
    FISH,
    /** csh and tcsh. */
    CSH;

    /** Each answers in its own way: with its name, with its version, or by refusing a name it does not know. */
    static final String QUESTION = "echo \"$0 $FISH_VERSION\"";

    static LoginShell of(String output, String error) {
        if (error.contains("Undefined variable")) {
            return CSH;
        }
        // An account's own start file may have said something before.
        String said = output.stripTrailing().lines().reduce((before, last) -> last).orElse("");
        if (error.contains("fish:") || said.matches(" \\d+\\.\\d+.*")) {
            return FISH;
        }
        return said.strip().endsWith("zsh") ? ZSH : SH;
    }

    /** What to send for a command written for sh. */
    String hand(String command) {
        return switch (this) {
            case SH -> command;
            case ZSH -> "exec /bin/sh -c " + ShellQuote.quote(command);
            // Between single quotes, a backslash still counts for fish before a quote or before another one.
            case FISH -> "exec /bin/sh -c '" + command.replace("\\", "\\\\").replace("'", "\\'") + "'";
            // Nothing is left in it that csh would read: no quote, no line break, no exclamation mark.
            case CSH -> "exec /bin/sh -c 'eval \"$(echo " + Base64.getEncoder().encodeToString(command.getBytes(
                    StandardCharsets.UTF_8)) + " | base64 -d)\"'";
        };
    }
}
