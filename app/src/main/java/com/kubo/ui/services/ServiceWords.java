package com.kubo.ui.services;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.apps.AppLife;
import com.kubo.model.apps.AppLife.Moment;
import com.kubo.model.services.BootState;
import com.kubo.model.services.Change;
import com.kubo.model.services.Fault;
import com.kubo.model.services.ServiceKind;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.model.services.Standing;
import com.kubo.model.services.Starter;
import com.kubo.model.services.Trouble;
import com.kubo.model.services.UnitFacts;
import com.kubo.ui.Figures;
import com.kubo.ui.Glyph;
import com.kubo.ui.LifeLine;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/** How a service is said, and in which colour: the same in the list, in its picture and under it. */
final class ServiceWords {

    /** What is most worth knowing of a service, and in which colour. */
    record Said(String words, Color ink) {
    }

    private static final Said NOTHING = new Said("", MapSigns.MUTED);
    /** From this share of the memory it may take, it is about to be stopped for it. */
    static final double NEAR = 0.9;

    private ServiceWords() {
    }

    // How it is

    /** How it stands, in a word or two. */
    static String state(ServiceUnit unit, ServicesReport report) {
        if (unit.failed()) {
            return Words.context("service", "failed");
        }
        if (report.falling(unit)) {
            return t("falls again and again");
        }
        if (unit.load().equals("not-found")) {
            return t("not on this server");
        }
        if (unit.boot() == BootState.MASKED || unit.load().equals("masked")) {
            return Words.context("service", "masked");
        }
        return switch (unit.activeState()) {
            // It did its work, and what it did holds until it is stopped: a tunnel, the rules of a firewall.
            case "active" -> unit.subState().equals("exited") ? t("in place") : Words.context("service", "running");
            case "activating" -> unit.subState().startsWith("auto-restart") ? t("waits to start again") : t("starting");
            case "deactivating" -> t("stopping");
            case "reloading" -> t("reloading");
            default -> rest(unit, report);
        };
    }

    /** What one that does not run is at. */
    private static String rest(ServiceUnit unit, ServicesReport report) {
        if (unit.standing() == Standing.NOT_RUNNING) {
            return Words.context("service", "stopped");
        }
        if (unit.spared() == ServiceUnit.Spared.UNMET) {
            return t("not for this machine");
        }
        UnitFacts facts = report.facts(unit.name());
        List<Starter> starters = report.starters(unit.name());
        if (starters.stream().anyMatch(one -> one.armed() && one.kind() != Starter.Kind.TIMER)) {
            return t("waits to be called");
        }
        if (unit.oneShot() && facts.stopped() != null) {
            return Words.context("service", "done");
        }
        return Words.context("service", "stopped");
    }

    static Color ink(ServiceUnit unit, ServicesReport report) {
        if (unit.failed() || report.falling(unit)) {
            return MapSigns.ALERT;
        }
        if (unit.standing() == Standing.NOT_RUNNING) {
            return MapSigns.AMBER;
        }
        return switch (unit.activeState()) {
            case "active" -> MapSigns.GREEN;
            case "activating", "deactivating", "reloading" -> MapSigns.CYAN;
            default -> MapSigns.MUTED;
        };
    }

    static Glyph.Kind sign(ServiceUnit unit) {
        return switch (ServiceKind.of(unit.name())) {
            case WEB -> Glyph.Kind.GLOBE;
            case DATA -> Glyph.Kind.SERVER;
            case CONTAINERS -> Glyph.Kind.BOX;
            case APP -> Glyph.Kind.PULSE;
            case MAIL -> Glyph.Kind.MAIL;
            case WAY_IN -> Glyph.Kind.KEY;
            case GUARD -> Glyph.Kind.SHIELD;
            case SYSTEM -> Glyph.Kind.WRENCH;
            case FILES, NETWORK, WATCH, GAUGE, OTHER -> Glyph.Kind.TERMINAL;
        };
    }

    // The clock of the server

    static LocalDateTime local(Instant at, ZoneOffset zone) {
        return LocalDateTime.ofInstant(at, zone);
    }

    /** What time it is there, as the last reading has it. */
    static LocalDateTime clock(ServicesReport report) {
        Instant now = report.host().now();
        return local(now == null ? Instant.now() : now, report.host().zone());
    }

    /** How long ago that was, empty for what never was. */
    static String ago(Instant at, ServicesReport report) {
        Instant now = report.host().now();
        return at == null || now == null ? "" : Figures.lasted(Duration.between(at, now));
    }

    // What matters most about it

