package com.kubo.health;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.network.Certificate;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Risk;
import com.kubo.model.packages.PackageInventory;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.tasks.Task;
import com.kubo.model.users.Account;
import com.kubo.model.users.UsersReport;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import static com.kubo.i18n.Words.t;

/**
 * What each screen's reading says about the server's health, in the same terms as the screen: the verdicts are
 * the screens' own, gathered in one place. Nothing here reads the server; it is given what the screens read.
 */
public final class HealthCheck {

    /** A day as people say it, in the language spoken: "fri 20 nov", "ven. 20 nov.". */
    private static String day(Instant at) {
        return DateTimeFormatter.ofPattern("EEE d MMM", com.kubo.i18n.Words.french() ? Locale.FRENCH : Locale.ENGLISH)
                .withZone(ZoneOffset.UTC).format(at).toLowerCase(Locale.ROOT);
    }
    /** Open to the internet on purpose, nearly always: said only when something else is. */
    private static final Set<Integer> EXPECTED = Set.of(22, 80, 443);

    private HealthCheck() {
    }

    // Disks

    public static List<Finding> disks(List<DiskPartition> partitions) {
        List<Finding> found = new ArrayList<>();
        List<String> room = new ArrayList<>();
        for (DiskPartition disk : partitions) {
            int used = (int) Math.round(100.0 * disk.usedBytes() / disk.totalBytes());
            String left = t("{0} left of {1}", bytes(disk.availableBytes()), bytes(disk.totalBytes()));
            if (used >= 95) {
                found.add(Finding.fix("disk", t("{0} is {1}% full", disk.mountPoint(), used),
                        t("{0}: a full disk stops databases and logs", left), disk.mountPoint()));
            } else if (used >= 85) {
                found.add(Finding.look("disk", t("{0} is {1}% full", disk.mountPoint(), used), left,
                        disk.mountPoint()));
            } else {
                room.add(disk.mountPoint() + " " + used + "%");
            }
        }
        if (found.isEmpty() && !room.isEmpty()) {
            found.add(Finding.fine("disk", t("the disks have room"), String.join("  ·  ", room)));
        }
        return found;
    }

    // Services

    public static List<Finding> services(ServicesReport report) {
        List<Finding> found = new ArrayList<>();
        if (report.units().isEmpty()) {
            return found;
        }
        List<String> failed = new ArrayList<>();
        List<String> lost = new ArrayList<>();
        long running = 0;
        for (ServiceUnit unit : report.units()) {
            Standing standing = unit.standing();
            if (standing == Standing.FAILED) {
                failed.add(unit.shortName());
            } else if (standing == Standing.WILL_NOT_RETURN) {
                lost.add(unit.shortName());
            }
            if (unit.running()) {
                running++;
            }
        }
        if (!failed.isEmpty()) {
            found.add(Finding.fix("services", failed.size() == 1 ? t("1 service failed") : t("{0} services failed", failed.size()), names(failed),
                    failed.get(0)));
        }
        if (!lost.isEmpty()) {
            found.add(Finding.look("services", lost.size() == 1 ? t("1 service won't come back after a reboot")
                    : t("{0} services won't come back after a reboot", lost.size()),
                    t("{0}: running now, not started at boot", names(lost)), lost.get(0)));
        }
        if (found.isEmpty()) {
            found.add(Finding.fine("services", t("every service as it should be"), t("{0} running", running)));
        }
        return found;
    }

    // Apps

    public static List<Finding> apps(AppsReport report) {
        List<Finding> found = new ArrayList<>();
        if (!report.pm2() && !report.supervisor()) {
            return found;
        }
        List<String> down = new ArrayList<>();
        String firstDown = "";
        for (App app : report.apps()) {
            if (app.state() == App.State.FAILED) {
                down.add(app.name());
                if (firstDown.isEmpty()) {
                    firstDown = app.key();
                }
            }
        }
        if (!down.isEmpty()) {
            found.add(Finding.fix("apps", down.size() == 1 ? t("{0} is down", down.get(0))
                    : t("{0} apps are down", down.size()),
                    down.size() == 1 ? t("it stopped and did not come back") : names(down), firstDown));
        }
        if (report.unsaved() > 0) {
            found.add(new Finding(Finding.Severity.LOOK, "apps", report.unsaved() == 1
                    ? t("1 app not in pm2's saved list") : t("{0} apps not in pm2's saved list", report.unsaved()),
                    t("gone after a reboot until saved"), "", Finding.Fix.PM2_SAVE));
        }
        if (report.pm2() && !report.startsAtBoot() && !report.apps().isEmpty()) {
            found.add(Finding.look("apps", t("pm2 does not start at boot"), t("after a reboot, no app comes back"), ""));
        }
        if (found.isEmpty()) {
            found.add(Finding.fine("apps", report.apps().isEmpty() ? t("no app kept running")
                    : report.apps().size() == 1 ? t("1 app up and saved")
                    : t("{0} apps up and saved", report.apps().size()), ""));
        }
        return found;
    }

    // Network

