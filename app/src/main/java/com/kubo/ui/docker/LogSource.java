package com.kubo.ui.docker;

import com.kubo.command.CommandEntry;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.LogDigest;
import com.kubo.model.services.JournalEntry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import javafx.application.Platform;

/**
 * The log somebody looks at, of one container or of several together: its last lines or those of ten minutes of it, and what a day of
 * it comes down to. Used on the window's own thread.
 */
final class LogSource {

    /**
     * Whose log it is.
     *
     * @param key   what tells it from another
     * @param name  what it is called
     * @param names each container by its id, with what its lines are told by
     */
    record Whose(String key, String name, Map<String, String> names) {

        static Whose of(Box box) {
            return new Whose(box.id(), box.called(), Map.of(box.id(), box.called()));
        }

        /** Of several: those that run first, the ones that take the most room first. */
        static Whose of(String key, String name, List<Box> boxes) {
            Map<String, String> names = new LinkedHashMap<>();
            boxes.stream().sorted(Comparator.comparing((Box box) -> !box.runs())).forEach(box -> names.put(box.id(),
                    names.containsValue(box.called()) ? box.name() : box.called()));
            return new Whose(key, name, names);
        }

        boolean alone() {
            return names.size() == 1;
        }
    }

    /** The same error again and again, and who says it. */
    record Echo(String name, LogDigest.Echo what) {
    }

    /** @param digest null while no counting of it got an answer; {@code why} is then what was said of the last one */
    private record Kept(LogDigest digest, String why, long at) {
    }

    static final int LINES = 200;
    /** What one container is asked for at least when several are read together. */
    private static final int FEWEST = 20;
    private static final long FRESH = 60_000_000_000L;
    /** Of more containers than this together, a day is not counted. */
    private static final int COUNTED = 12;
    private static final System.Logger LOG = System.getLogger(LogSource.class.getName());

    private final DockerService docker;
    private final Executor worker;
    private final Executor aside;
    private final Runnable changed;
    private final Map<String, Kept> digests = new HashMap<>();
    private Whose whose;
    private List<JournalEntry> lines;
    private String lost;
    private String refused = "";
    private boolean reading;
    private boolean again;
    private int wanted = LINES;
    private Instant from;
    private Instant first;
    private boolean live = true;
    private boolean counting;

    /**
     * @param worker  what reads the lines, one reading after the other
     * @param aside   what counts a day, which takes longer
     * @param changed told when there is something else to show
     */
    LogSource(DockerService docker, Executor worker, Executor aside, Runnable changed) {
        this.docker = docker;
        this.worker = worker;
        this.aside = aside;
        this.changed = changed;
    }

    /** Looks at this log. The same one again is only read again when its containers are no longer the same. */
    void look(Whose now) {
        if (now != null && whose != null && now.key().equals(whose.key())) {
            boolean same = now.names().equals(whose.names());
            whose = now;
            if (!same) {
                read(true);
                count(false);
            }
            return;
        }
        whose = now;
        lines = null;
        lost = null;
        refused = "";
        first = null;
        from = null;
        wanted = LINES;
        live = true;
        if (now != null) {
            read(false);
            count(false);
        }
    }

    Whose whose() {
        return whose;
    }

    /** Null while they are read for the first time. */
    List<JournalEntry> lines() {
        return lines;
    }

    /** Why the last reading got no answer, null when it got one. */
    String lost() {
        return lost;
    }

    /** What Docker said instead of giving a log, empty when it gave one. */
    String refused() {
        return refused;
    }

    boolean reading() {
        return reading;
    }

    int wanted() {
        return wanted;
    }

    /** When what is shown begins, null when nothing says. */
    Instant first() {
        return from == null ? first : from;
    }

    /** The start of the ten minutes shown, null for the last lines. */
    Instant moment() {
        return from;
    }

    /** Its last lines are read again as they come. */
    boolean live() {
        return live && from == null;
    }

    void live(boolean on) {
        live = on;
        if (on) {
            from = null;
            read(true);
        }
        changed.run();
    }

    void more(int count) {
        wanted = count;
        from = null;
        read(false);
    }

    /** The lines of ten minutes, or the last ones again when it is null. */
    void moment(Instant start) {
        from = start;
        read(false);
    }

    /** Whether a day of it is counted at all: not of too many together. */
    boolean counts() {
        return whose != null && !whose.names().isEmpty() && whose.names().size() <= COUNTED;
    }

    /** What a day of it comes down to; null while none of it is known. */
    LogDigest digest() {
        if (whose == null) {
            return null;
        }
        LogDigest all = null;
        for (String id : whose.names().keySet()) {
            Kept one = digests.get(id);
            if (one != null && one.digest() != null) {
                all = all == null ? one.digest() : all.with(one.digest());
            }
        }
        return all;
    }

    /** Why nothing is known of a day of it, null while it is being counted. */
    String uncounted() {
        return whose == null || counting ? null : whose.names().keySet().stream().map(digests::get)
                .filter(one -> one != null && one.digest() == null).map(Kept::why).findFirst().orElse(null);
    }

