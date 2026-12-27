package com.kubo.health;

import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Past;
import com.kubo.model.packages.Past.Did;
import com.kubo.model.users.Login;
import com.kubo.model.users.UsersReport;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static com.kubo.i18n.Words.t;

/** What happened on the server lately, taken from what the checks read anyway. */
final class Moments {

    private static final int NAMED = 3;

    private Moments() {
    }

    /** What apt did. */
    static List<Moment> of(PackagesReport report) {
        ZoneOffset zone = report.machine().zone() == null ? ZoneOffset.UTC : report.machine().zone();
        List<Moment> all = new ArrayList<>();
        for (Past past : report.history()) {
            List<String> newer = past.of(Did.UPGRADED).map(Past.Step::name).toList();
            List<String> added = past.of(Did.INSTALLED).filter(Past.Step::asked).map(Past.Step::name).toList();
            List<String> gone = past.of(Did.REMOVED).map(Past.Step::name).toList();
            List<String> its = !added.isEmpty() ? added : !newer.isEmpty() ? newer : gone;
            if (its.isEmpty()) {
                continue;
            }
            String said = its == added ? added.size() == 1 ? t("{0} installed", added.get(0)) : t("{0} packages installed", added.size())
                    : its == newer ? newer.size() == 1 ? t("{0} updated", newer.get(0)) : t("{0} packages updated", newer.size())
                    : gone.size() == 1 ? t("{0} is gone", gone.get(0)) : t("{0} packages removed", gone.size());
            all.add(new Moment(past.at().toInstant(zone), Moment.Kind.CHANGED, said, past.alone() ? t("by itself")
                    : its.size() == 1 ? "" : names(its), "packages", ""));
        }
        return all;
    }

    /**
     * Who signed in, once for each account and address, the last time it did. The address this session comes from is left
     * out: it is the one of who is looking.
     */
    static List<Moment> of(UsersReport report) {
        List<Login> logins = report.logins().stream().filter(Login::ok).filter(one -> one.at() != null)
                .sorted(Comparator.comparing(Login::at).reversed()).toList();
        String here = logins.stream().filter(one -> one.user().equals(report.login())).map(Login::from).findFirst().orElse("");
        Set<String> told = new HashSet<>();
        List<Moment> all = new ArrayList<>();
        for (Login login : logins) {
            if (!login.from().equals(here) && told.add(login.user() + "@" + login.from())) {
                all.add(new Moment(login.at(), Moment.Kind.SIGNED_IN, t("{0} signed in", login.user()), login.from().isBlank() ? ""
                        : t("from {0}", login.from()), "users", login.user(), login.from()));
            }
        }
        return all;
    }

    private static String names(List<String> names) {
        return names.size() <= NAMED ? String.join(", ", names) : t("{0} and {1} more", String.join(", ", names.subList(0, NAMED)),
                names.size() - NAMED);
    }
}
