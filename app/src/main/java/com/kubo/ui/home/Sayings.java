package com.kubo.ui.home;

import com.kubo.health.Finding;
import com.kubo.health.Finding.Severity;
import com.kubo.health.HealthService;
import com.kubo.health.Moment;
import com.kubo.monitor.Pulse;
import com.kubo.monitor.PulseWatch;
import com.kubo.monitor.Usage;
import com.kubo.ui.Figures;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Saying;
import com.kubo.ui.look.Saying.Mood;
import com.kubo.ui.server.ServerPage.Known;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.kubo.i18n.Words.context;
import static com.kubo.i18n.Words.t;

/**
 * What the picture behind the home says of the server: what just happened, what is wrong, and how things are while nothing does. What the
 * desktop shows already is not said again. A click goes where it is looked after.
 */
final class Sayings {

    /** What a click does. */
    interface Acts {

        /** Opens a screen, on one thing of it: "services:nginx". */
        void open(String key);

        /** Opens the page of the server on what repairs this; null for the whole of it. */
        void pick(Finding finding);
    }

    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    /** From this part of all the processors on, who takes it is worth a word. */
    private static final double MUCH = 0.25;

    private Sayings() {
    }

    private static String joined(String... parts) {
        return Stream.of(parts).filter(one -> !one.isBlank()).collect(Collectors.joining(", "));
    }

    // What is wrong

    /** The worst first, as the checks found it, then what the machine has no more room for. */
    static List<Saying> wrong(Known known, Health health, Strain strain, Acts acts) {
        List<Saying> all = new ArrayList<>();
        for (Health.Line line : health.lines()) {
            Finding its = line.finding();
            if (its != null && (its.severity() == Severity.FIX || its.severity() == Severity.LOOK)) {
                // How many there are may change, it is still the same trouble.
                all.add(new Saying("wrong " + its.area() + " " + its.focus() + " " + its.title().replaceAll("\\d+", ""), its.severity() == Severity.FIX ? Mood.FIX
                        : Mood.LOOK, its.title(), its.detail(), () -> acts.pick(its)));
            }
        }
        if (strain.memory() > 0) {
            Usage.Share most = known.shares().stream().max(Comparator.comparingLong(Usage.Share::bytes)).orElse(null);
            all.add(new Saying("memory", Mood.LOOK, t("memory at {0}", Figures.percent(strain.memory())), most == null ? "" : t("{0} has {1} of it", most.name(),
                    Figures.bytes(most.bytes())), () -> opened(known, most, acts)));
        }
        if (strain.busy() != null) {
            Usage.Share most = known.paced() ? known.shares().stream().max(Comparator.comparingDouble(Usage.Share::cpu)).orElse(null) : null;
            all.add(new Saying("processor", Mood.LOOK, t("processor at {0}", Figures.percent(strain.processor())), joined(context("lasting", "for {0}", Figures.lasted(strain.busy())),
                    most == null ? "" : most.name() + " " + Figures.percent(most.cpu() * 100)), () -> opened(known, most, acts)));
        }
        return all;
    }

    private static void opened(Known known, Usage.Share its, Acts acts) {
        String key = its == null ? "" : Sights.screen(known, its);
        if (key.isEmpty()) {
            acts.pick(null);
        } else {
            acts.open(key);
        }
    }

    // How things are

    /**
     * @param pulse   who is signed in, null while that was not read
     * @param written whether the picture has the system and its figures written on it already
     * @param here    where this computer is
     */
    static List<Saying> calm(Known known, Machine machine, Health health, Pulse pulse, boolean written, ZoneId here, Instant now, Acts acts) {
        List<Saying> all = new ArrayList<>();
        if (health.fine()) {
            all.add(new Saying("fine", Mood.CALM, t("all is well"), health.when(), () -> acts.pick(null)));
        }
        HealthService.Aside tasks = known.asides().getOrDefault("tasks", HealthService.Aside.NOTHING);
        tasks.next().stream().filter(one -> !one.system() && one.at().isAfter(now)).min(Comparator.comparing(HealthService.Start::at))
                .ifPresent(one -> all.add(new Saying("task", Mood.CALM, t("next task in {0}", Parts.duration(Math.max(60, one.at().getEpochSecond() - now.getEpochSecond()))),
                        joined(one.task(), tasks.zone() == null ? "" : t("at {0}", CLOCK.format(one.at().atZone(tasks.zone())))), () -> acts.open("tasks:" + one.key()))));
        List<String> others = others(pulse);
        if (!others.isEmpty()) {
            all.add(new Saying("others", Mood.CALM, others.size() == 1 ? t("{0} is signed in too", others.get(0)) : t("{0} others are signed in", others.size()),
                    others.size() == 1 ? "" : String.join(", ", others), () -> acts.open("users")));
        }
        if (!machine.down().isEmpty()) {
            all.add(new Saying("network", Mood.CALM, "↓ " + machine.down() + "  ↑ " + machine.up(), t("network"), () -> acts.open("network")));
        }
        if (!written && known.paced()) {
            known.shares().stream().max(Comparator.comparingDouble(Usage.Share::cpu)).filter(one -> one.cpu() >= MUCH)
                    .ifPresent(one -> all.add(new Saying("most", Mood.CALM, t("{0} takes {1} of the processor", one.name(), Figures.percent(one.cpu() * 100)),
                            t("memory {0}", Figures.bytes(one.bytes())), () -> opened(known, one, acts))));
        }
        if (!written && !machine.facts().isEmpty()) {
            // Its system, then how long it has been up.
            all.add(new Saying("up", Mood.CALM, machine.facts().get(machine.facts().size() - 1), machine.facts().size() < 2 ? "" : machine.facts().get(0), () -> acts.pick(null)));
        }
        if (tasks.zone() != null && !tasks.zone().getRules().getOffset(now).equals(here.getRules().getOffset(now))) {
            all.add(new Saying("clock", Mood.CALM, t("{0} on the server", CLOCK.format(now.atZone(tasks.zone()))), tasks.zone().getId(), () -> acts.pick(null)));
        }
        return all;
    }

