package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ImageName;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Trouble;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Firewall;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;

/** What the Docker screen says of a container, of what is wrong with it and of what happened to it, a few words each. */
final class BoxWords {

    /** The last word of an image that says nothing without the one before it. */
    private static final Set<String> GENERIC = Set.of("api", "web", "app", "server", "worker", "backend", "frontend", "client", "core",
            "service", "ui", "db", "admin", "node", "agent", "proxy", "main", "site");
    private static final DateTimeFormatter HOUR = DateTimeFormatter.ofPattern("HH:mm");
    /** What a command is given after --password, --requirepass=, --token... */
    private static final Pattern SECRET = Pattern.compile("(?i)(-{1,2}[\\w-]*(?:pass|passwd|password|passphrase|secret|token|apikey|api-key)[= ]+)(?!-)\\S+");

    private BoxWords() {
    }

    // One container

    /** The image as people say it: postgres, uptime-kuma, shop/api. */
    static String program(String image) {
        ImageName name = ImageName.of(image);
        if (name == null) {
            return t("an image without a name");
        }
        String[] part = name.repository().split("/");
        String last = part[part.length - 1];
        return part.length > 1 && !part[part.length - 2].equals("library") && GENERIC.contains(last.toLowerCase(Locale.ROOT))
                ? part[part.length - 2] + "/" + last : last;
    }

    /** What it runs, without saying its name twice. */
    static String runs(Box box) {
        String program = program(box.facts().image());
        boolean same = java.util.Arrays.stream(program.split("/")).anyMatch(part -> part.equalsIgnoreCase(box.called()));
        return same && !box.version().isEmpty() ? box.version() : (program + " " + box.version()).strip();
    }

    /** What there is to say of how it is; empty when all is well. */
    static String state(Yard yard, Box box) {
        var life = box.facts().life();
        return switch (box.container().state()) {
            case RESTARTING -> life.restarts() <= 1 ? t("restarting") : t("{0} restarts", life.restarts());
            case PAUSED -> Words.context("container", "paused");
            case CREATED -> Words.context("container", "never started");
            case REMOVING -> t("removing");
            case DEAD -> Words.context("container", "dead");
            case EXITED -> life.outOfMemory() ? t("out of memory") : box.broken() ? t("ended, code {0}", life.exitCode())
                    : Words.context("container", "stopped");
            case RUNNING -> box.container().health() == Health.UNHEALTHY ? t("no longer answers")
                    : box.container().health() == Health.STARTING ? life.started() == null ? t("starting")
                    : t("starting, {0}", lasted(life.started(), yard.at())) : "";
            case OTHER -> "";
        };
    }

    static Color colour(Box box) {
        ContainerState state = box.container().state();
        return box.broken() ? FineSigns.FAULT : state == ContainerState.PAUSED || state == ContainerState.REMOVING || box.runs()
                && box.container().health() == Health.STARTING ? MapSigns.AMBER : box.runs() ? MapSigns.GREEN : BoxSigns.OFF;
    }

    static BoxSigns.Look look(Box box, boolean lit) {
        return lit ? BoxSigns.Look.LIT : box.runs() || box.broken() ? BoxSigns.Look.PLAIN : BoxSigns.Look.OFF;
    }

    /** How full it is: of what it may take, or, with no limit, of the server, where the small ones would show nothing if it were told as it is. */
    static double share(Yard yard, Box box) {
        long limit = box.facts().rights().memory();
        long all = yard.machine().memory();
        return box.memory() <= 0 ? 0 : limit > 0 && limit < all ? (double) box.memory() / limit
                : all <= 0 ? 0 : Math.sqrt((double) box.memory() / all);
    }

    static String size(long bytes) {
        return Figures.bytes(bytes);
    }

    /** The same without a decimal that says nothing: 8 GB. */
    static String whole(long bytes) {
        return size(bytes).replaceFirst("[.,]0(?= )", "");
    }

