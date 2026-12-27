package com.kubo.secrets;

import com.kubo.files.ShellQuote;

import java.util.List;
import java.util.regex.Pattern;

/** What is sent to the server about a key or a token. None of it holds a secret: a passphrase comes on standard input. */
public final class SecretsCommands {

    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]{0,63}");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9]([A-Za-z0-9.-]{0,251}[A-Za-z0-9])?");
    private static final Pattern ACCOUNT = Pattern.compile("[A-Za-z_][A-Za-z0-9_.-]{0,31}");
    private static final Pattern MODE = Pattern.compile("[0-7]{3,4}");

    /** The name that is there already. */
    static final int TAKEN = 17;
    /** The repository no longer answered without the token in its address: everything was put back. */
    static final int PUT_BACK = 12;
    /** No address of the repository holds a token. */
    static final int NOTHING = 13;

    /** Where a key goes: "git@github.com:22", its account and its port when they are not the usual ones. */
    public record Place(String user, String host, int port) {

        /** Null when these words are no address. */
        public static Place read(String words) {
            String rest = words == null ? "" : words.strip();
            int at = rest.indexOf('@');
            String user = at < 0 ? "" : rest.substring(0, at);
            rest = at < 0 ? rest : rest.substring(at + 1);
            int port = 0;
            int colon = rest.indexOf(':');
            if (colon >= 0) {
                String number = rest.substring(colon + 1);
                if (!number.matches("[0-9]{1,5}") || Integer.parseInt(number) < 1 || Integer.parseInt(number) > 65535) {
                    return null;
                }
                port = Integer.parseInt(number);
                rest = rest.substring(0, colon);
            }
            if (!HOST.matcher(rest).matches() || at == 0 || !user.isEmpty() && !ACCOUNT.matcher(user).matches()) {
                return null;
            }
            boolean git = rest.equals("github.com") || rest.equals("gitlab.com");
            return new Place(user.isEmpty() && git ? "git" : user, rest, port);
        }
    }

    private SecretsCommands() {
    }

    /** Whether a file of ~/.ssh may be called that. */
    public static boolean named(String name) {
        return name != null && NAME.matcher(name).matches() && !name.endsWith(".pub")
                && !List.of("config", "known_hosts", "authorized_keys", "environment", "rc")
                .contains(name);
    }

    /** Leaves files to their owner alone: read and write for them, nothing for anyone else. */
    static String restrict(List<String> paths) {
        return "chmod go-rwx -- " + String.join(" ", paths.stream().map(ShellQuote::quote).toList());
    }

    /** Gives a file the rights it had. */
    static String restore(String path, String mode) {
        if (!MODE.matcher(mode).matches()) {
            throw new IllegalArgumentException("Not a mode: " + mode);
        }
        return "chmod " + mode + " -- " + ShellQuote.quote(path);
    }

    /** The half of a key that may be given to anyone: beside it, or drawn from it when nothing locks it. */
    static String publicHalf(String path) {
        String file = ShellQuote.quote(path);
        return "f=" + file + "; if [ -r \"$f.pub\" ]; then cat -- \"$f.pub\"; else ssh-keygen -y -P '' -f \"$f\" </dev/null; fi";
    }

    /**
     * Knocks at a place with this key and no other, asks for nothing and leaves.
     *
     * @param to a name of the account's ssh config, or user@host
     */
    static String attempt(String path, String to) {
        if (to.startsWith("-") || !to.matches("[A-Za-z0-9_.@-]+")) {
            throw new IllegalArgumentException("Not a place: " + to);
        }
        return "ssh -T -i " + ShellQuote.quote(path) + " -o IdentitiesOnly=yes -o BatchMode=yes -o ConnectTimeout=8 -o StrictHostKeyChecking=yes "
                + to + " exit </dev/null";
    }

    /**
     * A new ed25519 key in ~/.ssh of whoever runs it, and in its ssh config where it goes. Prints ROUTE and PUB.
     *
     * @param locked whether a passphrase comes on standard input
     * @param to     null when it goes nowhere yet
     */
    static String make(String name, String comment, boolean locked, Place to) {
        if (!named(name)) {
            throw new IllegalArgumentException("Not a file name: " + name);
        }
        StringBuilder all = new StringBuilder("umask 077; mkdir -p \"$HOME/.ssh\" && chmod 700 \"$HOME/.ssh\" || exit 1; f=\"$HOME/.ssh/" + name
                + "\"; "
                + "if [ -e \"$f\" ] || [ -e \"$f.pub\" ]; then exit " + TAKEN + "; fi; ");
        String made = "ssh-keygen -q -t ed25519 -C " + ShellQuote.quote(comment.replaceAll("\\p{Cntrl}", " ").strip()) + " -f \"$f\"";
        all.append(locked ? asked(made) : made + " -N '' </dev/null").append(" || exit 1; chmod 644 \"$f.pub\"; ");
        if (to != null) {
            String block = "\nHost " + to.host() + "\n" + (to.user().isEmpty() ? "" : "    User " + to.user() + "\n")
                    + (to.port() == 0 ? "" : "    Port " + to.port() + "\n") + "    IdentityFile ~/.ssh/" + name + "\n    IdentitiesOnly yes\n";
            all.append("c=\"$HOME/.ssh/config\"; if [ -f \"$c\" ] && awk -v h=").append(ShellQuote.quote(to.host()))
                    .append(" 'tolower($1)==\"host\"{for(i=2;i<=NF;i++) if($i==h) found=1} END{exit !found}' \"$c\"; then printf 'ROUTE\\tthere\\n'; ")
                    .append("else printf '%s' ").append(ShellQuote.quote(block))
                    .append(" >> \"$c\" && chmod 600 \"$c\" && printf 'ROUTE\\twritten\\n'; fi; ");
            if (to.host().equals("github.com")) {
                all.append(com.kubo.github.GitCommands.knownGitHub()).append("; ");
            }
        }
        return all.append("printf 'PUB\\t'; cat \"$f.pub\"").toString();
    }

    /** Locks a key that nothing locks: the passphrase comes on standard input. */
    static String lock(String path) {
        return "umask 077; f=" + ShellQuote.quote(path) + "; " + asked("ssh-keygen -q -p -P '' -f \"$f\"");
    }

    /**
     * Lets ssh-keygen read a passphrase that comes on standard input. It only asks a terminal or a program for it, so the program is
     * made for that one time, in a folder nobody else reads.
     */
    private static String asked(String keygen) {
        return "{ d=\"$(mktemp -d \"$HOME/.ssh/.kubo.XXXXXX\")\" || exit 1; trap 'rm -rf \"$d\"' EXIT; cat > \"$d/p\"; "
                + "printf '#!/bin/sh\\ncat \"%s\"\\n' \"$d/p\" > \"$d/ask\"; chmod 700 \"$d/ask\"; "
                + "DISPLAY=\"${DISPLAY:-:0}\" SSH_ASKPASS=\"$d/ask\" SSH_ASKPASS_REQUIRE=force " + keygen + " </dev/null; }";
    }

    /**
     * Takes the token out of the addresses of a repository and gives it to git's own store, a file its owner alone reads. The
     * repository is asked before and after: when it answered and no longer does, everything is put back.
     */
    static String moveToken(String repository) {
        return "cd -- " + ShellQuote.quote(repository) + " || exit 1; umask 077; c=.git/config; s=\"$HOME/.git-credentials\"; moved=0; "
                + "answers() { GIT_TERMINAL_PROMPT=0 timeout 12 git ls-remote -q \"$1\" HEAD >/dev/null 2>&1; }; "
                + "for k in $(git config -f \"$c\" --name-only --get-regexp '^remote\\..*\\.url$'); do "
                + "u=\"$(git config -f \"$c\" --get \"$k\")\"; r=\"${k#remote.}\"; r=\"${r%.url}\"; "
                + "case \"$u\" in http://*@*|https://*@*) ;; *) continue ;; esac; "
                + "p=\"${u%%://*}\"; a=\"${u#*://}\"; w=\"${a%%@*}\"; a=\"${a#*@}\"; h=\"${a%%/*}\"; "
                + "case \"$w\" in "
                + "ghp_*|github_pat_*|gho_*|ghu_*|ghs_*) w=\"x-access-token:${w%%:*}\" ;; glpat-*) w=\"oauth2:${w%%:*}\" ;; ?*:?*) ;; *) continue ;; esac; "
                + "before=1; answers \"$r\" && before=0; "
                + "l=\"$p://$w@$(printf '%s' \"$h\" | sed 's/:/%3a/g')\"; new=1; grep -qxF -- \"$l\" \"$s\" 2>/dev/null && new=0; "
                + "[ $new = 0 ] || printf '%s\\n' \"$l\" >> \"$s\"; chmod 600 \"$s\"; "
                + "helped=0; git config --global --get-all credential.helper 2>/dev/null | grep -qx store || { git config --global --add credential.helper store; helped=1; }; "
                + "git config -f \"$c\" \"$k\" \"$p://${w%%:*}@$a\" || exit 1; moved=1; "
                + "if [ $before = 0 ] && ! answers \"$r\"; then git config -f \"$c\" \"$k\" \"$u\"; "
                + "[ $new = 0 ] || { grep -vxF -- \"$l\" \"$s\" > \"$s.kubo\"; cat \"$s.kubo\" > \"$s\"; rm -f \"$s.kubo\"; }; "
                + "[ $helped = 0 ] || git config --global --unset-all credential.helper '^store$'; exit " + PUT_BACK + "; fi; "
                + "done; [ $moved = 1 ] || exit " + NOTHING;
    }
}
