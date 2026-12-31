package com.kubo.health;

import com.kubo.hardware.Hardware;
import com.kubo.hardware.HardwareWords;
import com.kubo.hardware.Smart;
import com.kubo.model.apps.App;
import com.kubo.model.apps.AppsReport;
import com.kubo.model.apps.Lives;
import com.kubo.model.apps.Manager;
import com.kubo.model.network.Certificate;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Risk;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageBook.Stale;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackagesReport;
import com.kubo.model.packages.Room;
import com.kubo.model.packages.Support;
import com.kubo.model.packages.Update;
import com.kubo.model.server.DiskPartition;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.model.tasks.Trouble;
import com.kubo.model.users.Account;
import com.kubo.model.users.UsersReport;
import com.kubo.tasks.TaskWords;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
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
                        left, disk.mountPoint()));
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

    // Hardware

    /** What is opened from the finding that the mains are cut. */
    public static final String MAINS = "mains";

    /**
     * The machine itself: its disks, its arrays, its heat, its power.
     *
     * @param health what the disks say of themselves, or null when root is needed to ask them
     */
    public static List<Finding> hardware(Hardware machine, Smart.Report health) {
        List<Finding> found = new ArrayList<>();
        for (Hardware.Disk disk : machine.disks()) {
            Smart smart = health == null ? null : health.disks().get(disk.name());
            if (smart != null && (smart.verdict() == Smart.Verdict.FAILING || smart.verdict() == Smart.Verdict.WEAK)) {
                String why = String.join("  ·  ", smart.signs().stream().limit(2).map(HardwareWords::sign).toList());
                found.add(smart.verdict() == Smart.Verdict.FAILING
                        ? Finding.fix("hardware", t("{0} is failing", disk.name()), why, "disk:" + disk.name())
                        : Finding.look("hardware", t("{0} is getting worse", disk.name()), why,
                        "disk:" + disk.name()));
            }
        }
        for (Hardware.Pool pool : machine.pools()) {
            String key = "pool:" + pool.name();
            String count = t("works with {0} of {1} disks", pool.present(), pool.members());
            if (pool.state() == Hardware.State.BROKEN) {
                found.add(Finding.fix("hardware", t("{0} is stopped", pool.title()), "", key));
            } else if (pool.state() == Hardware.State.DEGRADED) {
                found.add(pool.doing().equals("rebuild") ? Finding.look("hardware", t("{0} is rebuilding",
                        pool.title()), pool.done() < 0 ? count : t("{0} %", Math.round(pool.done())), key)
                        : Finding.fix("hardware", t("{0} lost a disk", pool.title()), count, key));
            } else if (pool.errors() > 0) {
                found.add(Finding.look("hardware", pool.errors() == 1 ? t("{0} met 1 error", pool.title())
                        : t("{0} met {1} errors", pool.title(), pool.errors()), "", key));
            }
        }
        Hardware.Sensor hottest = machine.hottest();
        machine.sensors().stream().filter(one -> one.level() == Hardware.Level.HOT
                || one.level() == Hardware.Level.WARM && one.part() == Hardware.Part.DISK)
                .sorted(java.util.Comparator.comparing(Hardware.Sensor::level).reversed())
                .collect(java.util.stream.Collectors.toMap(HardwareWords::part, one -> one, (first, other) -> first,
                        java.util.LinkedHashMap::new)).forEach((name, one) -> {
                    String title = t("{0} is at {1}", name, HardwareWords.degrees(one.celsius()));
                    String limit = one.limit() > 0 ? t("{0} at most", HardwareWords.degrees(one.limit())) : "";
                    String key = one.disk().isEmpty() ? "" : "disk:" + one.disk();
                    found.add(one.level() == Hardware.Level.HOT ? Finding.fix("hardware", title, limit, key)
                            : Finding.look("hardware", title, limit, key));
                });
        if (machine.supply().weakNow()) {
            found.add(Finding.fix("hardware", t("the power supply is too weak"), machine.supply().slowedNow()
                    ? t("the processor slows itself down") : "", ""));
        } else if (machine.supply().weakSince()) {
            found.add(Finding.look("hardware", t("the power supply was too weak"), t("since the start"), ""));
        }
        for (Hardware.Power power : machine.powers()) {
            if (power.onBattery()) {
                String title = power.seconds() < 0 ? t("the mains are cut") : t("the mains are cut, {0} left",
                        HardwareWords.holds(power.seconds()));
                String charge = power.charge() < 0 ? "" : t("battery at {0} %", power.charge());
                found.add(power.low() ? Finding.fix("hardware", title, charge, MAINS)
                        : Finding.look("hardware", title, charge, MAINS));
            }
        }
        boolean real = machine.disks().stream().anyMatch(one -> one.kind() != Hardware.Kind.VIRTUAL);
        if (real && health == null) {
            found.add(Finding.unseen("hardware", t("the health of the disks"), t("needs root"), ""));
        } else if (real && !health.answered()) {
            found.add(Finding.silent("hardware", t("the health of the disks"), health.silence()));
        } else if (real && !health.tool()) {
            found.add(Finding.look("hardware", t("the health of the disks is not read"),
                    t("{0} is not installed", "smartctl"), ""));
        }
        if (found.stream().allMatch(one -> one.severity() == Finding.Severity.UNSEEN)) {
            found.add(0, Finding.fine("hardware", real && health != null ? t("the disks are well")
                    : t("the machine is well"), hottest == null ? "" : t("{0} at the hottest",
                    HardwareWords.degrees(hottest.celsius()))));
        }
        return found;
    }

    /** Each disk by name, in the colour of its health. */
    public static Gauge hardwareGauge(Hardware machine, Smart.Report health) {
        return Gauge.named(machine.disks().stream().map(disk -> {
            Smart smart = health == null ? null : health.disks().get(disk.name());
            Hardware.Sensor heat = machine.heat(disk.name());
            boolean hot = heat != null && heat.level() == Hardware.Level.HOT;
            Gauge.Tone tone = smart != null && smart.verdict() == Smart.Verdict.FAILING || hot ? Gauge.Tone.BAD
                    : smart != null && smart.verdict() == Smart.Verdict.WEAK ? Gauge.Tone.WARN
                    : smart != null && smart.verdict() == Smart.Verdict.GOOD ? Gauge.Tone.GOOD : Gauge.Tone.UNKNOWN;
            return new Gauge.Mark(disk.name(), tone);
        }).toList(), "");
    }

    // Services

    public static List<Finding> services(ServicesReport report) {
        List<Finding> found = new ArrayList<>();
        if (report.units().isEmpty()) {
            return found;
        }
        List<String> failed = new ArrayList<>();
        List<String> falling = new ArrayList<>();
        List<String> lost = new ArrayList<>();
        List<Finding.Item> down = new ArrayList<>();
        List<Finding.Item> absent = new ArrayList<>();
        long running = 0;
        for (ServiceUnit unit : report.units()) {
            Standing standing = unit.standing();
            if (standing == Standing.FAILED) {
                failed.add(unit.shortName());
                Instant stopped = report.facts(unit.name()).stopped();
                down.add(new Finding.Item(unit.shortName(), stopped == null ? unit.description() : t("since {0}", day(stopped)),
                        unit.shortName()));
            } else if (report.falling(unit)) {
                falling.add(unit.shortName());
            } else if (standing == Standing.WILL_NOT_RETURN) {
                lost.add(unit.shortName());
                absent.add(new Finding.Item(unit.shortName(), unit.description(), unit.shortName()));
            }
            if (unit.running()) {
                running++;
            }
        }
        if (!failed.isEmpty()) {
            found.add(Finding.fix("services", failed.size() == 1 ? t("1 service failed") : t("{0} services failed", failed.size()), names(failed),
                    failed.get(0)).with(down, Finding.Fix.NONE));
        }
        if (!falling.isEmpty()) {
            found.add(Finding.fix("services", falling.size() == 1 ? t("1 service falls again and again")
                    : t("{0} services fall again and again", falling.size()), names(falling), falling.get(0))
                    .with(items(falling), Finding.Fix.NONE));
        }
        if (!lost.isEmpty()) {
            found.add(Finding.look("services", lost.size() == 1 ? t("1 service not started at boot")
                    : t("{0} services not started at boot", lost.size()),
                    names(lost), lost.get(0)).with(absent, Finding.Fix.SERVICES_AT_BOOT));
        }
        if (found.isEmpty()) {
            found.add(Finding.fine("services", t("every service as it should be"), t("{0} running", running)));
        }
        return found;
    }

    // Apps

    public static List<Finding> apps(AppsReport report, Lives lives, Instant now) {
        List<Finding> found = new ArrayList<>();
        if (!report.pm2() && !report.supervisor()) {
            return found;
        }
        List<String> down = new ArrayList<>();
        List<App> falling = report.apps().stream().filter(app -> lives.falling(app, now)).toList();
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
                    down.size() == 1 ? t("it stopped and did not come back") : names(down), firstDown)
                    .with(apps(report, app -> app.state() == App.State.FAILED), Finding.Fix.NONE));
        }
        if (!falling.isEmpty()) {
            found.add(Finding.fix("apps", falling.size() == 1 ? t("1 app falls again and again")
                    : t("{0} apps fall again and again", falling.size()), names(falling.stream().map(App::name).toList()),
                    falling.get(0).key()).with(apps(report, falling::contains), Finding.Fix.NONE));
        }
        if (report.unsaved() > 0) {
            found.add(new Finding(Finding.Severity.LOOK, "apps", report.unsaved() == 1
                    ? t("1 app not in pm2's saved list") : t("{0} apps not in pm2's saved list", report.unsaved()),
                    t("gone after a reboot until saved"), "", Finding.Fix.PM2_SAVE,
                    apps(report, app -> app.manager() == Manager.PM2 && !app.saved())));
        }
        if (report.stopsAtBoot() && report.apps().stream().anyMatch(app -> app.manager() == Manager.PM2)) {
            found.add(Finding.look("apps", t("pm2 does not start at boot"), t("after a reboot, no app comes back"), "")
                    .with(apps(report, app -> app.manager() == Manager.PM2), Finding.Fix.PM2_AT_BOOT));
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
            found.add(blind ? Finding.fine("network", t("only ssh and the web on every address"),
                    unread(firewall))
                    : Finding.fine("network", t("nothing exposed that should not be"),
                    map.edge().behind() && map.openToTheWorld() == 0 ? t("{0} open to the local network",
                    map.openToTheNetwork()) : t("{0} open to the internet, all expected", map.openToTheWorld())));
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
            case UNCHECKED -> t("firewall not checked");
            case UNRECOGNISED -> t("{0}: rules need root", name(firewall));
            default -> t("{0}: rules need root", name(firewall));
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

    /** From this many days before it, the end of what corrects the system is worth a look. */
    private static final int SUPPORT_SOON = 120;
    /** Sources that were not asked for longer say nothing any more of what waits. */
    private static final Duration ASKED = Duration.ofDays(7);

    public static List<Finding> packages(PackageBook book) {
        List<Finding> found = new ArrayList<>();
        PackagesReport report = book.report();
        if (!report.apt()) {
            return found;
        }
        if (!book.half().isEmpty()) {
            found.add(Finding.fix("packages", t("an installation stopped half way"), names(book.half().stream().map(Pack::name).toList()),
                    "half"));
        } else if (!report.plan().problem().isEmpty()) {
            found.add(Finding.fix("packages", t("apt refuses"), report.plan().problem(), "half"));
        }
        support(report, found);
        List<String> security = book.updates().stream().filter(Update::security).map(Update::name).toList();
        if (!security.isEmpty()) {
            Instant alone = report.habits().secured() ? report.habits().next() : null;
            String title = security.size() == 1 ? t("1 security update waiting") : t("{0} security updates waiting", security.size());
            // One that installs itself tonight is nobody's work.
            Finding waiting = alone == null ? Finding.fix("packages", title, names(security), "updates") : Finding.look("packages", title,
                    names(security) + "  ·  " + t("by itself on {0}", day(alone)), "updates");
            found.add(waiting.with(book.updates().stream().filter(Update::security).map(one -> new Finding.Item(one.name(),
                    versions(one), "package:" + one.name())).toList(), Finding.Fix.NONE));
        }
        Room.Disk small = book.tooSmall();
        if (small != null) {
            found.add(Finding.fix("packages", t("no room for what waits"), t("{0} left on {1}", bytes(small.free()), small.path()), "updates"));
        }
        boolean old = report.index() == null || report.machine().now() != null && Duration.between(report.index(), report.machine().now())
                .compareTo(ASKED) > 0;
        if (old) {
            found.add(Finding.look("packages", report.index() == null ? t("it is not known when the sources were asked")
                    : t("the sources were not asked since {0}", day(report.index())), t("what waits since then is not known"), "sources"));
        }
        if (book.serverWaits()) {
            found.add(Finding.look("packages", t("the server waits for a restart"), book.kernelWaiting() != null ? t("new kernel {0}",
                    book.kernelWaiting()) : names(report.asked()), "restart"));
        }
        if (!book.stale().isEmpty()) {
            found.add(Finding.look("packages", book.stale().size() == 1 ? t("1 service still runs a former version")
                    : t("{0} services still run a former version", book.stale().size()), names(book.stale().stream().map(Stale::unit)
                    .map(unit -> unit.replaceFirst("\\.(service|scope)$", "")).toList()), "restart"));
        }
        if (found.isEmpty()) {
            int others = book.updates().size();
            found.add(Finding.fine("packages", t("no security update waiting"), others == 0 ? t("everything up to date") : others == 1
                    ? t("1 other update when convenient") : t("{0} other updates when convenient", others)));
        }
        return found;
    }

    /** Whether somebody still corrects the system. */
    private static void support(PackagesReport report, List<Finding> found) {
        Support support = report.support();
        LocalDate today = report.machine().clock() == null ? null : report.machine().clock().toLocalDate();
        if (support == null || support.until() == null || today == null || support.longer() != null && !support.longer().isBefore(today)
                && support.until().isBefore(today)) {
            return;
        }
        long left = ChronoUnit.DAYS.between(today, support.until());
        if (left < 0) {
            found.add(Finding.fix("packages", t("nobody corrects this system any more"), t("{0}, since {1}", report.machine().system(), month(
                    support.until())), ""));
        } else if (left < SUPPORT_SOON) {
            found.add(Finding.look("packages", t("this system is corrected until {0}", month(support.until())), report.machine().system(), ""));
        }
    }

    private static String month(LocalDate day) {
        return DateTimeFormatter.ofPattern("MMMM yyyy", com.kubo.i18n.Words.french() ? Locale.FRENCH : Locale.ENGLISH).format(day);
    }

    // Tasks

    /** What is wrong with each task, in the words of its own screen. */
    public static List<Finding> tasks(TasksReport report) {
        List<Finding> found = new ArrayList<>();
        List<Task> tasks = Task.of(report);
        if (tasks.isEmpty()) {
            return found;
        }
        TasksReport.Daemon cron = report.host().daemon();
        boolean absent = cron == TasksReport.Daemon.ABSENT;
        if ((absent || cron == TasksReport.Daemon.STOPPED) && report.cron().stream().anyMatch(job -> !job.off())) {
            // Said once, and not again for each of its lines.
            found.add(Finding.fix("tasks", absent ? t("cron is not installed") : t("cron is stopped"), t("none of its lines runs"), ""));
        }
        if (report.found().closed()) {
            found.add(Finding.unseen("tasks", t("whether the tasks ran"), t("cron log needs root"), ""));
        }
        long fine = 0;
        for (Task task : tasks) {
            Trouble trouble = task.off() ? null : task.trouble();
            if (trouble == null) {
                fine += task.state() == Task.State.OK || task.state() == Task.State.RUNNING || task.state() == Task.State.STARTED
                        ? 1 : 0;
                continue;
            }
            if (trouble.kind() == Trouble.Kind.CRON_STOPPED) {
                continue;
            }
            String why = TaskWords.trouble(trouble, task, report.now(), report.zone());
            found.add(switch (trouble.kind()) {
                case FAILED -> Finding.fix("tasks", t("{0} failed", task.title()), why, task.key());
                case MISSED -> Finding.look("tasks", t("{0} did not run", task.title()), task.runs().isEmpty() ? ""
                        : TaskWords.moment(task.runs().get(task.runs().size() - 1).at(), report.now(), report.zone()), task.key());
                case ASLEEP -> Finding.look("tasks", t("{0} did not run", task.title()), why, task.key());
                case EMPTY -> Finding.fix("tasks", task.title(), why, task.key());
                default -> switch (trouble.weight()) {
                    case NEVER -> Finding.fix("tasks", t("{0} never runs", task.title()), why, task.key());
                    case BROKEN -> Finding.fix("tasks", t("{0} cannot run", task.title()), why, task.key());
                    default -> Finding.look("tasks", task.title(), why, task.key());
                };
            });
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
        boolean passwords = report.sshd().readable() && report.sshd().passwordsAccepted() && !report.sshd().absent();
        for (Account account : report.accounts()) {
            if (account.canSignIn() && account.password() == Account.Password.EMPTY) {
                found.add(Finding.fix("users", t("{0} has no password at all", account.name()), passwords
                        ? t("ssh accepts passwords: anybody gets in") : "", account.name()));
            }
        }
        if (passwords) {
            List<String> without = report.withoutKeys().stream().map(Account::name).toList();
            found.add(Finding.look("users", t("the ssh server accepts passwords"), without.isEmpty()
                    ? t("every account has a key") : without.size() == 1
                    ? t("{0} signs in with a password only", names(without))
                    : t("{0} sign in with a password only", names(without)), ""));
            if (report.sshd().rootLogin().equalsIgnoreCase("yes")) {
                found.add(Finding.look("users", t("root can sign in with a password"), t("the first name tried"),
                        "root"));
            }
        }
        // Without root /etc/shadow is closed: an empty password cannot be ruled out, so it is not said to be.
        boolean passwordsHidden = report.accounts().stream()
                .anyMatch(account -> account.canSignIn() && account.password() == Account.Password.UNKNOWN);
        long canSignIn = report.accounts().stream().filter(Account::canSignIn).count();
        String signIn = canSignIn == 1 ? t("1 account can sign in") : t("{0} accounts can sign in", canSignIn);
        if (found.isEmpty()) {
            if (report.sshd().readable() && !report.sshd().absent()) {
                found.add(Finding.fine("users", t("keys only"), signIn));
            } else if (!passwordsHidden) {
                found.add(Finding.fine("users", t("no account without a password"), signIn));
            }
        }
        if (passwordsHidden) {
            found.add(Finding.unseen("users", t("whether an account has an empty password"),
                    t("/etc/shadow needs root  ·  {0}", signIn), ""));
        }
        if (!report.sshd().readable()) {
            found.add(Finding.unseen("users", t("whether ssh accepts passwords"),
                    t("sshd settings need root"), ""));
        }
        return found;
    }

    // What each check measured, to be drawn

    /** How full the disks are: the fullest ones, in the order of the server, where there are more than fit. */
    public static Gauge diskGauge(List<DiskPartition> partitions) {
        List<DiskPartition> fullest = partitions.stream()
                .sorted(java.util.Comparator.comparingDouble(HealthCheck::share).reversed()).limit(BARS).toList();
        List<Gauge.Bar> bars = new ArrayList<>();
        for (DiskPartition disk : partitions) {
            if (!fullest.contains(disk)) {
                continue;
            }
            double share = share(disk);
            bars.add(new Gauge.Bar(disk.mountPoint(), share, share >= 0.95 ? Gauge.Tone.BAD : share >= 0.85
                    ? Gauge.Tone.WARN : Gauge.Tone.GOOD));
        }
        return Gauge.bars(bars);
    }

    /** The bars a line of the board has room for. */
    private static final int BARS = 4;

    private static double share(DiskPartition disk) {
        return disk.totalBytes() <= 0 ? 0 : (double) disk.usedBytes() / disk.totalBytes();
    }

    /**
     * A dot for each service that runs, failed or would be lost at the next boot, which is what the line beside it
     * says. One that is enabled and not running is not in doubt: many do their work as the server starts, and end.
     */
    public static Gauge serviceGauge(ServicesReport report) {
        List<Gauge.Mark> marks = new ArrayList<>();
        long running = 0;
        for (ServiceUnit unit : report.units()) {
            if (report.falling(unit) && !unit.failed()) {
                marks.add(new Gauge.Mark(unit.shortName(), Gauge.Tone.BAD));
                continue;
            }
            switch (unit.standing()) {
                case FAILED -> marks.add(new Gauge.Mark(unit.shortName(), Gauge.Tone.BAD));
                case WILL_NOT_RETURN -> marks.add(new Gauge.Mark(unit.shortName(), Gauge.Tone.WARN));
                case RUNNING -> {
                    marks.add(new Gauge.Mark(unit.shortName(), Gauge.Tone.GOOD));
                    running++;
                }
                default -> { }
            }
        }
        marks.sort((a, b) -> a.tone().compareTo(b.tone()) != 0 ? b.tone().ordinal() - a.tone().ordinal()
                : a.label().compareTo(b.label()));
        return Gauge.dots(marks, t("{0} running", running));
    }

    public static Gauge appGauge(AppsReport report, Lives lives, Instant now) {
        List<Gauge.Mark> marks = new ArrayList<>();
        for (App app : report.apps()) {
            Gauge.Tone tone = app.state() == App.State.FAILED || lives.falling(app, now) ? Gauge.Tone.BAD : app.state() == App.State.UP
                    ? app.saved() ? Gauge.Tone.GOOD : Gauge.Tone.WARN : Gauge.Tone.WARN;
            marks.add(new Gauge.Mark(app.name(), tone));
        }
        return Gauge.dots(marks, report.apps().isEmpty() ? "" : report.apps().size() == 1 ? t("1 app")
                : t("{0} apps", report.apps().size()));
    }

    public static Gauge taskGauge(TasksReport report) {
        List<Gauge.Mark> marks = new ArrayList<>();
        for (Task task : Task.of(report)) {
            Trouble trouble = task.off() ? null : task.trouble();
            Gauge.Tone tone = trouble != null ? trouble.weight() == Trouble.Weight.NEVER || trouble.weight() == Trouble.Weight.BROKEN
                    || trouble.kind() == Trouble.Kind.FAILED || trouble.kind() == Trouble.Kind.EMPTY ? Gauge.Tone.BAD
                    : Gauge.Tone.WARN : switch (task.state()) {
                        case OK, RUNNING, STARTED -> Gauge.Tone.GOOD;
                        default -> report.found().closed() && !task.off() ? Gauge.Tone.UNKNOWN : null;
                    };
            if (tone != null) {
                marks.add(new Gauge.Mark(task.title(), tone));
            }
        }
        return Gauge.dots(marks, marks.size() == 1 ? t("1 task") : t("{0} tasks", marks.size()));
    }

    /** How many tasks are on, how many of them start at each hour of the coming day, on the clock of the server, and which ones are next. */
    public static HealthService.Aside taskDay(TasksReport report) {
        Integer[] day = new Integer[24];
        java.util.Arrays.fill(day, 0);
        Instant until = report.now().plus(Duration.ofDays(1));
        int on = 0;
        List<HealthService.Start> next = new ArrayList<>();
        for (Task task : Task.of(report)) {
            if (task.off()) {
                continue;
            }
            on++;
            ZoneId clock = task.zone(report);
            List<Instant> runs = task.schedule() != null && clock != null ? task.schedule().between(report.now(), until, clock, 1441)
                    : task.next() != null && task.next().isBefore(until) ? List.of(task.next()) : List.of();
            runs.stream().map(at -> at.atZone(report.zone()).getHour()).distinct().forEach(hour -> day[hour]++);
            runs.stream().min(Comparator.naturalOrder()).ifPresent(at -> next.add(new HealthService.Start(task.title(), at, task.key(), task.system())));
        }
        next.sort(Comparator.comparing(HealthService.Start::at).thenComparing(HealthService.Start::task));
        return HealthService.Aside.tasks(on, List.of(day), next, report.zone());
    }

    /** A dot for each account that can sign in: a key alone, a password too, no password at all, or not known. */
    public static Gauge userGauge(UsersReport report) {
        boolean passwords = report.sshd().readable() && report.sshd().passwordsAccepted();
        List<Gauge.Mark> marks = new ArrayList<>();
        for (Account account : report.accounts()) {
            if (!account.canSignIn()) {
                continue;
            }
            Gauge.Tone tone = account.password() == Account.Password.EMPTY ? Gauge.Tone.BAD
                    : account.password() == Account.Password.UNKNOWN || !report.sshd().readable() ? Gauge.Tone.UNKNOWN
                    : passwords && !report.sshd().absent() && account.password() == Account.Password.SET ? Gauge.Tone.WARN : Gauge.Tone.GOOD;
            marks.add(new Gauge.Mark(account.name(), tone));
        }
        return Gauge.named(marks, "");
    }

    /** Each port listening on every address: expected, open, or not known for want of the firewall's rules. */
    public static Gauge networkGauge(NetworkMap map) {
        List<Gauge.Mark> marks = new ArrayList<>();
        List<Integer> seen = new ArrayList<>();
        for (Endpoint endpoint : map.endpoints()) {
            int port = endpoint.port();
            boolean unknown = endpoint.reach() == Endpoint.Reach.UNKNOWN;
            if ((!unknown && !endpoint.isWideOpen()) || seen.contains(port)) {
                continue;
            }
            seen.add(port);
            marks.add(new Gauge.Mark(":" + port, EXPECTED.contains(port) || endpoint.reach() == Endpoint.Reach.LAN
                    ? Gauge.Tone.GOOD : unknown
                    ? Gauge.Tone.UNKNOWN : Risk.alarming(endpoint) ? Gauge.Tone.BAD : Gauge.Tone.WARN));
        }
        marks.sort((a, b) -> Integer.compare(Integer.parseInt(a.label().substring(1)),
                Integer.parseInt(b.label().substring(1))));
        return Gauge.named(marks, marks.isEmpty() ? t("nothing on every address") : "");
    }

    /** A dot for each program that has a new version waiting: those of security red, before the rest. */
    public static Gauge packageGauge(PackageBook book) {
        if (!book.report().apt()) {
            return Gauge.NONE;
        }
        List<Gauge.Mark> marks = book.updates().stream().map(update -> new Gauge.Mark(update.name(), update.security() ? Gauge.Tone.BAD
                : Gauge.Tone.GOOD)).toList();
        return Gauge.dots(marks, marks.isEmpty() ? t("everything up to date") : marks.size() == 1 ? t("1 update")
                : t("{0} updates", marks.size()));
    }

    // Words

    private static String versions(Update update) {
        return update.offers().stream().filter(one -> one.name().equals(update.name())).findFirst().or(() -> update.offers().stream()
                .findFirst()).map(one -> one.from() + " → " + one.to()).orElse("");
    }

    private static List<Finding.Item> items(List<String> names) {
        return names.stream().map(one -> new Finding.Item(one, "", one)).toList();
    }

    private static List<Finding.Item> apps(AppsReport report, java.util.function.Predicate<App> which) {
        return report.apps().stream().filter(which).map(app -> new Finding.Item(app.name(), "", app.key())).toList();
    }

    private static String names(List<String> names) {
        return names.size() <= 5 ? String.join(", ", names)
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