    /** What the list says of a service: nothing for one that runs and has nothing to be said of. */
    static Said said(ServiceUnit unit, ServicesReport report, List<Change> changes) {
        UnitFacts facts = report.facts(unit.name());
        if (unit.failed()) {
            return new Said(brief(Fault.of(unit, report, Trouble.NONE, List.of())), MapSigns.ALERT);
        }
        if (report.falling(unit)) {
            return new Said(t("falls again and again"), MapSigns.ALERT);
        }
        if (unit.standing() == Standing.NOT_RUNNING) {
            Fault fault = Fault.of(unit, report, Trouble.NONE, List.of());
            return new Said(fault != null ? brief(fault) : facts.stopped() == null ? t("did not start with the server")
                    : t("down for {0}", ago(facts.stopped(), report)), MapSigns.AMBER);
        }
        if (unit.standing() == Standing.WILL_NOT_RETURN) {
            return new Said(t("lost at reboot"), MapSigns.AMBER);
        }
        if (!changes.isEmpty()) {
            return new Said(changed(changes.get(0)), MapSigns.AMBER);
        }
        if (unit.active() && !unit.running() && !unit.subState().equals("exited")) {
            return new Said(state(unit, report), MapSigns.CYAN);
        }
        if (unit.running()) {
            return running(unit, facts, report);
        }
        return next(unit, report);
    }

    private static Said running(ServiceUnit unit, UnitFacts facts, ServicesReport report) {
        if (facts.memory() > 0 && facts.memoryLimit() > 0 && facts.memory() >= NEAR * facts.memoryLimit()) {
            return new Said(t("memory nearly full"), MapSigns.AMBER);
        }
        // Only what systemd starts again after a failure is known to have failed.
        boolean fell = facts.restarts() > 0 && facts.policy().startsWith("on-") && !facts.policy().equals("on-success");
        Instant now = report.host().now();
        if (fell && facts.since() != null && now != null && Duration.between(facts.since(), now).toHours() < 24) {
            return new Said(fell(local(facts.since(), report.host().zone()), clock(report)), MapSigns.AMBER);
        }
        return NOTHING;
    }

    /** When it is started again, for one that is started at its hour. */
    static Said next(ServiceUnit unit, ServicesReport report) {
        return report.starters(unit.name()).stream().filter(one -> one.armed() && one.next() != null).findFirst()
                .map(one -> new Said(at(one.next(), report), MapSigns.MUTED)).orElse(NOTHING);
    }

    /** "next at 03:00", "next on 26 Dec 03:00". */
    static String at(Instant next, ServicesReport report) {
        LocalDateTime then = local(next, report.host().zone());
        LocalDateTime now = clock(report);
        return then.toLocalDate().equals(now.toLocalDate()) ? t("next at {0}", Figures.when(then, now))
                : t("next on {0}", Figures.when(then, now));
    }

    private static String fell(LocalDateTime at, LocalDateTime now) {
        return at.toLocalDate().equals(now.toLocalDate()) ? Words.context("service", "fell at {0}", Figures.when(at, now))
                : Words.context("service", "fell on {0}", Figures.when(at, now));
    }

    /** What was written since it started, in a few words. */
    static String changed(Change change) {
        return switch (change.kind()) {
            case PROGRAM -> t("updated since it started");
            case CODE -> t("its code changed");
            case SETTINGS -> t("{0} changed", change.name());
            case UNIT -> t("its service file changed");
        };
    }

    /** The same whole, over its picture, with when. */
    static String since(List<Change> changes, ServicesReport report) {
        Change last = changes.get(0);
        int others = (int) changes.stream().filter(change -> change.kind() == Change.Kind.SETTINGS).count() - 1;
        String said = switch (last.kind()) {
            case PROGRAM -> t("updated since it started");
            case CODE -> t("its code changed since it started");
            case SETTINGS -> others > 1 ? t("{0} and {1} more changed since it started", last.name(), others) : others == 1
                    ? t("{0} and 1 more changed since it started", last.name()) : t("{0} changed since it started", last.name());
            case UNIT -> t("its service file changed since it started");
        };
        return last.at() == null ? said : said + "  ·  " + Figures.when(local(last.at(), report.host().zone()), clock(report));
    }

    // Why it does not run

