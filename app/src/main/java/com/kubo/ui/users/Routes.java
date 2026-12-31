package com.kubo.ui.users;

import static com.kubo.i18n.Words.t;

import com.kubo.model.users.Account;
import com.kubo.model.users.Account.Password;
import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Login;
import com.kubo.model.users.Reach;
import com.kubo.model.users.Reach.WayKind;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.users.RouteStrip.Chip;
import com.kubo.ui.users.RouteStrip.Stop;

import java.util.ArrayList;
import java.util.List;

/** The parts the windows are headed with: where somebody comes from, with what, through which door, and what they get to. */
final class Routes {

    private Routes() {
    }

    /** What people come in by. */
    static String door(UsersReport report) {
        return report.sshd().absent() ? t("session") : "ssh " + port(report);
    }

    static String port(UsersReport report) {
        return ":" + (report.sshd().port().isEmpty() ? "22" : report.sshd().port());
    }

    /** The addresses it came from, the last one first. */
    static List<String> from(UsersReport report, String name) {
        return report.logins().stream().filter(login -> login.ok() && login.user().equals(name) && !login.from().isEmpty()).map(Login::from)
                .distinct().toList();
    }

    static Stop earth(UsersReport report, String name) {
        List<String> all = from(report, name);
        if (report.sshd().absent()) {
            return RouteStrip.desk(t("its keyboard"));
        }
        return RouteStrip.earth(all.isEmpty() ? t("internet") : all.get(0));
    }

    static Stop gate(UsersReport report) {
        return RouteStrip.gate(PeopleMap.colour(report.sshd()), door(report));
    }

    /** @param until when what comes through it stops, empty for never */
    static Stop gate(UsersReport report, String until) {
        return until.isEmpty() ? gate(report) : RouteStrip.gate(MapSigns.AMBER, until);
    }

    static Stop who(Person one) {
        return RouteStrip.face(one.name(), one.look());
    }

    /** Its keys and its password, those the door refuses cut. */
    static Stop with(Person one) {
        Account account = one.account();
        List<Chip> chips = new ArrayList<>();
        List<AuthorizedKey> keys = account.keys();
        if (!keys.isEmpty()) {
            chips.add(new Chip(Glyph.Kind.KEY, keys.size() == 1 ? keys.get(0).label() : t("{0} keys", keys.size()), FineSigns.VIOLET, stopped(one,
                    WayKind.KEY)));
        }
        if (account.password() == Password.SET || account.password() == Password.EMPTY) {
            chips.add(new Chip(Glyph.Kind.LOCK, t("password"), account.password() == Password.EMPTY ? FineSigns.FAULT : MapSigns.AMBER, stopped(
                    one, WayKind.PASSWORD)));
        }
        return RouteStrip.chips(chips.isEmpty() ? List.of(new Chip(Glyph.Kind.KEY, t("nothing"), FineSigns.DEAD, true)) : chips, "");
    }

    /** Whether none of this kind would open the door, whatever the account itself lets in. */
    private static boolean stopped(Person one, WayKind kind) {
        return one.reach().ways().stream().filter(way -> way.kind() == kind).allMatch(way -> stopped(way));
    }

    private static boolean stopped(Reach.Way way) {
        return way.stop() != Reach.Stop.NONE && way.stop() != Reach.Stop.ACCOUNT && way.stop() != Reach.Stop.UNKNOWN;
    }

    /** What it gets to: root, what it runs as root, or what is its own. */
    static Stop to(Person one) {
        List<Target.RootWay> root = Target.root(one);
        if (!root.isEmpty()) {
            return RouteStrip.root(root.get(0).words());
        }
        List<Target> commands = Target.commands(one.reach());
        return RouteStrip.to(commands.isEmpty() ? Target.own(one) : commands);
    }

    /** Where its way stops today: at the door when nothing it has opens it, or -1. */
    static int cut(Person one) {
        return one.reach().ways().stream().allMatch(way -> stopped(way)) ? 2 : -1;
    }

    /** All of it, from where it last came to what it gets to. */
    static List<Stop> whole(Person one, String until) {
        return List.of(earth(one.report(), one.name()), with(one), gate(one.report(), until), who(one), to(one));
    }
}
