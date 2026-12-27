package com.kubo.docker;

import com.kubo.model.docker.Around;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Moment.What;
import com.kubo.model.docker.Yard;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What happened to the containers, the last first: from what Docker says of each, from what it still remembers of the last hours, and
 * from what was done with Kubo, which is the only one to know that a version took the place of another.
 */
public final class Story {

    /** What is told of a container older than this is no news. */
    private static final Duration LONG_AGO = Duration.ofDays(30);
    /** What comes this close together happened at once. */
    private static final Duration AT_ONCE = Duration.ofSeconds(90);
    /** How long the containers take to come back once the server has started. */
    private static final Duration WAKING = Duration.ofMinutes(6);

    private Story() {
    }

    /** Several of a stack that start together are told as the stack that starts. @param noted what was done from here, in any order */
    public static List<Moment> of(Yard yard, List<Moment> noted) {
        return together(each(yard, noted));
    }

    /** The same, each container for itself. */
    public static List<Moment> each(Yard yard, List<Moment> noted) {
        Instant from = yard.at().minus(LONG_AGO);
        List<Moment> all = new ArrayList<>(noted);
        Instant booted = yard.around().booted();
        int back = 0;
        for (Box box : yard.boxes()) {
            BoxFacts.Life life = box.facts().life();
            boolean woken = booted != null && life.started() != null && life.created() != null && life.created().isBefore(booted)
                    && !life.started().isBefore(booted) && life.started().isBefore(booted.plus(WAKING));
            if (life.created() != null) {
                all.add(moment(life.created(), What.MADE, box, Box.tag(box.facts().image()), 0));
            }
            if (woken) {
                back++;
            } else if (life.started() != null && life.created() != null
                    && Duration.between(life.created(), life.started()).compareTo(AT_ONCE) > 0) {
                all.add(moment(life.started(), What.STARTED, box, "", life.restarts()));
            }
            if (!box.runs() && life.finished() != null) {
                all.add(moment(life.finished(), life.outOfMemory() ? What.KILLED : box.broken() ? What.ENDED : What.STOPPED, box, "",
                        life.exitCode()));
            }
        }
        if (booted != null && booted.isAfter(from)) {
            all.add(new Moment(booted, What.SERVER, "", "", "", back));
        }
        remembered(yard, all);
        all.removeIf(one -> one.at() == null || one.at().isBefore(from));
        all.sort(Comparator.comparing(Moment::at).reversed());
        return once(all);
    }

    private static Moment moment(Instant at, What what, Box box, String said, long count) {
        return new Moment(at, what, box.called(), box.stack(), said, count);
    }

    /** What Docker remembers beyond how each one is now: those that are gone, and what they went through. */
    private static void remembered(Yard yard, List<Moment> all) {
        Map<String, Box> boxes = new HashMap<>();
        yard.boxes().forEach(box -> boxes.put(box.name(), box));
        Map<String, Around.Event> ended = new HashMap<>();
        for (Around.Event event : yard.around().events()) {
            Box box = boxes.get(event.name());
            String name = box == null ? event.name() : box.called();
            String stack = box == null ? "" : box.stack();
            switch (event.what()) {
                case UNWELL -> all.add(new Moment(event.at(), What.UNWELL, name, stack, "", 0));
                case WELL -> all.add(new Moment(event.at(), What.WELL, name, stack, "", 0));
                case OUT_OF_MEMORY -> all.add(new Moment(event.at(), What.KILLED, name, stack, "", 0));
                case ENDED -> ended.put(event.name(), event);
                // One made again under the same name is told when it is made.
                case GONE -> {
                    if (box == null) {
                        all.add(new Moment(event.at(), What.GONE, name, stack, "", 0));
                    }
                }
                default -> { }
            }
        }
        // Of one that ends again and again, the last time says it.
        ended.forEach((name, event) -> {
            Box box = boxes.get(name);
            if (box != null && box.runs() && event.code() != 0 && event.code() != 143 && event.code() != 137) {
                all.add(new Moment(event.at(), What.ENDED, box.called(), box.stack(), "", event.code()));
            }
        });
    }

    /** The same thing said twice, by Docker and by the container, or by Kubo and by Docker, is one thing. */
    private static List<Moment> once(List<Moment> sorted) {
        List<Moment> kept = new ArrayList<>();
        for (Moment one : sorted) {
            boolean said = false;
            for (int i = kept.size() - 1; i >= 0 && !said; i--) {
                Moment other = kept.get(i);
                if (Duration.between(one.at(), other.at()).compareTo(AT_ONCE) > 0) {
                    break;
                }
                if (other.name().equals(one.name()) && other.stack().equals(one.stack())) {
                    said = other.what() == one.what() || explains(other.what(), one.what());
                    if (!said && explains(one.what(), other.what())) {
                        kept.remove(i);
                    }
                }
            }
            if (!said) {
                kept.add(one);
            }
        }
        return kept;
    }

    /** What was done with Kubo makes a container start, end, and be made again: that much goes without saying. */
    private static boolean explains(What done, What seen) {
        return switch (done) {
            case UPDATED, WENT_BACK, CHANGED, PUT_BACK -> seen == What.MADE || seen == What.STARTED || seen == What.STOPPED
                    || seen == What.GONE || seen == What.WELL;
            case KILLED -> seen == What.ENDED;
            // Docker started it again by itself.
            case ENDED -> seen == What.STARTED;
            case MADE -> seen == What.STARTED || seen == What.WELL;
            default -> false;
        };
    }

    /** Three of a stack that start together are the stack that starts. */
    private static List<Moment> together(List<Moment> sorted) {
        Map<List<Object>, List<Moment>> groups = new LinkedHashMap<>();
        for (Moment one : sorted) {
            boolean joins = !one.stack().isEmpty() && (one.what() == What.MADE || one.what() == What.STARTED || one.what() == What.STOPPED);
            List<Object> key = joins ? List.of(one.stack(), one.what(), one.at().getEpochSecond() / AT_ONCE.toSeconds()) : List.of(one);
            groups.computeIfAbsent(key, any -> new ArrayList<>()).add(one);
        }
        List<Moment> told = new ArrayList<>();
        groups.values().forEach(group -> {
            if (group.size() < 3) {
                told.addAll(group);
            } else {
                Moment first = group.get(0);
                told.add(new Moment(first.at(), first.what(), "", first.stack(), "", group.size()));
            }
        });
        told.sort(Comparator.comparing(Moment::at).reversed());
        return List.copyOf(told);
    }
}
