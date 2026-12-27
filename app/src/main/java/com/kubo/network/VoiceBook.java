package com.kubo.network;

import com.kubo.model.network.Program;
import com.kubo.model.network.Voice;
import com.kubo.model.network.Voice.Beat;
import com.kubo.model.network.Voice.Between;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * What each conversation said in the last minute, put together from one listening after the other: the kernel only says
 * how much went through a connection since it opened, so it takes two of them to know how much goes through it now.
 *
 * <p>What was heard is kept when somebody looks at another port and comes back within the minute.
 */
final class VoiceBook {

    /** Two listenings further apart than this are not one after the other, in seconds. */
    private static final double APART = 20;
    private static final int MINUTE = Voice.BEATS * Voice.STEP;
    /** What is left of a container's traffic once the others' is taken away is nothing under that part of it. */
    private static final double TRIFLE = 0.02;

    /** One conversation. */
    private static final class Story {

        /** By step since the server started: what was asked, what was answered, for how many seconds that is known. */
        private final Map<Long, double[]> steps = new HashMap<>();
        /** When each of its connections was last seen open. */
        private final Map<Ends, Double> met = new HashMap<>();
        private int[] over = new int[Voice.BEATS];
        private int open;
        private double quiet;

        private void met(Ends ends, double now, double silent) {
            open++;
            met.put(ends, now);
            quiet = silent < 0 ? quiet : quiet < 0 ? silent : Math.min(quiet, silent);
        }

        /** Shares something that went through between two moments among the steps they span. */
        private void add(int what, double much, double from, double to) {
            for (long step = step(from); step <= step(to) && to > from; step++) {
                double shared = Math.min(to, (step + 1) * (double) Voice.STEP) - Math.max(from, step * (double) Voice.STEP);
                if (shared > 0) {
                    steps.computeIfAbsent(step, any -> new double[3])[what] += much * shared / (to - from);
                }
            }
        }

        private void forget(double now) {
            open = 0;
            quiet = -1;
            over = new int[Voice.BEATS];
            met.values().removeIf(seen -> seen > now || seen < now - MINUTE);
            steps.keySet().removeIf(step -> step > step(now) || step < step(now) - Voice.BEATS);
        }

        private boolean silent() {
            return met.isEmpty() && Arrays.stream(over).allMatch(ended -> ended == 0);
        }

        private Voice told(double now) {
            List<Beat> beats = new ArrayList<>();
            // The step that is going on is not over: it is drawn with the next listening.
            for (int ago = Voice.BEATS; ago > 0; ago--) {
                double[] one = steps.get(step(now) - ago);
                int ended = over[ago - 1];
                beats.add(one == null || one[2] < Voice.STEP / 2.0 ? new Beat(Beat.UNHEARD.asked(), Beat.UNHEARD.answered(),
                        ended) : new Beat(one[0] / one[2], one[1] / one[2], ended));
            }
            return new Voice(open, met.size(), beats, quiet);
        }
    }

    private record Ends(String here, int herePort, String there, int therePort) {
    }

    /** What a container received and sent since the last time, and whoever it was connected with in the meantime. */
    private record Room(Program self, double received, double sent, Set<Between> with) {
    }

    private final Map<Between, Story> stories = new HashMap<>();
    private double last = -1;
    /** What the last listening was about, and what it found. */
    private Set<Integer> listened = Set.of();
    private Map<Ends, VoiceCommands.Line> lines = Map.of();
    private Map<Integer, VoiceCommands.Box> boxes = Map.of();

    private static long step(double at) {
        return (long) Math.floor(at / Voice.STEP);
    }

    /** One listening beside the one before it. */
    private final class Listening {

        private final VoiceCommands.Heard heard;
        private final Set<Integer> ports;
        private final TalkBook.Ears ears;
        private final double now;
        private final Map<Ends, VoiceCommands.Line> open = new HashMap<>();
        private final Map<Integer, VoiceCommands.Box> inside;
        /** What was asked and what was answered since the last time, where that is known. */
        private final Map<Between, double[]> through = new HashMap<>();
        /** Whoever was connected since, whether that is known or not. */
        private final Set<Between> met = new HashSet<>();