    public static List<Finding> network(NetworkMap map, Instant now) {
        List<Finding> found = new ArrayList<>();
        Firewall firewall = map.firewall();
        boolean blind = firewall.unread();
        if (blind) {
            exposedUnseen(map, firewall, found);
        } else {
            exposed(map, found);
        }
        certificates(map, now, found);
        if (found.isEmpty()) {
            found.add(blind ? Finding.fine("network", t("only ssh and the web listen on every address"),
                    unread(firewall))
                    : Finding.fine("network", t("nothing exposed that should not be"),
                    t("{0} open to the internet, all expected", map.openToTheWorld())));
        }
        return found;
    }

    /**
     * The firewall could not be read, so whether a port bound to every address is reachable cannot be told:
     * listed as unseen, never as open.
     */
    private static void exposedUnseen(NetworkMap map, Firewall firewall, List<Finding> found) {
        List<String> ports = new ArrayList<>();
        List<String> sensitive = new ArrayList<>();
        for (Endpoint endpoint : map.endpoints()) {
            if (endpoint.reach() != Endpoint.Reach.UNKNOWN) {
                continue;
            }
            int port = endpoint.port();
            if (EXPECTED.contains(port) || ports.contains(String.valueOf(port))) {
                continue;
            }
            ports.add(String.valueOf(port));
            String service = Risk.serviceOn(port);
            if (!service.isEmpty() && !sensitive.contains(service)) {
                sensitive.add(service);
            }
        }
        if (!ports.isEmpty()) {
            found.add(Finding.unseen("network", ports.size() == 1
                    ? t("port {0} listens on every address", ports.get(0))
                    : t("ports {0} listen on every address", String.join(", ", ports)),
                    unread(firewall) + (sensitive.isEmpty() ? ""
                    : "  ·  " + t("{0} among them", String.join(", ", sensitive).toLowerCase(Locale.ROOT))),
                    ports.get(0)));
        }
    }

    /** The firewall was read: what reaches the internet and should not. */
    private static void exposed(NetworkMap map, List<Finding> found) {
        Set<Integer> alerted = new java.util.HashSet<>();
        for (Risk risk : map.risks()) {
            if (risk.level() == Risk.Level.ALERT) {
                found.add(Finding.fix("network", risk.title(), risk.detail(), String.valueOf(risk.port())));
                alerted.add(risk.port());
            }
        }
        List<String> open = new ArrayList<>();
        String firstOpen = "";
        for (Endpoint endpoint : map.endpoints()) {
            int port = endpoint.socket().port();
            if (endpoint.isOpenToTheWorld() && !EXPECTED.contains(port) && !alerted.contains(port)
                    && !open.contains(port + "")) {
                open.add(port + "");
                if (firstOpen.isEmpty()) {
                    firstOpen = String.valueOf(port);
                }
            }
        }
        if (!open.isEmpty()) {
            found.add(Finding.look("network", open.size() == 1 ? t("port {0} open to the internet", open.get(0))
                    : t("ports {0} open to the internet", String.join(", ", open)),
                    map.firewall().isEnforcing() ? t("{0} lets them through", name(map.firewall()))
                    : t("no firewall is in front of them"), firstOpen));
        }
    }

    /** Why the firewall said nothing, in the words of a line's detail. */
    private static String unread(Firewall firewall) {
        return switch (firewall.state()) {
            case UNCHECKED -> t("the look for a firewall did not come back");
            case UNRECOGNISED -> t("{0} runs with rules kubo cannot read without root", name(firewall));
            default -> t("{0} is there, but only root can read whether it lets the internet in", name(firewall));
        };
    }

    private static String name(Firewall firewall) {
        return firewall.kind() == Firewall.Kind.NONE ? t("the firewall") : firewall.title().toLowerCase(Locale.ROOT);
    }

    private static void certificates(NetworkMap map, Instant now, List<Finding> found) {
        for (Certificate certificate : map.certificates()) {
            if (certificate.notAfter() == null) {
                continue;
            }
            long days = Duration.between(now, certificate.notAfter()).toDays();
            String name = certificate.subject().isEmpty() ? certificate.file() : certificate.subject();
            if (certificate.notAfter().isBefore(now)) {
                found.add(Finding.fix("network", t("the certificate of {0} has expired", name),
                        t("since {0}: browsers refuse the site", day(certificate.notAfter())), ""));
            } else if (days < 14) {
                found.add(Finding.look("network", days == 1 ? t("the certificate of {0} ends in 1 day", name)
                        : t("the certificate of {0} ends in {1} days", name, days),
                        t("renewal should have happened by now"), ""));
            }
        }
    }

    // Packages

    public static List<Finding> packages(PackageInventory inventory) {
        List<Finding> found = new ArrayList<>();
        if (!inventory.status().usable()) {
            return found;
        }
        if (inventory.security() > 0) {
            found.add(Finding.fix("packages", inventory.security() == 1 ? t("1 security update waiting")
                    : t("{0} security updates waiting", inventory.security()),
                    t("a known hole stays open until they are installed"), ""));
        }
        if (inventory.status().rebootRequired()) {
            found.add(Finding.look("packages", t("a reboot is waiting"),
                    t("an update needs it to take effect: the kernel, or a library everything uses"), ""));
        }
        if (found.isEmpty()) {
            found.add(Finding.fine("packages", t("no security update waiting"), inventory.upgradable() == 0
                    ? t("everything up to date") : inventory.upgradable() == 1 ? t("1 other update when convenient")
                    : t("{0} other updates when convenient", inventory.upgradable())));
        }
        return found;
    }

