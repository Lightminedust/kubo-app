package com.kubo.ui.home;

import com.kubo.health.Gauge.Tone;
import com.kubo.i18n.Words;

import java.util.ArrayList;
import java.util.List;

import static com.kubo.i18n.Words.t;

/** What each screen has to tell on the home, one thing after the other, what is wrong first. */
final class Infos {

    private static final int MOST = 4;

    private Infos() {
    }

    static List<Info> of(Place place, Sight sight, Machine machine) {
        if (!sight.known()) {
            return List.of();
        }
        List<Info> all = new ArrayList<>();
        List<Item> items = sight.items();
        String screen = place.screen();
        // A disk that is full says so itself.
        boolean said = place == Place.FILES && sight.trouble() != null && items.stream().anyMatch(one -> one.tone() == sight.trouble().tone());
        if (sight.trouble() != null && !said) {
            all.add(Info.of(sight.trouble().words(), sight.trouble().tone(), sight.trouble().opens()));
        }
        long well = items.stream().filter(one -> one.tone() != Tone.BAD).count();
        switch (place) {
            case NETWORK -> {
                int ports = items.size();
                if (ports > 0) {
                    all.add(count(sight.holds() == null ? ports == 1 ? t("1 port listening") : t("{0} ports listening", ports)
                            : ports == 1 ? t("1 open port") : t("{0} open ports", ports), screen));
                } else if (!sight.count().isEmpty()) {
                    all.add(count(sight.count(), screen));
                }
                if (!sight.wall().isEmpty()) {
                    all.add(new Info(sight.wall(), sight.holds() == null ? t("needs root") : t("firewall") + " " + Words.context("firewall", sight.holds() ? "on" : "off"),
                            "", sight.holds() == null ? Tone.UNKNOWN : sight.holds() ? Tone.GOOD : Tone.BAD, -1, screen));
                }
                if (!machine.down().isEmpty()) {
                    all.add(new Info(machine.down(), t("received"), machine.up() + " " + t("sent"), Tone.GOOD, -1, screen));
                }
            }
            case USERS -> many(all, sight, "1 account", "{0} accounts", screen);
            case KEYS -> many(all, sight, "1 secret", "{0} secrets", screen);
            case SERVERS -> {
                many(all, sight, "1 link", "{0} links", screen);
                items.forEach(one -> all.add(named(one, one.more().replaceFirst("^.*@", ""), screen)));
            }
            case DOCKER -> {
                long running = items.stream().filter(one -> one.opens().startsWith("docker:")).count();
                if (running > 0) {
                    all.add(count(running == 1 ? t("1 container running") : t("{0} containers running", running), screen));
                } else if (!sight.count().isEmpty()) {
                    all.add(count(sight.count(), screen));
                }
                items.stream().filter(one -> !one.opens().startsWith("docker:")).forEach(one -> all.add(new Info("", one.name(), "", Tone.GOOD, -1, screen)));
            }
            case SERVICES, APPS -> {
                if (well > 0) {
                    all.add(new Info(String.valueOf(well), Words.context("action", "running"), "", Tone.GOOD, -1, screen));
                }
            }
            case TASKS -> {
                items.stream().filter(one -> !one.said().isEmpty()).findFirst().ifPresent(one -> all.add(new Info(one.said(), one.name(), "", one.tone(), -1, screen)));
                many(all, sight, "1 planned", "{0} planned", screen);
            }
            case DATABASES -> {
                many(all, sight, "1 database", "{0} databases", screen);
                items.stream().filter(one -> one.tone() != Tone.BAD).forEach(one -> all.add(named(one, one.said(), screen)));
            }
            case FILES -> items.forEach(one -> all.add(Info.of(one.said(), one.tone(), screen).more(one.more()).full(one.share())));
            case GITHUB -> {
                many(all, sight, "1 clone here", "{0} clones here", screen);
                items.stream().filter(one -> !one.said().equals(t("up to date"))).forEach(one -> all.add(Info.of(one.said(), one.tone(), screen).more(one.name())));
            }
        }
        return List.copyOf(all.subList(0, Math.min(MOST, all.size())));
    }

    private static Info count(String words, String screen) {
        return Info.of(words, Tone.GOOD, screen);
    }

    private static Info named(Item one, String words, String screen) {
        return new Info(one.name(), words, "", one.tone(), -1, screen);
    }

    /** How many there are, when that was counted. */
    private static void many(List<Info> all, Sight sight, String one, String several, String screen) {
        if (sight.count().matches("\\d+")) {
            all.add(count(sight.count().equals("1") ? t(one) : t(several, sight.count()), screen));
        }
    }
}