    /** Why it does not run, in a few words. */
    static String brief(Fault fault) {
        return switch (fault.kind()) {
            case NO_PROGRAM -> t("program missing");
            case NOT_EXECUTABLE -> t("not executable");
            case NOT_ALLOWED -> t("{0} may not run it", fault.other());
            case NO_INTERPRETER -> t("{0} is missing", name(fault.other()));
            case WINDOWS_LINES -> t("windows line endings");
            case NOT_A_PROGRAM -> t("not for this machine");
            case NOT_STARTED -> t("does not start");
            case NO_FOLDER -> t("folder missing");
            case FOLDER_CLOSED -> t("folder closed to {0}", fault.other());
            case NO_ACCOUNT -> t("no account {0}", fault.about());
            case NO_GROUP -> t("no group {0}", fault.about());
            case NO_LOG -> t("log file out of reach");
            case NOT_PREPARED -> fault.about().equals("CHDIR") ? t("folder out of reach") : t("systemd could not prepare it");
            case BEFORE -> before(fault.about().split(" ")[0]);
            case SETTINGS -> t("wrong settings");
            case PORT_TAKEN -> fault.code() > 0 ? t("port {0} already taken", fault.code()) : t("port already taken");
            case NEEDS -> t("{0} is not running", name(fault.about()));
            case TOO_SLOW -> t("too slow to start");
            case SILENT -> t("stopped answering");
            case TOO_BIG -> t("too much memory");
            case NOT_AS_SAID -> t("wrong Type");
            case CODE -> code(fault.code());
            case SIGNAL -> signal(fault.code());
            case GAVE_UP -> t("fell too many times");
        };
    }

    /** A line of shell has no name of its own. */
    private static String before(String program) {
        return program.matches("(.*/)?(ba|da)?sh") ? t("what runs before it failed") : t("{0} failed", name(program));
    }

    /**
     * The same said whole, with what it is about.
     *
     * @param holder who has the port it was to answer on, empty when that is not known
     */
    static String whole(Fault fault, UnitFacts facts, String holder) {
        return switch (fault.kind()) {
            case NO_PROGRAM -> t("{0} does not exist", fault.about());
            case NOT_EXECUTABLE -> t("{0} is not executable", fault.about());
            case NOT_ALLOWED -> t("{0} may not run {1}", fault.other(), fault.about());
            case NO_INTERPRETER -> t("{0} is run by {1}, which does not exist", fault.about(), fault.other());
            case WINDOWS_LINES -> t("{0} has windows line endings", fault.about());
            case NOT_A_PROGRAM -> t("{0} is not a program for this machine", fault.about());
            case NOT_STARTED -> fault.about().isEmpty() ? t("its program does not start") : t("{0} does not start", fault.about());
            case NO_FOLDER -> t("its folder {0} does not exist", fault.about());
            case FOLDER_CLOSED -> t("{0} may not go in {1}", fault.other(), fault.about());
            case NO_ACCOUNT -> t("it runs as {0}, an account that does not exist", fault.about());
            case NO_GROUP -> t("it runs in the group {0}, which does not exist", fault.about());
            case NO_LOG -> fault.about().isEmpty() ? t("its log file cannot be opened") : t("its log file cannot be opened: {0}",
                    fault.about());
            case NOT_PREPARED -> prepared(fault, facts);
            case BEFORE -> t("{0} runs before it and failed", fault.about());
            case SETTINGS -> fault.about();
            case PORT_TAKEN -> fault.code() <= 0 ? t("its port is already taken") : holder.isEmpty()
                    ? t("port {0} already taken", fault.code()) : t("port {0} is taken by {1}", fault.code(), holder);
            case NEEDS -> t("it does not run without {0}, which is stopped", name(fault.about()));
            case TOO_SLOW -> t("not ready after {0}", Figures.took(facts.patience()));
            case SILENT -> t("stopped answering systemd");
            case TOO_BIG -> facts.memoryLimit() > 0 ? t("it took more memory than it may: {0}", Figures.bytes(facts.memoryLimit()))
                    : t("ended by the system, short of memory");
            case NOT_AS_SAID -> fault.about().isEmpty() ? t("not started as its file says")
                    : t("not started as its file says: Type={0}", fault.about());
            case CODE -> ended(fault.code());
            case SIGNAL -> t("ended by a signal: {0}", signal(fault.code()));
            case GAVE_UP -> t("fell too many times in a row, systemd gave up");
        };
    }

    private static String prepared(Fault fault, UnitFacts facts) {
        String said = fault.about().equals("CHDIR") && !facts.folder().isEmpty() ? t("its folder {0} is out of reach", facts.folder())
                : t("systemd could not prepare it");
        String why = fault.other().isEmpty() ? fault.about().equals("CHDIR") ? "" : fault.about() : fault.other();
        return why.isEmpty() ? said : said + ": " + why;
    }

    private static String code(int code) {
        return code == 127 ? t("command not found") : t("exit code {0}", com.kubo.command.ExitCodes.written(code));
    }

    private static String ended(int code) {
        return code == 127 ? t("it calls a command that does not exist") : t("it ended with exit code {0}", com.kubo.command.ExitCodes.written(code));
    }

