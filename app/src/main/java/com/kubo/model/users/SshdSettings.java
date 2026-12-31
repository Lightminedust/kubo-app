package com.kubo.model.users;

import java.util.Locale;
import java.util.Map;

/**
 * What the SSH server does, as {@code sshd -T} prints its settings once every file is read.
 *
 * @param readable       false when {@code sshd -T} gave nothing: it needs root
 * @param dropIns        true when sshd_config reads /etc/ssh/sshd_config.d, which is where Kubo writes a change
 * @param kuboFile       what Kubo wrote there, each file after its name
 * @param emptyPasswords true when an account with an empty password signs in with it
 * @param forwarding     true when a key opens tunnels, even for an account whose shell refuses a session
 * @param absent         true on a computer without an SSH server: people sit down at it, and type their password
 */
public record SshdSettings(boolean readable, String port, String rootLogin, boolean passwords, boolean keys,
                           boolean keyboard, boolean dropIns, String kuboFile, boolean emptyPasswords,
                           boolean forwarding, boolean absent) {

    public static final SshdSettings UNKNOWN = new SshdSettings(false, "", "", false, true, false, false, "");
    /** No SSH server: the password alone opens a session, at its own keyboard. */
    public static final SshdSettings ABSENT = new SshdSettings(true, "", "no", true, false, false, false, "", false, false, true);

    public SshdSettings(boolean readable, String port, String rootLogin, boolean passwords, boolean keys,
                        boolean keyboard, boolean dropIns, String kuboFile, boolean emptyPasswords, boolean forwarding) {
        this(readable, port, rootLogin, passwords, keys, keyboard, dropIns, kuboFile, emptyPasswords, forwarding, false);
    }

    public SshdSettings(boolean readable, String port, String rootLogin, boolean passwords, boolean keys,
                        boolean keyboard, boolean dropIns, String kuboFile) {
        this(readable, port, rootLogin, passwords, keys, keyboard, dropIns, kuboFile, false, true);
    }

    public static SshdSettings of(Map<String, String> values, boolean dropIns, String kuboFile) {
        if (values.isEmpty()) {
            return new SshdSettings(false, "", "", false, true, false, dropIns, kuboFile);
        }
        return new SshdSettings(true, values.getOrDefault("port", "22"),
                values.getOrDefault("permitrootlogin", "prohibit-password"),
                yes(values.get("passwordauthentication")), !"no".equals(values.get("pubkeyauthentication")),
                yes(values.get("kbdinteractiveauthentication")) || yes(values.get("challengeresponseauthentication")),
                dropIns, kuboFile == null ? "" : kuboFile, yes(values.get("permitemptypasswords")),
                !"no".equals(values.getOrDefault("allowtcpforwarding", "yes").toLowerCase(Locale.ROOT)));
    }

    private static boolean yes(String value) {
        return value != null && value.toLowerCase(Locale.ROOT).equals("yes");
    }

    /** True when a password can sign in, through either of the two ways sshd asks for one. */
    public boolean passwordsAccepted() {
        return passwords || keyboard;
    }

    /** True when root may sign in at all, whatever with. */
    public boolean rootAllowed() {
        return !rootLogin.equalsIgnoreCase("no");
    }

    /** True when root may sign in with this key. */
    public boolean rootKey(AuthorizedKey key) {
        return rootAllowed() && (!rootLogin.equalsIgnoreCase("forced-commands-only") || !key.command().isEmpty());
    }

    /** True when root may sign in with a password, where passwords are accepted. */
    public boolean rootPassword() {
        return rootLogin.equalsIgnoreCase("yes");
    }
}
