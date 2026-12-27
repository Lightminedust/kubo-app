package com.kubo.docker;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.BoxTalks;
import com.kubo.model.docker.ContainerStats;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.model.network.Way;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Puts one look after the other: how busy a container is takes two of them, and a page is asked for and answered between two, so who
 * called whom is remembered for as long as the window is open.
 */
public final class BoxBook {

    /** What every program asks of every server: names, the time. It says nothing of any of them. */
    private static final Set<Integer> CHORES = Set.of(53, 67, 68, 123, 546, 547, 5353);
    /** How many looks are kept of how busy each one is. */
    public static final int KEPT = 51;
    /** How many addresses are remembered of what one container called and calls no more. */
    private static final int FAR = 40;

    private record Line(String from, String to, int port) {
    }

    private String key = "";
    private Map<String, BoxFacts> facts = Map.of();
    private Map<String, Pulse.Work> before = Map.of();
    private Pulse.Machine machine = Pulse.Machine.UNKNOWN;
    private final Map<String, ArrayDeque<Double>> busy = new HashMap<>();
    /** Who called whom since the window is open, by their names. */
    private final Set<Line> called = new HashSet<>();
    private final Map<Line, Boolean> away = new LinkedHashMap<>();
    private Around around = Around.NONE;
    private DockerDisk disk = DockerDisk.EMPTY;
    private List<Way> ways = List.of();
    private List<Stack> asleep = List.of();
    private Yard yard = Yard.EMPTY;

    /** What the facts Kubo has are known by, to be given to the next look. */
    public String key() {
        return key;
    }

    public Yard yard() {
        return yard;
    }

    public void around(Around now) {
        around = now;
        again();
    }

    public void disk(DockerDisk now) {
        disk = now;
        again();
    }

    public void ways(List<Way> now) {
        ways = List.copyOf(now);
        again();
    }

    public void asleep(List<Stack> now) {
        asleep = List.copyOf(now);
        again();
    }

    private void again() {
        yard = new Yard(yard.boxes(), yard.machine(), yard.busy(), yard.talks(), around, disk, ways, asleep, yard.at());
    }

    /** How many cores it kept busy at the last looks, the last one now; those before it was seen are not there. */
    public double[] busy(String id) {
        ArrayDeque<Double> its = busy.get(id);
        return its == null ? new double[0] : its.stream().mapToDouble(Double::doubleValue).toArray();
    }

    public Yard take(Pulse look, Instant now) {
        if (look.facts() != null) {
            facts = look.facts();
            key = look.key();
        }
        double cores = -1;
        if (machine.up() > 0 && look.machine().up() > machine.up()) {
            cores = Math.max(0, (look.machine().busy() - machine.busy()) / (look.machine().up() - machine.up()));
        }
        machine = look.machine();
        List<Box> boxes = new ArrayList<>();
        for (DockerContainer container : look.containers()) {
            BoxFacts one = facts.get(container.id());
            DockerContainer told = container;
            Pulse.Work work = look.work().get(container.id());
            if (work != null && container.state().isRunning()) {
                Pulse.Work last = before.get(container.id());
                double share = -1;
                if (last != null && work.at() > last.at()) {
                    share = Math.max(0, (work.cpu() - last.cpu()) / 1e9 / (work.at() - last.at()));
                    ArrayDeque<Double> its = busy.computeIfAbsent(container.id(), any -> new ArrayDeque<>());
                    its.addLast(share);
                    while (its.size() > KEPT) {
                        its.removeFirst();
                    }
                }
                long limit = one == null || one.rights().memory() == 0 ? machine.memory() : one.rights().memory();
                told = container.withStats(new ContainerStats(share < 0 ? Double.NaN : share * 100, work.memory(), limit,
                        limit == 0 ? 0 : 100.0 * work.memory() / limit));
            }
            boxes.add(new Box(told, one == null ? Box.unknown(container) : one));
        }
        before = look.work();
        busy.keySet().retainAll(boxes.stream().map(Box::id).toList());
        yard = new Yard(boxes, machine, cores, look.sockets() == null && !yard.boxes().isEmpty() ? kept(boxes)
                : talks(boxes, look.sockets() == null ? List.of() : look.sockets()), around, disk, ways, asleep, now);
        return yard;
    }

    /** What was known of who calls whom, when it could not be read this time. */
    private BoxTalks kept(Collection<Box> boxes) {
        Set<String> there = new HashSet<>(boxes.stream().map(Box::name).toList());
        BoxTalks last = yard.talks();
        return new BoxTalks(last.calls().stream().filter(call -> there.contains(call.from()) && there.contains(call.to())).toList(),
                last.away().stream().filter(call -> there.contains(call.from())).toList(),
                last.came().stream().filter(one -> there.contains(one.to())).toList());
    }