    /** The name of one among all of them: with its stack's when another one is called the same. */
    static String among(Yard yard, Box box) {
        return yard.boxes().stream().filter(one -> one.called().equals(box.called())).count() > 1 ? whole(box.stack(), box.called()) : box.called();
    }

    /** Its stack's name and its own; only one of them when they are the same. */
    static String whole(String stack, String name) {
        return stack.isEmpty() || stack.equals(name) ? name : stack + " " + name;
    }

    static String cores(double cores) {
        return cores < 0 ? "" : cores < 0.995 ? Figures.percent(cores * 100) : cores(cores, 1);
    }

    /** A number of cores, without the zeros that say nothing: 1.4, 0.5, 4. */
    static String cores(double cores, int digits) {
        String said = String.format(locale(), "%." + digits + "f", cores);
        return said.replaceFirst("[.,]?0+$", "");
    }

    /** How long since then: 3 d 4 h. */
    static String lasted(Instant since, Instant now) {
        return Figures.lasted(Duration.between(since, now).isNegative() ? Duration.ZERO : Duration.between(since, now));
    }

    /** What starts it, without the passwords and the tokens that some are given there. */
    static String masked(String command) {
        return SECRET.matcher(command).replaceAll("$1••••••");
    }

    /** 13:31 today, yesterday, 23 Dec before. */
    static String when(Instant at, Instant now) {
        LocalDate day = LocalDate.ofInstant(at, ZoneId.systemDefault());
        LocalDate today = LocalDate.ofInstant(now, ZoneId.systemDefault());
        return day.equals(today) ? HOUR.format(at.atZone(ZoneId.systemDefault())) : day.equals(today.minusDays(1)) ? t("yesterday") : day(at);
    }

    static String day(Instant at) {
        return DateTimeFormatter.ofPattern("d MMM", locale()).format(at.atZone(ZoneId.systemDefault()));
    }

    private static Locale locale() {
        return Words.french() ? Locale.FRENCH : Locale.ENGLISH;
    }

    static String hour(Instant at) {
        return HOUR.format(at.atZone(ZoneId.systemDefault()));
    }

    /** Who may come in by a port. */
    static String reach(Yard yard, PortMapping port) {
        return switch (port.exposure()) {
            case PUBLIC -> yard.aroundTheWall(port) ? t("everybody, around the firewall") : t("everybody");
            case INTERNAL -> t("{0} only", port.hostIp());
            case LOCAL -> t("this server only");
        };
    }

    // What is wrong

    static String said(Trouble trouble, Yard yard) {
        return switch (trouble.kind()) {
            case AGAIN -> t("restarts again and again");
            case KILLED -> t("killed: out of memory");
            case UNWELL -> t("no longer answers");
            case ENDED -> t("ended, code {0}", trouble.figure());
            case FULL -> t("disk nearly full");
            case OPEN -> yard.around().onInternet() ? t("open to the whole internet") : t("open to everybody");
            case AROUND -> trouble.box() == null ? t("{0} ports open despite the firewall", trouble.figure())
                    : t("{0} open despite the firewall", String.valueOf(trouble.figure()));
            case SLOW -> t("starting for {0} min", trouble.figure());
            case LOG -> t("log of {0}", size(trouble.figure()));
            case TIGHT -> t("nearly out of memory");
            case STAYS_OFF -> Words.context("container", "stays off");
            case NAMELESS -> t("data without a name");
            case PAUSED -> Words.context("container", "paused");
        };
    }