        Listening(VoiceCommands.Heard heard, Set<Integer> ports, TalkBook.Ears ears, double now) {
            this.heard = heard;
            this.ports = ports.stream().filter(port -> !heard.crowd().containsKey(port)).collect(Collectors.toSet());
            this.ears = ears;
            this.now = now;
            this.inside = heard.boxes().stream().filter(box -> ears.box(box.pid()) != null)
                    .collect(Collectors.toMap(VoiceCommands.Box::pid, Function.identity()));
        }

        /** What the server says of its own connections. */
        private void server() {
            Set<Between> vague = new HashSet<>();
            for (VoiceCommands.Line line : heard.open()) {
                Ends ends = new Ends(line.here(), line.herePort(), line.there(), line.therePort());
                open.put(ends, line);
                ears.of(line).ifPresent(one -> {
                    story(one).met(ends, now, line.quiet());
                    met.add(one);
                    VoiceCommands.Line was = lines.get(ends);
                    if (line.sent() < 0 || line.received() < 0 || was == null && !listened.contains(one.port())) {
                        vague.add(one);
                        return;
                    }
                    // One that opened since the last time said all it said since.
                    double sent = Math.max(0, line.sent() - (was == null ? 0 : was.sent()));
                    double received = Math.max(0, line.received() - (was == null ? 0 : was.received()));
                    boolean came = ears.came(line);
                    through.merge(one, new double[]{came ? received : sent, came ? sent : received},
                            (some, more) -> new double[]{some[0] + more[0], some[1] + more[1]});
                });
            }
            through.keySet().removeAll(vague);
            heard.over().forEach(over -> ears.of(over).ifPresent(one -> ended(one, over)));
        }

        private void ended(Between one, VoiceCommands.Over over) {
            Story story = story(one);
            over.beats().forEach((ago, count) -> story.over[Math.min(Voice.BEATS - 1, Math.max(0, ago))] += count);
            if (since(over)) {
                met.add(one);
            }
        }

        private boolean since(VoiceCommands.Over over) {
            return over.beats().keySet().stream().anyMatch(ago -> ago * Voice.STEP <= now - last);
        }

        /** What the containers say of theirs. */
        private void containers() {
            // A connection may be heard at both of its ends: it is counted at one, the server's first.
            Set<Between> counted = met.stream().filter(one -> one.from() != null).collect(Collectors.toSet());
            for (boolean in : new boolean[]{false, true}) {
                Set<Between> here = new HashSet<>();
                inside.forEach((pid, box) -> box.open().stream().filter(line -> line.in() == in).forEach(line ->
                        of(pid, line.in(), line.port(), line.there()).ifPresent(one -> {
                            met.add(one);
                            if (!counted.contains(one)) {
                                here.add(one);
                                story(one).met(new Ends(line.here(), line.herePort(), line.there(), line.therePort()), now,
                                        -1);
                            }
                            if (one.from() == null) {
                                // Some visitors come through Docker's proxy, on the server, and these did not.
                                through.remove(one);
                            }
                        })));
                counted.addAll(here);
            }
            inside.forEach((pid, box) -> box.over().forEach(over -> of(pid, over.in(), over.port(), over.there())
                    .ifPresent(one -> ended(one, over))));
            share(inside.values().stream().map(this::room).filter(Objects::nonNull).toList());
        }

        /** Nothing for what never leaves the container, and for what the server says itself. */
        private Optional<Between> of(int pid, boolean in, int port, String there) {
            return ears.itself(there) || in && ears.server(there) ? Optional.empty()
                    : ears.of(ears.box(pid), in, port, there);
        }

