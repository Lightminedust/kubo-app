package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.users.Account;
import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.Power;
import com.kubo.model.users.Reach;
import com.kubo.model.users.Reach.Gate;
import com.kubo.model.users.Reach.Stop;
import com.kubo.model.users.Reach.UpKind;
import com.kubo.model.users.Reach.WayKind;
import com.kubo.model.users.Session;
import com.kubo.model.users.Standing;
import com.kubo.model.users.Trouble;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * An account the way it is told: what gets in as it, what that can do, who is there, what is wrong. Worked out once for each
 * reading, and said in as few words as there are for it.
 *
 * @param last when somebody last came in as it, null when the log does not say
 */
record Person(UsersReport report, Account account, Reach reach, Power power, List<Trouble> troubles, List<Session> here, Instant last) {

    /** How many of its groups are told beside its folder. */
    private static final int FEW = 2;

    static Person of(UsersReport report, Account account) {
        return of(report, account, report.standing(account.name()));
    }

    /** The account as it would be with this standing. */
    static Person of(UsersReport report, Account account, Standing standing) {
        Reach reach = Reach.of(report, account, standing);
        return new Person(report, account, reach, Power.of(account, reach), Trouble.of(report, account, reach), report.comings().of(account),
                Account.lastOf(account.name(), report.logins()));
    }

    String name() {
        return account.name();
    }

    /** Somebody is there as it, beside Kubo. */
    boolean there() {
        return here.stream().anyMatch(one -> !one.kubo());
    }

    boolean you() {
        return account.name().equals(report.login());
    }

    /** Nothing gets in as it. */
    boolean shut() {
        return power == Power.SHUT || reach.gate() == Gate.SUSPENDED || reach.gate() == Gate.EXPIRED;
    }

    /** A program that nobody signs in as is one of many, and nothing to look at. */
    boolean quiet() {
        return report.service(account) && troubles.isEmpty() && here.isEmpty() && (power == Power.SHUT || power == Power.UNREAD
                || !account.canSignIn());
    }

    boolean grave() {
        return troubles.stream().anyMatch(Trouble::grave);
    }

    Face.Look look() {
        return there() || you() && !shut() ? Face.Look.AWAKE : shut() ? Face.Look.OFF : Face.Look.ASLEEP;
    }

    // What it is, in a few words

    /** What it can do, or why it does nothing. */
    String can() {
        if (shut()) {
            return state();
        }
        return switch (power) {
            case ROOT -> account.root() ? t("everything") : t("everything, as root");
            case SOME -> {
                long many = reach.ups().stream().filter(up -> up.kind() == UpKind.COMMAND).count();
                yield many == 1 ? t("1 command as root") : t("{0} commands as root", many);
            }
            case UNREAD -> t("to read as root");
            default -> own();
        };
    }

    private String own() {
        if (reach.verdict() == Reach.Verdict.TUNNELS_ONLY) {
            return t("tunnels");
        }
        List<String> all = new ArrayList<>();
        if (reach.verdict() == Reach.Verdict.HELD) {
            reach.entering().stream().filter(way -> way.key() != null).map(way -> AccountWords.opens(KeyLimits.of(way.key()))).filter(one ->
                    !one.isEmpty()).distinct().limit(FEW).forEach(all::add);
        } else {
            all.add(t("its folder"));
            reach.ups().stream().filter(up -> up.group() != null && !up.group().opens().isEmpty()).map(up -> AccountWords.opens(up.group()))
                    .distinct().limit(FEW).forEach(all::add);
        }
        return String.join(", ", all);
    }

    /** Why nothing gets in. */
    String state() {
        return switch (reach.gate()) {
            case SUSPENDED -> t("suspended");
            case EXPIRED -> Words.context("account", "ended");
            default -> t("nobody gets in");
        };
    }

    /** What it comes in with. */
    String enters() {
        List<Reach.Way> in = reach.entering();
        long keys = in.stream().filter(way -> way.kind() == WayKind.KEY).count();
        List<String> all = new ArrayList<>();
        if (keys > 0) {
            all.add(keys == 1 ? t("1 key") : t("{0} keys", keys));
        }
        if (in.stream().anyMatch(way -> way.kind() == WayKind.PASSWORD)) {
            all.add(t("password"));
        }
        boolean unread = reach.gate() == Gate.OPEN && reach.ways().stream().anyMatch(way -> way.stop() == Stop.UNKNOWN);
        return !all.isEmpty() ? String.join(", ", all) : unread ? t("to read as root") : account.keysReadable() && account.keys().isEmpty() ? t(
                "no key") : t("nothing");
    }

    /** Since when somebody is there, or how long ago somebody was. */
    String seen() {
        if (there()) {
            Instant since = since();
            return since == null ? Words.context("person", "there") : t("there for {0}", AccountWords.lasted(since, report));
        }
        return away();
    }

    /** The same in as few words as there are. */
    String when() {
        if (there()) {
            Instant since = since();
            return since == null ? Words.context("person", "there") : Words.context("person", "there {0}").replace("{0}", AccountWords.lasted(
                    since, report));
        }
        return you() ? t("you") : last != null ? AccountWords.lasted(last, report) : report.signInsFrom().isEmpty() || shut() || report.service(
                account) ? "" : Words.context("person", "not seen");
    }

    private Instant since() {
        return here.stream().filter(one -> !one.kubo()).map(Session::since).filter(Objects::nonNull).min(Instant::compareTo).orElse(null);
    }

    private String away() {
        if (you()) {
            return t("you");
        }
        if (last != null) {
            return t("seen {0} ago", AccountWords.lasted(last, report));
        }
        return report.signInsFrom().isEmpty() || shut() || report.service(account) ? "" : t("not in 14 days");
    }

    Color seenInk() {
        return there() || you() ? MapSigns.GREEN : Flow.QUIET;
    }
}