    /** The accounts signed in besides this session; its own account counts when it came from somewhere else. */
    private static List<String> others(Pulse pulse) {
        if (pulse == null) {
            return List.of();
        }
        String self = pulse.in().stream().filter(Pulse.Entry::mine).map(Pulse.Entry::user).findFirst().orElse("");
        return pulse.in().stream().filter(one -> !one.mine() && !(one.user().equals(self) && (one.from().isEmpty() || one.from().equals(pulse.here()))))
                .map(Pulse.Entry::user).distinct().toList();
    }

    // What happened

    /** @param at when it was seen */
    static Saying happened(PulseWatch.News news, LocalTime at, Acts acts) {
        List<String> names = news.names().stream().map(one -> one.replaceFirst("\\.service$", "")).toList();
        String one = names.isEmpty() ? "" : names.get(0);
        int count = names.size();
        String when = t("at {0}", CLOCK.format(at));
        String more = joined(count > 1 ? String.join(", ", names) : "", when);
        String key = news.what() + " " + String.join(" ", names) + " " + CLOCK.format(at);
        Runnable service = () -> acts.open(one.isEmpty() || count > 1 ? "services" : "services:" + one);
        Runnable box = () -> acts.open(one.isEmpty() || count > 1 ? "docker" : "docker:" + one);
        return switch (news.what()) {
            case FAILED -> new Saying(key, Mood.FIX, count == 1 ? t("{0} failed", one) : t("{0} services failed", count), more, names, service);
            case RECOVERED -> new Saying(key, Mood.GOOD, count == 1 ? t("{0} is no longer failed", one) : t("{0} services are no longer failed", count), more, names, service);
            case FELL -> new Saying(key, Mood.FIX, count == 1 ? t("{0} stopped", one) : t("{0} containers stopped", count),
                    count == 1 ? joined(t("ended on code {0}", news.code()), when) : more, names, box);
            case KILLED -> new Saying(key, Mood.LOOK, count == 1 ? t("{0} stopped", one) : t("{0} containers stopped", count),
                    joined(count == 1 ? "" : String.join(", ", names), t("ended by force"), when), names, box);
            case ENDED -> new Saying(key, Mood.NEWS, count == 1 ? t("{0} stopped", one) : t("{0} containers stopped", count), more, names, box);
            case RESTARTS -> new Saying(key, Mood.FIX, count == 1 ? t("{0} is restarting", one) : t("{0} containers are restarting", count),
                    count == 1 && news.code() >= 0 ? joined(t("ended on code {0}", news.code()), when) : more, names, box);
            case SICK -> new Saying(key, Mood.LOOK, count == 1 ? t("{0} does not answer", one) : t("{0} containers do not answer", count), more, names, box);
            case RUNS -> new Saying(key, Mood.GOOD, count == 1 ? t("{0} runs again", one) : t("{0} containers run again", count), more, names, box);
            case CAME -> new Saying(key, Mood.NEWS, t("{0} signed in", one), joined(news.from().isEmpty() ? "" : t("from {0}", news.from()), when), () -> acts.open("users:" + one));
            case MEMORY -> new Saying(key, Mood.LOOK, news.code() == 1 ? t("1 program stopped for lack of memory") : t("{0} programs stopped for lack of memory", news.code()),
                    when, () -> acts.pick(null));
        };
    }

    /** What happened before it was looked at. */
    static Saying since(Moment moment, LocalDateTime now, Acts acts) {
        String key = moment.area() + (moment.focus().isEmpty() ? "" : ":" + moment.focus());
        return new Saying("moment " + moment.at() + moment.said(), Mood.NEWS, moment.said(), joined(moment.why(), Figures.when(LocalDateTime.ofInstant(moment.at(),
                ZoneId.systemDefault()), now)), key.isEmpty() ? () -> acts.pick(null) : () -> acts.open(key));
    }

    /** The checks that say more of it. */
    static Set<String> areas(List<PulseWatch.News> news) {
        Set<String> all = new HashSet<>();
        for (PulseWatch.News one : news) {
            switch (one.what()) {
                case FAILED, RECOVERED -> all.add("services");
                case FELL, KILLED, RESTARTS, SICK, ENDED, RUNS -> all.addAll(List.of("machine", "docker"));
                case MEMORY -> all.add("machine");
                case CAME -> { }
            }
        }
        return all;
    }
}
