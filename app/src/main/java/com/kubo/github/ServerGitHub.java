package com.kubo.github;

import java.time.Duration;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The GitHub account a server is signed in with, kept there by gh.
 *
 * <p>Signing in goes through GitHub's own page: the server asks for a short code, somebody types it on github.com with their own
 * browser, and GitHub hands the server a token. No password and no token ever goes through Kubo.
 */
public final class ServerGitHub {

    /** GitHub forgets a code nobody typed after fifteen minutes. */
    static final Duration PATIENCE = Duration.ofMinutes(15);

    private static final String GH = "GH_PROMPT_DISABLED=1 GH_PAGER=cat NO_COLOR=1 gh ";
    private static final Pattern LOGIN = Pattern.compile("(Logged in|Failed to log in|Timeout trying to log in) to github\\.com "
            + "(?:account|as) ([A-Za-z0-9][A-Za-z0-9-]*)");
    private static final Pattern CODE = Pattern.compile("\\b([A-Z0-9]{4}-[A-Z0-9]{4})\\b");

    /** Where the code is typed. */
    public static final String PAGE = "https://github.com/login/device";

    static final String STATE = "if ! command -v gh >/dev/null 2>&1; then echo '@@none'; else " + GH
            + "auth status --hostname github.com 2>&1; echo '@@helper'; git config --global --get-all "
            + "credential.https://github.com.helper 2>/dev/null; fi; true";

    /** An older gh does not know the protocol can be told: it only asks for it in a terminal. */
    static final String SIGN_IN = "p=''; gh auth login --help 2>&1 | grep -q -- --git-protocol && p='--git-protocol https'; timeout "
            + PATIENCE.toSeconds() + " env " + GH + "auth login --hostname github.com --web $p </dev/null 2>&1 && " + GH
            + "auth setup-git --hostname github.com 2>&1";

    /** The brackets keep it from finding itself. */
    static final String FORGET = "pkill -u \"$(id -u)\" -f '[g]h auth login --hostname github.com --web'; true";

    static final String SIGN_OUT = GH + "auth logout --hostname github.com </dev/null 2>&1";

    /**
     * What is known of it.
     *
     * @param installed whether gh is there
     * @param login     who it is signed in as, empty when nobody
     * @param expired   somebody was signed in, and GitHub no longer takes it
     * @param git       whether git itself goes through it
     */
    public record State(boolean installed, String login, boolean expired, boolean git) {

        public boolean in() {
            return !login.isEmpty() && !expired;
        }
    }

    private ServerGitHub() {
    }

    static State parse(String output) {
        if (output == null || output.contains("@@none")) {
            return new State(false, "", false, false);
        }
        int cut = output.indexOf("@@helper");
        String status = cut < 0 ? output : output.substring(0, cut);
        // Several accounts may be kept: git goes through the active one.
        String login = "";
        boolean expired = status.contains("authentication failed");
        Matcher each = LOGIN.matcher(status);
        for (boolean more = each.find(); more; ) {
            boolean failed = each.group(1).startsWith("Failed");
            String name = each.group(2);
            int from = each.end();
            more = each.find();
            boolean active = status.substring(from, more ? each.start() : status.length()).contains("Active account: true");
            if (login.isEmpty() || active) {
                login = name;
                expired = failed;
            }
        }
        return new State(true, login, expired, cut >= 0 && output.substring(cut).contains("gh auth git-credential"));
    }

    /** The code in what gh prints: {@code ! First copy your one-time code: 1A2B-3C4D}. */
    static Optional<String> code(String line) {
        if (line == null || !line.contains("one-time code")) {
            return Optional.empty();
        }
        Matcher code = CODE.matcher(line);
        return code.find() ? Optional.of(code.group(1)) : Optional.empty();
    }
}
