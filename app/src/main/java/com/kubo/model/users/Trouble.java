package com.kubo.model.users;

import com.kubo.model.users.Reach.Pass;
import com.kubo.model.users.Reach.Stop;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.Reach.Verdict;
import com.kubo.model.users.Reach.WayKind;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** What is wrong with an account, or may be, the worst first. Only what was read is told. */
public enum Trouble {
    /** Anybody who knows its name is in. */
    OPEN_TO_ALL(true),
    /** Another name for root. */
    TWIN(true),
    /** One password, tried from anywhere, and it is root. */
    ROOT_BY_PASSWORD(true),
    /** A password gets in, and root asks for nothing more. */
    PASSWORD_IS_ROOT(true),
    /** Nothing gets in as it any more, and somebody still is. */
    STILL_THERE(true),
    /** A program is meant to run as it, and a person can sign in. */
    SERVICE_OPENS(false),
    /** Root asks for nothing more than its key. */
    KEY_IS_ROOT(false),
    /** A password is all that gets in. */
    PASSWORD_ONLY(false),
    /** sudo asks for its password, and it has none. */
    NO_PASSWORD_FOR_SUDO(false),
    /** It was made without a password: sudo asks for nothing. */
    EMPTY_PASSWORD(false),
    /** It stops within a few days. */
    ENDS_SOON(false);

    /** How many days before it ends an account is said to. */
    private static final int SOON = 7;

    private final boolean grave;

    Trouble(boolean grave) {
        this.grave = grave;
    }

    /** True for what lets a stranger in, or somebody be root unseen. */
    public boolean grave() {
        return grave;
    }

    public static List<Trouble> of(UsersReport report, Account account) {
        return of(report, account, Reach.of(report, account));
    }

    public static List<Trouble> of(UsersReport report, Account account, Reach reach) {
        List<Trouble> all = new ArrayList<>();
        Verdict verdict = reach.verdict();
        boolean typed = reach.ways().stream().anyMatch(way -> way.kind() == WayKind.PASSWORD && way.stop() == Stop.NONE);
        boolean opens = reach.gate() == Reach.Gate.OPEN;
        Standing standing = report.standing(account.name());
        if (account.password() == Account.Password.EMPTY) {
            all.add(typed && opens ? OPEN_TO_ALL : EMPTY_PASSWORD);
        }
        if (account.root() && !account.name().equals("root")) {
            all.add(TWIN);
        }
        if (verdict == Verdict.ROOT_BY_PASSWORD) {
            all.add(ROOT_BY_PASSWORD);
        }
        if (verdict == Verdict.PASSWORD_IS_ROOT) {
            all.add(PASSWORD_IS_ROOT);
        }
        if (standing.ended() && report.comings().sessions().stream().anyMatch(one -> one.user().equals(account.name()))) {
            all.add(STILL_THERE);
        }
        if (report.service(account) && opens && verdict != Verdict.HELD && !reach.entering().isEmpty()) {
            all.add(SERVICE_OPENS);
        }
        if (verdict == Verdict.KEY_IS_ROOT) {
            all.add(KEY_IS_ROOT);
        }
        if (typed && opens && verdict != Verdict.PASSWORD_IS_ROOT && !account.root() && account.keysReadable() && account.keys().isEmpty()) {
            all.add(PASSWORD_ONLY);
        }
        if (!standing.ended() && reach.ups().stream().anyMatch(up -> up.kind() == UpKind.SUDO && up.pass() == Pass.BLOCKED)) {
            all.add(NO_PASSWORD_FOR_SUDO);
        }
        if (standing.expiry() == Standing.Expiry.ON && standing.expires().isBefore(LocalDate.ofInstant(report.now(), report.offset())
                .plusDays(SOON + 1))) {
            all.add(ENDS_SOON);
        }
        all.sort(null);
        return all;
    }
}