    /** What a signal that ended a program means, by its number. */
    private static String signal(int number) {
        return switch (number) {
            case 9 -> Words.context("service", "killed");
            case 4, 6, 7, 8, 11 -> t("native crash");
            case 15 -> "SIGTERM";
            case 1 -> "SIGHUP";
            case 2 -> "SIGINT";
            case 13 -> "SIGPIPE";
            default -> t("signal") + " " + number;
        };
    }

    /** The last part of a path, or the name of a service without its tail. */
    static String name(String of) {
        String name = of.substring(of.lastIndexOf('/') + 1);
        return name.endsWith(".service") ? name.substring(0, name.length() - ".service".length()) : name;
    }

    // What happened to it

    /** One moment of its life, as it is drawn. */
    static LifeLine.Mark mark(Moment moment, boolean more, boolean once, LocalDateTime now) {
        LifeLine.Sign sign = switch (moment.kind()) {
            case FELL, GIVEN_UP, TOO_BIG -> LifeLine.Sign.CROSS;
            case STOPPED -> LifeLine.Sign.SQUARE;
            case ENDED -> once ? LifeLine.Sign.RING : LifeLine.Sign.SQUARE;
            case REBOOTED, RETURNED, STARTED -> LifeLine.Sign.FULL;
            case RESTARTED, RELOADED, CHANGED -> LifeLine.Sign.RING;
        };
        Color ink = switch (moment.kind()) {
            case FELL, GIVEN_UP -> MapSigns.ALERT;
            case TOO_BIG -> MapSigns.AMBER;
            case STOPPED -> MapSigns.MUTED;
            case ENDED, STARTED, REBOOTED, RETURNED, RESTARTED, RELOADED, CHANGED -> MapSigns.DIM;
        };
        return new LifeLine.Mark(sign, ink, said(moment, more, once), Figures.when(moment.last(), now), why(moment, more),
                moment.up());
    }

    private static String said(Moment moment, boolean more, boolean once) {
        boolean several = moment.count() > 1 || more;
        String times = moment.count() + (more ? "+" : "");
        return switch (moment.kind()) {
            case STARTED, RETURNED -> Words.context("service", "started");
            case REBOOTED -> several ? t("machine restarted {0} times", times) : t("machine restarted");
            case RESTARTED, CHANGED -> several ? t("restarted {0} times", times) : Words.context("service", "restarted");
            case RELOADED -> several ? Words.context("service", "reloaded {0} times", times) : Words.context("service", "reloaded");
            case TOO_BIG -> t("too much memory");
            case FELL -> several ? Words.context("service", "fell {0} times", times) : Words.context("service", "fell");
            case ENDED -> once ? several ? t("ran {0} times", times) : Words.context("service", "ran") : several
                    ? Words.context("service", "ended {0} times", times) : Words.context("service", "ended by itself");
            case GIVEN_UP -> t("{0} gave up", "systemd");
            case STOPPED -> Words.context("service", "stopped");
        };
    }

    private static String why(Moment moment, boolean more) {
        String times = moment.count() > 1 || more ? t("{0} times", moment.count() + (more ? "+" : "")) : "";
        return switch (moment.kind()) {
            case FELL -> why(moment);
            case GIVEN_UP -> times.isEmpty() ? why(moment) : times + " · " + why(moment);
            case TOO_BIG -> times;
            default -> "";
        };
    }

    /** What it ended with, in the words of the reasons above. */
    private static String why(Moment moment) {
        return switch (moment.signal()) {
            case "" -> switch (moment.code()) {
                case 200 -> t("folder out of reach");
                case 203 -> t("does not start");
                case 209, 222 -> t("log file out of reach");
                case 216, 217 -> t("no such account");
                default -> moment.code() >= 200 && moment.code() <= 245 ? t("systemd could not prepare it") : code(moment.code());
            };
            case "SIGKILL" -> Words.context("service", "killed");
            case "SIGSEGV", "SIGABRT", "SIGBUS", "SIGILL", "SIGFPE" -> t("native crash");
            case "dependency" -> t("what it needs failed");
            case "timeout" -> t("too slow");
            case "watchdog" -> t("stopped answering");
            case "start-limit-hit" -> t("fell too many times");
            case "protocol" -> t("wrong Type");
            case "resources" -> t("systemd could not prepare it");
            default -> moment.signal();
        };
    }

    /** What its last start makes of its life when the journal has nothing of it. */
    static AppLife.Kind started(ServiceUnit unit) {
        return unit.oneShot() ? AppLife.Kind.ENDED : AppLife.Kind.STARTED;
    }
}
