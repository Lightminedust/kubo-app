package com.kubo.trust;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Who can enter where across this PC and the servers of the session: every door is matched, by its key's
 * fingerprint, to whoever holds the private half. A door whose key nobody known holds is a stranger's: someone
 * outside what Kubo sees can use it.
 *
 * <p>Built from what each place said and nothing else: a server that was not read has no doors here, and is not
 * said to have none.
 */
public final class TrustGraph {

    /**
     * Where keys are held and doors are kept: this PC, or a server of the session.
     *
     * @param read           what the server said, or null for this PC and for a server that was not read
     * @param held           this PC's keys; empty for a server, whose keys are in what it said
     * @param sessionAccount the account the session signed in as there, or empty
     * @param sessionKey     the fingerprint of the key it signed in with, or empty
     * @param state          why a server was not read, untranslated, or empty
     */
    public record Place(String id, String name, boolean pc, ServerTrust read, List<Held> held,
                        String sessionAccount, String sessionKey, String state) {

        public Place {
            Objects.requireNonNull(id, "id");
            name = name == null ? "" : name;
            held = List.copyOf(held);
            sessionAccount = sessionAccount == null ? "" : sessionAccount;
            sessionKey = sessionKey == null ? "" : sessionKey;
            state = state == null ? "" : state;
        }

        public static Place pc(List<Held> keys) {
            return new Place(PC, "", true, null, keys, "", "", "");
        }

        /** The keys held here. */
        public List<Held> keys() {
            return pc ? held : read == null ? List.of() : read.held();
        }
    }

    public static final String PC = "pc";

    public enum Kind { PC, ACCOUNT, STRANGER }

    /**
     * Something keys come from: one key of this PC, an account of a server with the keys it holds, or one key
     * nobody known holds.
     *
     * @param name        the key's label on this PC, the account on a server, the key's label for a stranger
     * @param keys        the keys it holds; none for a stranger
     * @param fingerprint the stranger's key; empty otherwise
     */
    public record Holder(Kind kind, String place, String name, List<Held> keys, String fingerprint) {

        public Holder {
            keys = List.copyOf(keys);
            fingerprint = fingerprint == null ? "" : fingerprint;
        }

        public String id() {
            return kind + "|" + place + "|" + (kind == Kind.STRANGER ? fingerprint : name);
        }
    }

    /** An account with doors, and how far it reaches once someone is in. */
    public record Entry(String place, String account, Power power, List<Door> doors) {

        public Entry {
            doors = List.copyOf(doors);
        }

        public String id() {
            return place + "|" + account;
        }
    }

    /**
     * A way in: the doors of one account that one holder's keys open.
     *
     * @param keys the holder's keys that open them; none for a stranger
     * @param shut why sshd keeps every one of them shut, empty when one at least opens, null when sshd was not read
     */
    public record Way(Holder from, Entry to, List<Door> doors, List<Held> keys, String shut) {

        public Way {
            doors = List.copyOf(doors);
            keys = List.copyOf(keys);
        }

        /** True unless sshd was read and keeps every door of it shut. */
        public boolean open() {
            return shut == null || shut.isEmpty();
        }
    }

    private final List<Place> places;
    private final List<Holder> holders;
    private final List<Entry> entries;
    private final List<Way> ways;

    private TrustGraph(List<Place> places, List<Holder> holders, List<Entry> entries, List<Way> ways) {
        this.places = List.copyOf(places);
        this.holders = List.copyOf(holders);
        this.entries = List.copyOf(entries);
        this.ways = List.copyOf(ways);
    }

    public static final TrustGraph EMPTY = new TrustGraph(List.of(), List.of(), List.of(), List.of());

    public List<Place> places() {
        return places;
    }

    /** Whoever opens a door somewhere: this PC's keys first, then each server's accounts, strangers last. */
    public List<Holder> holders() {
        return holders;
    }

    /** Every account with doors, each server's in turn, the ones that reach root first. */
    public List<Entry> entries() {
        return entries;
    }

    public List<Way> ways() {
        return ways;
    }

    public Place place(String id) {
        return places.stream().filter(place -> place.id().equals(id)).findFirst().orElse(null);
    }

    public List<Way> from(Holder holder) {
        return ways.stream().filter(way -> way.from().id().equals(holder.id())).toList();
    }

    public List<Way> into(Entry entry) {
        return ways.stream().filter(way -> way.to().id().equals(entry.id())).toList();
    }

    /** The holders whose keys open this door; empty when nobody known holds it. */
    public List<Holder> holdersOf(Door door, String place) {
        return ways.stream().filter(way -> way.to().place().equals(place) && way.doors().contains(door)
                && way.from().kind() != Kind.STRANGER).map(Way::from).distinct().toList();
    }

    /** True when the session itself signed in through this door. */
    public boolean sessionDoor(Door door, String place) {
        Place there = place(place);
        return there != null && !there.sessionKey().isEmpty() && there.sessionAccount().equals(door.account())
                && there.sessionKey().equals(door.fingerprint());
    }

