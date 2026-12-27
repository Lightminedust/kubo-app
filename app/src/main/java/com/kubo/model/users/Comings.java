package com.kubo.model.users;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * Who is there, and what was asked of root.
 *
 * @param sessions     the ones that are open, the latest first and the one of the reading last
 * @param acts         what sudo and su were asked, the latest first
 * @param actsRead     false when their log is only root's to read
 * @param passwordDays the day each password was last changed, by account
 * @param openssh      the version that lets people in, as 907 for 9.7; 0 when it does not say
 * @param since        from when the log of sshd was read, on a server refused so often that two weeks of it are too long;
 *                     null when all of them were
 */
public record Comings(List<Session> sessions, List<RootAct> acts, boolean actsRead, Map<String, LocalDate> passwordDays,
                      int openssh, Instant since) {

    /** How many of the things asked of root are read, the latest ones. */
    public static final int MOST_ACTS = 500;

    public static final Comings NONE = new Comings(List.of(), List.of(), false, Map.of(), 0);

    public Comings {
        sessions = List.copyOf(sessions);
        acts = List.copyOf(acts);
        passwordDays = Map.copyOf(passwordDays);
    }

    public Comings(List<Session> sessions, List<RootAct> acts, boolean actsRead, Map<String, LocalDate> passwordDays, int openssh) {
        this(sessions, acts, actsRead, passwordDays, openssh, null);
    }

    /** From when what was asked of root was read, when there was too much of it; null when all of it was. */
    public Instant actsSince() {
        return acts.size() < MOST_ACTS ? null : acts.stream().map(RootAct::at).min(Instant::compareTo).orElse(null);
    }

    public List<Session> of(Account account) {
        return sessions.stream().filter(one -> one.user().equals(account.name())).toList();
    }

    /** What this account asked. Everything that was is what was done as root: that is what root is shown. */
    public List<RootAct> actsOf(Account account) {
        return acts.stream().filter(one -> account.root() ? one.as().equals("root") : one.user().equals(account.name())).toList();
    }

    /** Whether a key may be told to end by itself. Before OpenSSH 7.7 one with an end is refused whole. */
    public boolean keysEnd() {
        return openssh == 0 || openssh >= 707;
    }
}
