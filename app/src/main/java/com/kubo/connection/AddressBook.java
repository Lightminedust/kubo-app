package com.kubo.connection;

import com.kubo.connection.ssh.SshTarget;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** The addresses that go on from what is typed: the servers that are known, and the accounts used on them. */
public final class AddressBook {

    /**
     * @param id    what the page calls it
     * @param title its name, empty when it has none but its address
     * @param user  empty when only the machine is known
     */
    public record Known(String id, String title, String user, String host, int port) {
    }

    /** @param id the server it is; empty when it is an address to sign in to for the first time */
    public record Offer(String id, String address, String title) {
    }

    private static final Pattern IPV4 = Pattern.compile("(\\d{1,3}\\.){3}\\d{1,3}");
    private static final Pattern DIGITS = Pattern.compile("[\\d.]*");

    private static final int IN_NAME = 3;
    private static final int IN_ADDRESS = 4;
    /** Added for another account than the one that is kept. */
    private static final int OTHER = 10;

    private AddressBook() {
    }

    /**
     * The best first.
     *
     * @param caret where one is in it: before the "@" of an address, it is the account that is looked for
     */
    public static List<Offer> offers(String typed, int caret, List<Known> known) {
        String its = typed.strip().toLowerCase(Locale.ROOT);
        if (its.chars().anyMatch(Character::isWhitespace)) {
            return List.of();
        }
        int at = its.lastIndexOf('@');
        String user = at < 0 ? "" : its.substring(0, at);
        String place = at < 0 ? its : its.substring(at + 1);
        if (at >= 0 && !place.isEmpty() && caret <= typed.indexOf('@')) {
            return accounts(user, typed.strip().substring(at + 1), known);
        }
        Map<String, Ranked> all = new LinkedHashMap<>();
        for (Known one : known) {
            // Whose account it is comes from what is typed; its case is kept.
            String as = at > 0 ? typed.strip().substring(0, at) : one.user();
            boolean same = one.user().equalsIgnoreCase(as) && !one.user().isEmpty();
            int rank = at < 0 ? free(its, one) : place(place, one);
            if (rank < 0) {
                continue;
            }
            if (at > 0 && !same) {
                rank += OTHER;
            }
            String address = address(same ? one.user() : as, one, place);
            Offer offer = new Offer(at > 0 && !same ? "" : one.id(), address, one.title());
            Ranked before = all.get(address);
            if (before == null || before.offer().id().isEmpty() && !offer.id().isEmpty()) {
                all.put(address, new Ranked(rank, offer));
            }
        }
        // What only holds it somewhere is of use when nothing begins with it: "10" is not meant for "203.0.113.10".
        int best = all.values().stream().mapToInt(one -> one.rank() % OTHER).min().orElse(0);
        int least = best < IN_NAME ? IN_NAME - 1 : best;
        return all.values().stream().filter(one -> one.rank() % OTHER <= least).sorted(Comparator.comparingInt(Ranked::rank)).map(Ranked::offer)
                .toList();
    }

    /** What is left to type to have it, empty when it does not begin like it. */
    public static String rest(String typed, Offer offer) {
        return offer.address().toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT)) ? offer.address().substring(typed.length()) : "";
    }

    /** Whether it can be connected to as it is typed: an address cut short, like "alex@203.0", cannot. */
    public static boolean whole(String typed) {
        try {
            String host = SshTarget.parse(typed).host();
            return IPV4.matcher(host).matches() || !DIGITS.matcher(host).matches();
        } catch (IllegalArgumentException notYet) {
            return false;
        }
    }

    /** Whether nothing can follow it: the four numbers of an address. "10.0.0.1" is not the beginning of "10.0.0.12". */
    public static boolean ended(String typed) {
        try {
            return IPV4.matcher(SshTarget.parse(typed).host()).matches();
        } catch (IllegalArgumentException notYet) {
            return false;
        }
    }

    private record Ranked(int rank, Offer offer) {
    }

    /** The accounts known on any server, for the machine that is already typed. */
    private static List<Offer> accounts(String user, String place, List<Known> known) {
        List<Offer> all = new ArrayList<>();
        for (Known one : known) {
            if (one.user().isEmpty() || !one.user().toLowerCase(Locale.ROOT).startsWith(user)) {
                continue;
            }
            boolean its = place(one).equalsIgnoreCase(place) || (one.host() + ":" + one.port()).equalsIgnoreCase(place);
            Offer offer = new Offer(its ? one.id() : "", one.user() + "@" + place, its ? one.title() : "");
            all.removeIf(before -> before.address().equals(offer.address()) && before.id().isEmpty());
            if (all.stream().noneMatch(before -> before.address().equals(offer.address()))) {
                all.add(its ? 0 : all.size(), offer);
            }
        }
        return List.copyOf(all);
    }

    /** Nothing but a beginning: of an account, a machine or a name. */
    private static int free(String its, Known one) {
        if (one.user().toLowerCase(Locale.ROOT).startsWith(its)) {
            return 0;
        }
        return place(its, one);
    }

    private static int place(String its, Known one) {
        String place = place(one).toLowerCase(Locale.ROOT);
        String whole = place.endsWith(":" + one.port()) ? place : place + ":" + one.port();
        String title = one.title().toLowerCase(Locale.ROOT);
        if (whole.startsWith(its)) {
            return place.equals(its) || whole.equals(its) ? 0 : 1;
        }
        if (title.startsWith(its)) {
            return 2;
        }
        return its.length() < 2 ? -1 : title.contains(its) ? IN_NAME : whole.contains(its) ? IN_ADDRESS : -1;
    }

    /** The usual port is not said, unless it is being typed. */
    private static String address(String user, Known one, String typed) {
        String place = place(one);
        String whole = one.port() == SshTarget.DEFAULT_PORT ? place + ":" + one.port() : place;
        String its = place.length() < typed.length() && whole.toLowerCase(Locale.ROOT).startsWith(typed) ? whole : place;
        return user.isEmpty() ? its : user + "@" + its;
    }

    private static String place(Known one) {
        String host = one.host().indexOf(':') >= 0 ? "[" + one.host() + "]" : one.host();
        return one.port() == SshTarget.DEFAULT_PORT ? host : host + ":" + one.port();
    }
}
