package com.kubo.github;

import static com.kubo.i18n.Words.t;

import java.util.Locale;

/** What git and GitHub answer when they refuse, in words that say what to do about it. */
public final class GitWords {

    private GitWords() {
    }

    /** GitHub did not take the account or the key it was asked with. */
    public static boolean unknown(String why) {
        String text = why == null ? "" : why;
        return text.contains("read only") || text.contains("read-only") || text.contains("Permission denied (publickey)")
                || text.contains("Could not read from remote") || text.contains("could not read Username") || text.contains("Authentication failed")
                || text.contains("Repository not found") || text.contains("denied to");
    }

    /** @param owner whose repository it is, or null */
    public static String explain(String why, String owner) {
        String text = why == null ? "" : why;
        if (text.startsWith(GitCommands.BOTH)) {
            return t("the same lines changed on both sides, nothing was joined: {0}", text.substring(GitCommands.BOTH.length()));
        }
        if (text.contains("Not possible to fast-forward") || text.contains("diverge")) {
            return t("both sides moved");
        }
        if (text.contains("would be overwritten") || text.contains("commit your changes or stash")) {
            return t("changes here in the way: set them aside, pull, take them back");
        }
        if (text.contains("no tracking information") || text.contains("There is no tracking")) {
            return t("follows nothing");
        }
        if (text.contains("read only") || text.contains("read-only")) {
            return t("its key may only read");
        }
        if (text.contains("Permission denied (publickey)") || text.contains("Could not read from remote")
                || text.contains("could not read Username") || text.contains("Authentication failed")
                || text.contains("Repository not found") || text.contains("denied to")) {
            return t("github does not know who asks");
        }
        if (text.contains("[rejected]") || text.contains("failed to push some refs")) {
            return t("github has commits that are not here: pull first");
        }
        if (text.contains("without `workflow` scope") || text.contains("without workflow scope")) {
            return t("github does not let this account change its workflows");
        }
        if (text.contains("partial commit during a merge")) {
            return t("a merge is not over: every file goes in");
        }
        if (text.contains("dubious ownership")) {
            return t("belongs to {0}: turn root on", owner == null || owner.isEmpty() ? t("another account") : owner);
        }
        if (text.contains("Permission denied") || text.contains("unable to create") || text.contains("insufficient "
                + "permission")) {
            return t("not writable: turn root on");
        }
        if (text.contains("runuser")) {
            return t("no runuser on this server");
        }
        return lower(text);
    }

    private static String lower(String text) {
        return text.isEmpty() || text.length() > 1 && Character.isUpperCase(text.charAt(1)) ? text : text.substring(0, 1).toLowerCase(Locale.ROOT)
                + text.substring(1);
    }
}