    private BoxTalks talks(List<Box> boxes, List<Pulse.Socket> sockets) {
        Map<Integer, String> byPid = new HashMap<>();
        Map<String, String> byAddress = new HashMap<>();
        Set<String> here = new HashSet<>(around.addresses());
        Map<Integer, Map.Entry<String, Integer>> published = new HashMap<>();
        for (Box box : boxes) {
            if (box.facts().pid() > 0) {
                byPid.put(box.facts().pid(), box.name());
            }
            box.facts().plugs().forEach(plug -> {
                byAddress.put(plug.address(), box.name());
                byAddress.put(plug.six(), box.name());
                here.add(plug.gateway());
            });
            for (PortMapping port : box.facts().ports()) {
                if (port.isPublished()) {
                    published.put(port.hostPort(), Map.entry(box.name(), port.containerPort()));
                }
            }
        }
        byAddress.remove("");
        here.remove("");
        Map<Line, int[]> calls = new LinkedHashMap<>();
        Map<Line, int[]> far = new LinkedHashMap<>();
        Map<Line, Integer> came = new LinkedHashMap<>();
        for (Pulse.Socket one : sockets) {
            String name = byPid.get(one.pid());
            if (name == null || own(one.address()) || CHORES.contains(one.port())) {
                continue;
            }
            String other = byAddress.get(one.address());
            if (one.in()) {
                // Of two containers, the one that calls says it.
                if (other == null && one.open() > 0) {
                    came.merge(new Line(here.contains(one.address()) ? "" : one.address(), name, one.port()), one.open(), Integer::sum);
                }
                continue;
            }
            int port = one.port();
            boolean server = other == null && here.contains(one.address());
            if (server && published.containsKey(port)) {
                // By the address of the server, to a port another container publishes: it is that one it calls.
                other = published.get(port).getKey();
                port = published.get(port).getValue();
            }
            if (other != null && !other.equals(name)) {
                add(calls, new Line(name, other, port), one);
            } else if (other == null) {
                Line way = new Line(name, one.address(), port);
                add(far, way, one);
                away.remove(way);
                away.put(way, server);
            }
        }
        called.addAll(calls.keySet());
        Set<String> there = new HashSet<>(boxes.stream().map(Box::name).toList());
        called.removeIf(call -> !there.contains(call.from()) || !there.contains(call.to()));
        away.keySet().removeIf(call -> !there.contains(call.from()));
        forget(far.keySet());
        List<BoxTalks.Call> told = new ArrayList<>();
        called.forEach(call -> {
            int[] open = calls.getOrDefault(call, new int[2]);
            told.add(new BoxTalks.Call(call.from(), call.to(), call.port(), open[0], open[1]));
        });
        for (Box box : boxes) {
            for (String need : box.facts().place().needs()) {
                for (Box other : boxes) {
                    if (other.stack().equals(box.stack()) && other.container().service().equals(need)
                            && told.stream().noneMatch(call -> call.from().equals(box.name()) && call.to().equals(other.name()))) {
                        told.add(new BoxTalks.Call(box.name(), other.name(), 0, 0, 0));
                    }
                }
            }
        }
        told.sort(Comparator.comparing(BoxTalks.Call::from).thenComparing(BoxTalks.Call::to).thenComparing(BoxTalks.Call::port));
        List<BoxTalks.Away> out = new ArrayList<>();
        away.forEach((way, server) -> {
            int[] open = far.getOrDefault(way, new int[2]);
            out.add(new BoxTalks.Away(way.from(), way.to(), way.port(), server, open[0], open[1]));
        });
        out.sort(Comparator.comparing(BoxTalks.Away::from).thenComparing(Comparator.comparingInt(BoxTalks.Away::open).reversed())
                .thenComparing(BoxTalks.Away::address).thenComparing(BoxTalks.Away::port));
        List<BoxTalks.Came> visits = new ArrayList<>();
        came.forEach((way, open) -> visits.add(new BoxTalks.Came(way.to(), way.from(), way.port(), open)));
        visits.sort(Comparator.comparing(BoxTalks.Came::to).thenComparing(Comparator.comparingInt(BoxTalks.Came::open).reversed())
                .thenComparing(BoxTalks.Came::address));
        return new BoxTalks(told, out, visits);
    }

    private static void add(Map<Line, int[]> all, Line way, Pulse.Socket one) {
        int[] open = all.computeIfAbsent(way, any -> new int[2]);
        open[0] += one.open();
        open[1] += one.waiting();
    }

    /** Of what a container called and calls no more, the last ones: some call a thousand addresses in an hour. */
    private void forget(Set<Line> now) {
        Map<String, Integer> kept = new HashMap<>();
        List<Line> all = new ArrayList<>(away.keySet());
        for (int i = all.size() - 1; i >= 0; i--) {
            Line way = all.get(i);
            if (!now.contains(way) && kept.merge(way.from(), 1, Integer::sum) > FAR) {
                away.remove(way);
            }
        }
    }

    /** It talks to itself. */
    private static boolean own(String address) {
        return address.startsWith("127.") || address.equals("::1") || address.equals("0.0.0.0") || address.equals("::");
    }
}
