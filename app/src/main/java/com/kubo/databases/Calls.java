package com.kubo.databases;

import com.kubo.databases.Store.Kind;
import com.kubo.databases.Store.Where;
import com.kubo.databases.StoreCommands.Box;
import com.kubo.databases.StoreCommands.Found;
import com.kubo.model.network.Connection;
import com.kubo.network.TalkCommands;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Who is connected to each database now, and which databases elsewhere the programs of this server call.
 *
 * @param to  by the key of the store, those with the most connections first
 * @param far the databases that are not on this server, with those that call them
 */
public record Calls(Map<String, List<Caller>> to, List<Far> far) {

    public static final Calls NONE = new Calls(Map.of(), List.of());

    /** What somebody is. */
    public enum Who {
        CONTAINER, PROGRAM,
        /** Another machine. */
        AWAY
    }

    /**
     * One that calls.
     *
     * @param name    its container, its program or its address
     * @param called  the same without what everything around it has in common
     * @param address where it calls from, as the database sees it
     */
    public record Caller(Who who, String name, String called, String project, String address, int count) {
    }

    /** @param kind what usually answers on that port */
    public record Far(Kind kind, String address, int port, List<Caller> callers) {
        public Far {
            callers = List.copyOf(callers);
        }
    }

    /** The programs one is asked with. */
    private static final Set<String> CLIENTS = Set.of("psql", "mysql", "mariadb");
    private static final Map<Integer, Kind> USUAL = Map.of(5432, Kind.POSTGRES, 6432, Kind.POSTGRES, 25060, Kind.POSTGRES, 3306, Kind.MYSQL,
            6379, Kind.REDIS, 6380, Kind.REDIS, 27017, Kind.MONGO);

    public Calls {
        to = Map.copyOf(to);
        far = List.copyOf(far);
    }

    public List<Caller> of(Store store) {
        return to.getOrDefault(store.key(), List.of());
    }

    /** @param own how many of the lines are Kubo's, which come out of the server's SSH: by the key of a store, or ":" and the port of a far one */
    public static Calls of(Found found, TalkCommands.Read read, Map<String, Integer> own) {
        Map<String, Box> places = new LinkedHashMap<>();
        Map<String, Box> names = new LinkedHashMap<>();
        for (Box box : found.boxes()) {
            box.addresses().forEach(address -> places.put(address, box));
            names.put(box.name(), box);
        }
        List<String> gates = places.keySet().stream().filter(one -> one.contains(".")).map(one -> one.substring(0, one.lastIndexOf('.')) + ".1")
                .distinct().toList();
        Map<String, List<Caller>> all = new LinkedHashMap<>();
        for (Store store : found.stores()) {
            Map<String, Caller> its = new LinkedHashMap<>();
            if (store.docker()) {
                read.boxes().stream().filter(box -> box.name().equals(store.name())).flatMap(box -> box.lines().stream())
                        .filter(line -> line.in() && line.port() == store.port() && line.count() > 0)
                        .forEach(line -> add(its, who(line.address(), places, gates, found.own()), line.count()));
            } else {
                for (Connection one : read.connections()) {
                    if (!one.inbound() || one.localPort() != store.port()) {
                        continue;
                    }
                    String from = plain(one.remoteAddress());
                    if (local(from, found.own())) {
                        // The other end of the same line says which program holds it.
                        read.connections().stream().filter(other -> !other.inbound() && other.localPort() == one.remotePort()
                                && other.remotePort() == store.port()).findFirst().ifPresent(other -> add(its, new Caller(Who.PROGRAM, other.named()
                                ? other.process() : "", other.named() ? other.process() : "", "", from, 1), 1));
                    } else {
                        add(its, who(from, places, gates, found.own()), 1);
                    }
                }
            }
            less(its, own.getOrDefault(store.key(), 0), Set.of());
            List<Caller> most = new ArrayList<>(its.values());
            most.sort(Comparator.comparingInt(Caller::count).reversed().thenComparing(Caller::called));
            all.put(store.key(), most);
        }
        return new Calls(all, far(found, read, places, gates, names, own));
    }