    /** The errors that come back, the most frequent first, each with who says it. */
    List<Echo> echoes() {
        if (whose == null) {
            return List.of();
        }
        List<Echo> all = new ArrayList<>();
        whose.names().forEach((id, name) -> {
            Kept one = digests.get(id);
            if (one != null && one.digest() != null) {
                one.digest().echoes().forEach(echo -> all.add(new Echo(name, echo)));
            }
        });
        all.sort(Comparator.comparingLong((Echo one) -> one.what().count()).reversed());
        return all;
    }

    /** Read by itself, every few seconds. */
    void tick() {
        if (whose != null && live()) {
            read(true);
            count(false);
        }
    }

    /** Somebody comes to look at it: what was found empty before is not told as so before it was read again. */
    void opened() {
        if (docker == null || whose == null) {
            return;
        }
        if (lines != null && lines.isEmpty()) {
            lines = null;
        }
        read(false);
        count(false);
    }

    /** @param quiet nobody asked for it: nothing says that it is on its way */
    void read(boolean quiet) {
        Whose asked = whose;
        if (asked == null || docker == null) {
            return;
        }
        if (asked.names().isEmpty()) {
            lines = List.of();
            changed.run();
            return;
        }
        if (reading) {
            again |= !quiet;
            return;
        }
        reading = true;
        int count = wanted;
        Instant start = from;
        if (!quiet) {
            changed.run();
        }
        worker.execute(() -> {
            CommandEntry entry;
            try {
                entry = start != null ? docker.logsBetween(asked.names(), start, start.plusSeconds(LogDigest.SLOT), 2000)
                        : asked.alone() ? docker.logs(asked.names().keySet().iterator().next(), count)
                        : docker.stackLogs(asked.names(), Math.max(FEWEST, count / asked.names().size()));
            } catch (RuntimeException e) {
                LOG.log(System.Logger.Level.WARNING, "Reading a log failed", e);
                Platform.runLater(() -> ended(asked, start, () -> lost = why(e)));
                return;
            }
            Platform.runLater(() -> ended(asked, start, () -> take(asked, start, entry)));
        });
    }

    private void ended(Whose asked, Instant start, Runnable take) {
        reading = false;
        if (whose != null && asked.key().equals(whose.key()) && java.util.Objects.equals(start, from)) {
            take.run();
        }
        if (again || whose != null && !asked.key().equals(whose.key()) || !java.util.Objects.equals(start, from)) {
            again = false;
            read(true);
        }
        changed.run();
    }

    private void take(Whose asked, Instant start, CommandEntry entry) {
        lost = entry.ran() ? null : DockerWords.problem(entry);
        if (lost != null) {
            return;
        }
        String text = entry.output().isBlank() ? entry.error() : entry.output();
        boolean told = asked.alone() && start == null;
        refused = entry.success() ? "" : DockerWords.problem(entry);
        lines = !refused.isEmpty() ? List.of() : told ? StackLog.alone(text) : StackLog.merge(text);
        first = StackLog.first(text);
    }

    /** @param anew even when it was counted a moment ago */
    void count(boolean anew) {
        if (docker == null || whose == null || counting || whose.names().size() > COUNTED) {
            return;
        }
        long now = System.nanoTime();
        List<String> ids = whose.names().keySet().stream().filter(id -> anew || digests.get(id) == null || now - digests.get(id).at() > FRESH)
                .toList();
        if (ids.isEmpty()) {
            return;
        }
        counting = true;
        Whose asked = whose;
        aside.execute(() -> {
            for (String id : ids) {
                if (Thread.currentThread().isInterrupted()) {
                    // The screen was closed: the others are not asked for.
                    return;
                }
                try {
                    LogDigest one = docker.digest(id);
                    Platform.runLater(() -> {
                        digests.put(id, new Kept(one, null, System.nanoTime()));
                        changed.run();
                    });
                } catch (RuntimeException e) {
                    LOG.log(System.Logger.Level.WARNING, "Counting a day of a log failed", e);
                    // What was known of it stays, and it is asked again a minute later.
                    Platform.runLater(() -> digests.merge(id, new Kept(null, why(e), System.nanoTime()),
                            (known, missed) -> new Kept(known.digest(), missed.why(), missed.at())));
                }
            }
            Platform.runLater(() -> {
                counting = false;
                if (whose != null && !whose.key().equals(asked.key())) {
                    count(false);
                }
                changed.run();
            });
        });
    }

    private static String why(RuntimeException e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /** Its file was emptied: what a day of it was is no longer so. */
    void forget(String id) {
        digests.remove(id);
        if (whose != null && whose.names().containsKey(id)) {
            read(true);
            count(false);
        }
    }

    // Previews

    void fill(Whose its, List<JournalEntry> read, Map<String, LogDigest> days, Instant since) {
        whose = its;
        lines = read;
        first = since;
        days.forEach((id, day) -> digests.put(id, new Kept(day, null, System.nanoTime())));
        changed.run();
    }

    void lose(String why) {
        lost = why;
        whose.names().keySet().forEach(id -> digests.putIfAbsent(id, new Kept(null, why, System.nanoTime())));
        changed.run();
    }
}