        /** Null when there is no telling with whom it was that it talked. */
        private Room room(VoiceCommands.Box box) {
            VoiceCommands.Box was = boxes.get(box.pid());
            Program self = ears.box(box.pid());
            if (was == null || !box.counted() || !was.counted() || !box.crowd().isEmpty() || !was.crowd().isEmpty()) {
                return null;
            }
            List<VoiceCommands.Over> all = new ArrayList<>(box.over().stream().filter(this::since).toList());
            for (VoiceCommands.Box one : List.of(was, box)) {
                one.open().forEach(line -> all.add(new VoiceCommands.Over(line.in(), line.port(), line.there(), Map.of())));
            }
            Set<Between> with = new HashSet<>();
            for (VoiceCommands.Over one : all) {
                if (ears.itself(one.there())) {
                    continue;
                }
                int port = one.in() ? ears.port(self, one.port()) : one.port();
                List<Between> who = one.in() && ears.server(one.there()) ? !ports.contains(port) ? List.of() : met.stream()
                        .filter(other -> self.equals(other.to()) && other.port() == port && !ears.inside(new Between(
                                other.from(), null, 0, null))).toList()
                        : ears.of(self, one.in(), one.port(), one.there()).stream().toList();
                if (who.isEmpty()) {
                    return null;
                }
                with.addAll(who);
            }
            return new Room(self, Math.max(0, box.received() - was.received()), Math.max(0, box.sent() - was.sent()), with);
        }

        /**
         * All that a container received and sent went to those it is connected with: what is left once the others' is
         * known is the last one's, and that may be the one that was missing for another container.
         */
        private void share(List<Room> rooms) {
            for (boolean found = true; found; ) {
                found = false;
                for (Room room : rooms) {
                    List<Between> left = room.with().stream().filter(one -> !through.containsKey(one)).toList();
                    if (left.size() == 1) {
                        double received = room.received();
                        double sent = room.sent();
                        for (Between one : room.with()) {
                            double[] its = through.get(one);
                            if (its != null) {
                                boolean called = room.self().equals(one.to());
                                received -= its[called ? 0 : 1];
                                sent -= its[called ? 1 : 0];
                            }
                        }
                        received = received < room.received() * TRIFLE ? 0 : received;
                        sent = sent < room.sent() * TRIFLE ? 0 : sent;
                        through.put(left.get(0), room.self().equals(left.get(0).to()) ? new double[]{received, sent}
                                : new double[]{sent, received});
                        found = true;
                    }
                }
            }
        }

        /** Whether it was listened to, as far as those ports and those containers go. */
        private boolean reached(Between one, Set<Integer> ports, Map<Integer, VoiceCommands.Box> boxes) {
            return ears.onServer(one) ? ports.contains(one.port()) : ears.of(one).stream().map(boxes::get)
                    .anyMatch(box -> box != null && box.crowd().isEmpty());
        }

        private void write() {
            stories.forEach((one, story) -> {
                double[] its = through.get(one);
                if (its != null) {
                    story.add(0, its[0], last, now);
                    story.add(1, its[1], last, now);
                }
                // Whoever was not connected said nothing, when it was listened to.
                if (its != null || !met.contains(one) && reached(one, listened, VoiceBook.this.boxes)
                        && reached(one, ports, inside)) {
                    story.add(2, now - last, last, now);
                }
            });
        }

        private Map<Between, Voice> told(Collection<Between> wanted) {
            Map<Between, Voice> told = new HashMap<>();
            for (Between one : wanted) {
                Story story = story(one);
                // Nobody is seen to come to what Docker holds, and without root nobody knows what it holds.
                if (reached(one, ports, inside) && (one.from() != null || one.to().known() || !story.silent())) {
                    told.put(one, story.told(now));
                }
            }
            return told;
        }
    }

    private Story story(Between one) {
        return stories.computeIfAbsent(one, any -> new Story());
    }

    /**
     * Adds one listening, and tells the last minute of each conversation that was asked for.
     *
     * @param ports  the ones that were listened to on the server
     * @param wanted the conversations to tell; one that has too many connections, or that is out of reach, is left out
     * @param now    when it was, in seconds since any moment that stays the same
     */
    Map<Between, Voice> hear(VoiceCommands.Heard heard, Set<Integer> ports, Collection<Between> wanted, TalkBook.Ears ears,
                             double now) {
        if (last < 0 || now <= last || now - last > APART) {
            listened = Set.of();
            lines = Map.of();
            boxes = Map.of();
        }
        stories.values().forEach(story -> story.forget(now));
        wanted.forEach(this::story);
        Listening listening = new Listening(heard, ports, ears, now);
        listening.server();
        listening.containers();
        listening.write();
        Map<Between, Voice> told = listening.told(wanted);
        stories.values().removeIf(story -> story.steps.isEmpty() && story.silent());
        listened = listening.ports;
        lines = listening.open;
        boxes = listening.inside;
        last = now;
        return told;
    }
}