    private static List<Far> far(Found found, TalkCommands.Read read, Map<String, Box> places, List<String> gates, Map<String, Box> names,
            Map<String, Integer> own) {
        record Place(String address, int port) {
        }
        Map<Place, Map<String, Caller>> far = new LinkedHashMap<>();
        for (TalkCommands.Box box : read.boxes()) {
            Box its = names.get(box.name());
            for (TalkCommands.Line line : box.lines()) {
                String to = plain(line.address());
                if (line.in() || !USUAL.containsKey(line.port()) || line.count() == 0 || places.containsKey(to) || gates.contains(to)
                        || local(to, found.own())) {
                    continue;
                }
                add(far.computeIfAbsent(new Place(to, line.port()), key -> new LinkedHashMap<>()), new Caller(Who.CONTAINER, box.name(),
                        its == null ? box.name() : its.called(), its == null ? "" : its.project(), "", line.count()), line.count());
            }
        }
        for (Connection one : read.connections()) {
            String to = plain(one.remoteAddress());
            if (one.inbound() || !USUAL.containsKey(one.remotePort()) || places.containsKey(to) || local(to, found.own())) {
                continue;
            }
            add(far.computeIfAbsent(new Place(to, one.remotePort()), key -> new LinkedHashMap<>()),
                    new Caller(Who.PROGRAM, one.process(), one.process(),
                    "", "", 1), 1);
        }
        List<Far> all = new ArrayList<>();
        // One that is elsewhere is asked with a client of the server, or of a database in a container.
        Set<String> asking = found.stores().stream().map(Store::name).collect(Collectors.toSet());
        far.forEach((place, callers) -> less(callers, own.getOrDefault(":" + place.port(), 0), asking));
        far.values().removeIf(Map::isEmpty);
        far.forEach((place, callers) -> all.add(new Far(USUAL.get(place.port()), place.address(), place.port(), new ArrayList<>(callers.values()))));
        return all;
    }

    private static Caller who(String address, Map<String, Box> places, List<String> gates, List<String> own) {
        String its = plain(address);
        Box box = places.get(its);
        if (box != null) {
            return new Caller(Who.CONTAINER, box.name(), box.called(), box.project(), its, 0);
        }
        return gates.contains(its) || local(its, own) ? new Caller(Who.PROGRAM, "", "", "", its, 0) : new Caller(Who.AWAY, its, its, "", its, 0);
    }

    /** Takes that many lines off those that come from the server's SSH, from a client, or from a program that is not known. */
    private static void less(Map<String, Caller> all, int own, Set<String> asking) {
        int rest = own;
        for (Map.Entry<String, Caller> one : List.copyOf(all.entrySet())) {
            Caller its = one.getValue();
            if (rest > 0 && (its.who() == Who.PROGRAM && (its.name().isEmpty() || its.name().startsWith("sshd") || CLIENTS.contains(its.name()))
                    || its.who() == Who.CONTAINER && asking.contains(its.name()))) {
                int left = Math.max(0, its.count() - rest);
                rest -= its.count() - left;
                if (left == 0) {
                    all.remove(one.getKey());
                } else {
                    all.put(one.getKey(), new Caller(its.who(), its.name(), its.called(), its.project(), its.address(), left));
                }
            }
        }
    }

    private static void add(Map<String, Caller> all, Caller one, int count) {
        all.merge(one.who() + " " + one.name(), new Caller(one.who(), one.name(), one.called(), one.project(), one.address(), count),
                (was, now) -> new Caller(was.who(), was.name(), was.called(), was.project(), was.address(), was.count() + count));
    }

    /** An address of the old kind written as one of the new kind is the old one. */
    static String plain(String address) {
        String its = address.replaceAll("^\\[|]$", "");
        return its.toLowerCase().startsWith("::ffff:") && its.contains(".") ? its.substring(7) : its;
    }

    private static boolean local(String address, List<String> own) {
        return address.startsWith("127.") || address.equals("::1") || own.contains(address);
    }

    /** Whether this store is one of the server's own, reached by its published port, rather than one elsewhere. */
    public static boolean here(Store store) {
        return store.where() != Where.OUTSIDE;
    }
}
