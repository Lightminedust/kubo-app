package com.kubo.ui.look;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * What the picture says, one thing after the other: what broke and what happens at once, and between that by turns how things are and what
 * is still wrong. Once all of it was told it becomes rarer.
 */
final class Speech {

    /** Letters a second. */
    private static final double FAST = 46;
    /** How long nothing is said between two things, the first time they are told and after that. */
    private static final double PAUSE = 3;
    private static final double LONGER = 11;
    /** Told one after the other; when there are more of them some are dropped. */
    private static final int KEPT = 6;
    /** One turn in so many goes to what is wrong, once it was told a first time. */
    private static final int WRONG = 3;

    private List<Saying> calm = List.of();
    private List<Saying> wrong = List.of();
    private final Deque<Saying> news = new ArrayDeque<>();
    /** What is wrong and was told already, by its key. */
    private final Set<String> heard = new HashSet<>();
    /** What broke and was told as it happened, until the checks have found it too. */
    private final List<Saying> broke = new ArrayList<>();
    private int nextCalm;
    private int nextWrong;
    private int turns;

    private Saying now;
    /** Whether that is told for the first time. */
    private boolean fresh;
    /** Whether it is something that is wrong for as long as it is said to be. */
    private boolean lasts;
    private double letters;
    private double since;
    private double held;
    private double silent = 0.8;
    private boolean pointed;

    /**
     * What there is to tell when nothing happens.
     *
     * @return whether something is wrong that was not told yet
     */
    boolean know(List<Saying> calm, List<Saying> wrong) {
        this.calm = List.copyOf(calm);
        this.wrong = List.copyOf(wrong);
        heard.removeIf(key -> wrong.stream().noneMatch(one -> one.key().equals(key)));
        broke.removeIf(told -> {
            List<Saying> found = wrong.stream().filter(one -> one.covers(told)).toList();
            found.forEach(one -> heard.add(one.key()));
            return !found.isEmpty();
        });
        if (now != null && lasts && !heard.contains(now.key())) {
            // It was repaired while it was told.
            held = Double.MAX_VALUE;
        }
        if (unheard() == null) {
            return false;
        }
        silent = Math.min(silent, 0.2);
        return true;
    }

    /** The worst of what is wrong and was never told, null when there is none. */
    private Saying unheard() {
        return wrong.stream().filter(one -> !heard.contains(one.key())).findFirst().orElse(null);
    }

    private boolean waiting() {
        return !news.isEmpty() || unheard() != null;
    }

    /** Something happened: it is the next thing that is said. */
    void tell(Saying one) {
        if (one.same(now) || news.stream().anyMatch(one::same)) {
            return;
        }
        news.addLast(one);
        if (news.size() > KEPT) {
            // The one that matters least, and of those the oldest.
            news.remove(news.stream().min(Comparator.comparing(Saying::mood)).orElseThrow());
        }
        if (one.mood().presses()) {
            broke.add(one);
            if (broke.size() > KEPT) {
                broke.remove(0);
            }
        }
        silent = Math.min(silent, 0.2);
    }

    /**
     * @param passed how many seconds since the last time
     * @param types  whether the letters come one after the other
     * @return whether there is something else to draw
     */
    boolean step(double passed, boolean types) {
        if (now == null) {
            silent -= passed;
            if (silent > 0) {
                return false;
            }
            now = next();
            if (now == null) {
                silent = 1;
                return false;
            }
            letters = types ? 0 : length();
            since = types ? 0 : 1;
            held = 0;
            return true;
        }
        double before = since;
        since += passed;
        if (letters < length()) {
            letters = Math.min(length(), letters + passed * FAST);
            return true;
        }
        if (!pointed) {
            held += passed;
            if (held > (fresh || !waiting() ? stays() : 0.6)) {
                boolean again = !fresh && nextCalm + nextWrong > calm.size() + wrong.size();
                silent = waiting() ? 0.2 : again ? LONGER : PAUSE;
                now = null;
                return true;
            }
        }
        // For what blinks beside it.
        return Math.floor(before / 0.35) != Math.floor(since / 0.35);
    }

    /** What broke comes first, then what happened, then what else is wrong, and then each thing in its turn. */
    private Saying next() {
        Saying first = unheard();
        fresh = first != null || !news.isEmpty();
        lasts = first != null && (first.mood() == Saying.Mood.FIX || news.isEmpty());
        if (lasts) {
            heard.add(first.key());
            nextWrong = wrong.indexOf(first) + 1;
            return first;
        }
        if (fresh) {
            return news.pollFirst();
        }
        lasts = !wrong.isEmpty() && (calm.isEmpty() || ++turns % WRONG == 0);
        List<Saying> from = lasts ? wrong : calm;
        return from.isEmpty() ? null : from.get((lasts ? nextWrong++ : nextCalm++) % from.size());
    }

    private int length() {
        return now.words().length() + now.more().length() + 2;
    }

    /** How long it can be read. */
    private double stays() {
        return (fresh ? 12 : now.mood().presses() ? 8 : 6) + length() * 0.03;
    }

    /** Whether letters are coming now. */
    boolean typing() {
        return now != null && letters < length() || waiting() && !fresh;
    }

    /** It stays while the pointer is on it. */
    boolean point(boolean on) {
        boolean changed = pointed != on;
        pointed = on;
        return changed;
    }

    /** Goes on to the next thing at once. */
    void skip() {
        now = null;
        pointed = false;
        silent = 0;
    }

    /** Nobody is there: what matters most stays to be read. */
    void settle() {
        Saying most = !news.isEmpty() ? news.peekLast() : fresh && now != null ? now : wrong.isEmpty() ? now : wrong.get(0);
        if (most != null && !Objects.equals(most, now)) {
            now = most;
            news.remove(most);
        }
        if (now != null) {
            letters = length();
            since = Math.max(1, since);
            held = 0;
        }
    }

    /** What is said now, null while nothing is. */
    Voice.Now now() {
        return now == null ? null : new Voice.Now(now, (int) letters, since, pointed);
    }
}