    /** The keys held at a place that open nothing known. */
    public List<Held> idle(Place place) {
        Set<String> used = new LinkedHashSet<>();
        for (Way way : ways) {
            if (way.from().place().equals(place.id())) {
                way.keys().forEach(key -> used.add(key.file()));
            }
        }
        return place.keys().stream().filter(key -> !used.contains(key.file())).toList();
    }

    /** The ways that end in root. */
    public long rootWays() {
        return ways.stream().filter(way -> way.to().power().root() && way.open()).count();
    }

    /** Matches every door with whoever holds its key. */
    public static TrustGraph of(List<Place> places) {
        Map<String, List<Located>> byPrint = new LinkedHashMap<>();
        for (Place place : places) {
            for (Held key : place.keys()) {
                if (!key.fingerprint().isEmpty()) {
                    byPrint.computeIfAbsent(key.fingerprint(), print -> new ArrayList<>()).add(new Located(place, key));
                }
            }
        }

        List<Entry> entries = new ArrayList<>();
        for (Place place : places) {
            if (place.pc() || place.read() == null) {
                continue;
            }
            Map<String, List<Door>> byAccount = new LinkedHashMap<>();
            for (Door door : place.read().doors()) {
                byAccount.computeIfAbsent(door.account(), account -> new ArrayList<>()).add(door);
            }
            List<Entry> here = new ArrayList<>();
            byAccount.forEach((account, doors) -> here.add(new Entry(place.id(), account,
                    place.read().power(account), doors)));
            here.sort(Comparator.comparing((Entry entry) -> entry.power().ordinal()).thenComparing(Entry::account));
            entries.addAll(here);
        }

        Map<String, Holder> holders = new LinkedHashMap<>();
        Map<String, Building> building = new LinkedHashMap<>();
        for (Entry entry : entries) {
            Place place = placeOf(places, entry.place());
            for (Door door : entry.doors()) {
                List<Located> found = byPrint.getOrDefault(door.fingerprint(), List.of());
                if (found.isEmpty()) {
                    Holder stranger = holders.computeIfAbsent(Kind.STRANGER + "|" + door.fingerprint(),
                            id -> new Holder(Kind.STRANGER, "", door.key().label(), List.of(), door.fingerprint()));
                    building.computeIfAbsent(stranger.id() + ">" + entry.id(), id -> new Building(stranger, entry))
                            .add(door, null);
                    continue;
                }
                for (Located one : found) {
                    Holder holder = holderOf(holders, one);
                    building.computeIfAbsent(holder.id() + ">" + entry.id(), id -> new Building(holder, entry))
                            .add(door, one.key());
                }
            }
        }

        List<Holder> ordered = new ArrayList<>(holders.values());
        ordered.sort(Comparator.comparing((Holder holder) -> rank(places, holder)).thenComparing(Holder::name));
        List<Way> ways = new ArrayList<>();
        for (Building one : building.values()) {
            ways.add(one.way(placeOf(places, one.entry.place())));
        }
        ways.sort(Comparator.comparing((Way way) -> ordered.indexOf(way.from()))
                .thenComparing(way -> entries.indexOf(way.to())));
        return new TrustGraph(places, ordered, entries, ways);
    }

    private static Holder holderOf(Map<String, Holder> holders, Located one) {
        if (one.place().pc()) {
            Holder holder = new Holder(Kind.PC, PC, one.key().label(), List.of(one.key()), "");
            return holders.computeIfAbsent(holder.id(), id -> holder);
        }
        List<Held> theirs = one.place().keys().stream()
                .filter(key -> key.account().equals(one.key().account())).toList();
        Holder holder = new Holder(Kind.ACCOUNT, one.place().id(), one.key().account(), theirs, "");
        return holders.computeIfAbsent(holder.id(), id -> holder);
    }

    /** This PC first, then the servers in the session's order, then the strangers. */
    private static int rank(List<Place> places, Holder holder) {
        if (holder.kind() == Kind.STRANGER) {
            return Integer.MAX_VALUE;
        }
        for (int i = 0; i < places.size(); i++) {
            if (places.get(i).id().equals(holder.place())) {
                return i;
            }
        }
        return Integer.MAX_VALUE - 1;
    }

    private static Place placeOf(List<Place> places, String id) {
        return places.stream().filter(place -> place.id().equals(id)).findFirst().orElseThrow();
    }

    private record Located(Place place, Held key) {
    }

    private static final class Building {
        private final Holder holder;
        private final Entry entry;
        private final Set<Door> doors = new LinkedHashSet<>();
        private final Set<Held> keys = new LinkedHashSet<>();

        Building(Holder holder, Entry entry) {
            this.holder = holder;
            this.entry = entry;
        }

        void add(Door door, Held key) {
            doors.add(door);
            if (key != null) {
                keys.add(key);
            }
        }

        Way way(Place place) {
            String shut = null;
            boolean unknown = false;
            boolean opens = false;
            for (Door door : doors) {
                String why = place.read().shutBySshd(door);
                if (why == null) {
                    unknown = true;
                } else if (why.isEmpty()) {
                    opens = true;
                } else if (shut == null) {
                    shut = why;
                }
            }
            String verdict = opens ? "" : unknown ? null : shut;
            return new Way(holder, entry, List.copyOf(doors), List.copyOf(keys), verdict);
        }
    }
}