    // Tasks

    public static List<Finding> tasks(List<Task> tasks) {
        return tasks(tasks, false);
    }

    /**
     * @param logClosed cron's log could not be read as this account, so whether a line ran is unknown
     */
    public static List<Finding> tasks(List<Task> tasks, boolean logClosed) {
        List<Finding> found = new ArrayList<>();
        if (tasks.isEmpty()) {
            return found;
        }
        if (logClosed) {
            found.add(Finding.unseen("tasks", t("whether the tasks ran"), t("cron's log is closed to this account: "
                    + "only root can read it"), ""));
        }
        long fine = 0;
        for (Task task : tasks) {
            switch (task.state()) {
                case FAILED -> found.add(Finding.fix("tasks", t("{0} failed", task.title()),
                        t("its last run ended badly"), task.key()));
                case MISSED -> found.add(Finding.look("tasks", t("{0} did not run", task.title()),
                        (task.missed().size() == 1 ? t("1 run missing from the log")
                                : t("{0} runs missing from the log", task.missed().size()))
                                + (task.last() == null ? "" : "  ·  " + t("last seen {0}", day(task.last()))),
                        task.key()));
                case OK, RUNNING -> fine++;
                default -> { }
            }
        }
        if (fine > 0) {
            found.add(Finding.fine("tasks", fine == 1 ? t("1 task ran on time") : t("{0} tasks ran on time", fine), ""));
        } else if (found.isEmpty()) {
            found.add(Finding.fine("tasks", t("nothing to check the tasks against"), ""));
        }
        return found;
    }

    // Users

    public static List<Finding> users(UsersReport report) {
        List<Finding> found = new ArrayList<>();
        if (report.accounts().isEmpty()) {
            return found;
        }
        boolean passwords = report.sshd().readable() && report.sshd().passwordsAccepted();
        for (Account account : report.accounts()) {
            if (account.canSignIn() && account.password() == Account.Password.EMPTY) {
                found.add(Finding.fix("users", t("{0} has no password at all", account.name()), passwords
                        ? t("and the ssh server accepts passwords: anybody gets in as it") : t("sudo and the console "
                        + "ask nothing of it"), account.name()));
            }
        }
        if (passwords) {
            List<String> without = report.withoutKeys().stream().map(Account::name).toList();
            found.add(Finding.look("users", t("the ssh server accepts passwords"), without.isEmpty()
                    ? t("every account has a key: keys only would close the guessing") : without.size() == 1
                    ? t("{0} signs in with a password only", names(without))
                    : t("{0} sign in with a password only", names(without)), ""));
            if (report.sshd().rootLogin().equalsIgnoreCase("yes")) {
                found.add(Finding.look("users", t("root can sign in with a password"), t("the name every attacker "
                        + "tries first"), "root"));
            }
        }
        // Without root /etc/shadow is closed: an empty password cannot be ruled out, so it is not said to be.
        boolean passwordsHidden = report.accounts().stream()
                .anyMatch(account -> account.canSignIn() && account.password() == Account.Password.UNKNOWN);
        long canSignIn = report.accounts().stream().filter(Account::canSignIn).count();
        String signIn = canSignIn == 1 ? t("1 account can sign in") : t("{0} accounts can sign in", canSignIn);
        if (found.isEmpty()) {
            if (report.sshd().readable()) {
                found.add(Finding.fine("users", t("keys only: a password alone gets nobody in"), signIn));
            } else if (!passwordsHidden) {
                found.add(Finding.fine("users", t("no account without a password"), signIn));
            }
        }
        if (passwordsHidden) {
            found.add(Finding.unseen("users", t("whether an account has an empty password"),
                    t("only root can read /etc/shadow  ·  {0}", signIn), ""));
        }
        if (!report.sshd().readable()) {
            found.add(Finding.unseen("users", t("whether ssh accepts passwords"),
                    t("only root can read the ssh server's settings here"), ""));
        }
        return found;
    }

    // Words

    private static String names(List<String> names) {
        return names.size() <= 4 ? String.join(", ", names)
                : t("{0} and {1} more", String.join(", ", names.subList(0, 4)), names.size() - 4);
    }

    private static String bytes(long size) {
        double gb = size / (1024.0 * 1024 * 1024);
        boolean french = com.kubo.i18n.Words.french();
        String said = gb >= 1 ? String.format(Locale.ROOT, french ? "%.1f Go" : "%.1f GB", gb)
                : String.format(Locale.ROOT, french ? "%.0f Mo" : "%.0f MB", size / (1024.0 * 1024));
        return french ? said.replace('.', ',') : said;
    }
}