    static String detail(Trouble trouble, Yard yard) {
        Box box = trouble.box();
        String words = trouble.said();
        return switch (trouble.kind()) {
            case AGAIN -> joined(box.facts().life().exitCode() == 0 ? t("{0} times", trouble.figure())
                    : t("code {0}, {1} times", box.facts().life().exitCode(), trouble.figure()), words);
            case KILLED -> trouble.figure() > 0 ? t("{0} at most", size(trouble.figure())) : t("no limit of its own");
            case UNWELL -> joined(trouble.figure() == 1 ? t("1 check failed") : t("{0} checks failed", trouble.figure()), words);
            case ENDED -> words.isEmpty() ? box.facts().life().finished() == null ? ""
                    : t("{0} ago", lasted(box.facts().life().finished(), yard.at()))
                    : words;
            case FULL -> t("{0} left", size(trouble.figure()));
            case OPEN -> box.database() ? t("a database, port {0}", String.valueOf(trouble.figure())) : t("it can do everything, as root");
            case AROUND -> t("docker goes around {0}", wall(yard));
            case SLOW -> words.isEmpty() ? t("its check does not pass") : words;
            case LOG -> t("nothing limits it");
            case TIGHT -> t("{0} of {1}", size(box.memory()), size(trouble.figure()));
            case STAYS_OFF -> t("once the machine restarts");
            case NAMELESS -> t("lost if it is made again");
            case PAUSED -> "";
        };
    }

    /** What the firewall is called: ufw, firewalld. */
    static String wall(Yard yard) {
        return yard.around().wall().kind() == Firewall.Kind.NONE ? t("the firewall")
                : yard.around().wall().kind().title().toLowerCase(Locale.ROOT);
    }

    private static String joined(String fact, String words) {
        return words.isEmpty() ? fact : t("{0}: {1}", fact, words);
    }

    /** What puts it right. */
    static String cure(Trouble trouble) {
        return switch (trouble.kind()) {
            case AGAIN, SLOW -> t("log");
            case KILLED, TIGHT -> t("give more");
            case UNWELL -> t("restart");
            case ENDED -> t("log");
            case FULL -> t("free space");
            case OPEN -> t("close");
            case AROUND -> trouble.box() == null ? t("see") : t("close");
            case LOG -> Words.context("log", "empty");
            case STAYS_OFF -> t("bring it back");
            case NAMELESS -> t("name it");
            case PAUSED -> Words.context("container", "resume");
        };
    }

    static Color ink(Trouble trouble) {
        return trouble.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    // What happened

    static String said(Moment moment) {
        return switch (moment.what()) {
            case SERVER -> moment.count() == 0 ? t("restarted") : moment.count() == 1 ? t("restarted, 1 came back")
                    : t("restarted, {0} came back", moment.count());
            case MADE -> moment.said().isEmpty() ? Words.context("container", "made") : t("made, {0}", moment.said());
            case STARTED -> by(moment, Words.context("container", "started"), t("started by {0}", moment.said()));
            case ENDED -> moment.count() == 0 ? t("ended by itself") : t("ended, code {0}", moment.count());
            case STOPPED -> by(moment, Words.context("container", "stopped"), t("stopped by {0}", moment.said()));
            case KILLED -> t("killed: out of memory");
            case UNWELL -> t("no longer answers");
            case WELL -> t("answers again");
            case GONE -> by(moment, Words.context("container", "deleted"), t("deleted by {0}", moment.said()));
            case UPDATED -> moment.said();
            case WENT_BACK -> t("back to {0}", moment.said());
            case COPIED -> moment.count() > 0 ? t("data copied, {0}", size(moment.count())) : t("data copied");
            case PUT_BACK -> t("data put back");
            case CHANGED -> moment.said().isEmpty() ? t("changed") : moment.said();
        };
    }

    /** Docker does not know who; what was done from here does. */
    private static String by(Moment moment, String alone, String somebody) {
        return moment.said().isEmpty() ? alone : somebody;
    }

    static Color ink(Moment moment) {
        return moment.grave() ? FineSigns.FAULT : switch (moment.what()) {
            case UPDATED -> FineSigns.VIOLET;
            case MADE, STARTED, WELL, SERVER -> MapSigns.DIM;
            default -> Flow.MUTED;
        };
    }
}
