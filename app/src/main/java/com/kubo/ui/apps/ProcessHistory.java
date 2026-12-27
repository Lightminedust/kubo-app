package com.kubo.ui.apps;

import com.kubo.model.apps.App;
import com.kubo.model.apps.AppProcess;
import com.kubo.model.apps.AppsReport;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** What each process used at each reading, for as long as the drawing of an application goes back. */
final class ProcessHistory {

    /** How far back the drawing goes. */
    static final Duration WINDOW = Duration.ofMinutes(5);

    /** @param cpu percent of one core */
    record Sample(Instant at, double cpu, long memory) {
    }

    private final Map<String, Deque<Sample>> samples = new HashMap<>();

    /** A reading: one more sample for every process, the ones gone past the window dropped. */
    void add(AppsReport report, Instant at) {
        for (App app : report.apps()) {
            for (AppProcess process : app.processes()) {
                add(app, process, new Sample(at, process.online() ? process.cpu() : 0, process.memory()));
            }
        }
        // A little more than the window, so the line runs off its left edge rather than starting inside it.
        Instant oldest = at.minus(WINDOW).minusSeconds(30);
        samples.values().forEach(points -> {
            while (points.size() > 1 && points.peekFirst().at().isBefore(oldest)) {
                points.removeFirst();
            }
        });
        samples.values().removeIf(points -> points.peekLast().at().isBefore(oldest));
    }

    void add(App app, AppProcess process, Sample sample) {
        samples.computeIfAbsent(key(app, process), key -> new ArrayDeque<>()).addLast(sample);
    }

    List<Sample> of(App app, AppProcess process) {
        return List.copyOf(samples.getOrDefault(key(app, process), new ArrayDeque<>()));
    }

    /** The same for all of its processes together, by the reading. */
    List<Sample> of(App app) {
        Map<Instant, Sample> sums = new TreeMap<>();
        for (AppProcess process : app.processes()) {
            for (Sample one : samples.getOrDefault(key(app, process), new ArrayDeque<>())) {
                sums.merge(one.at(), one, (a, b) -> new Sample(a.at(), a.cpu() + b.cpu(), a.memory() + b.memory()));
            }
        }
        return List.copyOf(sums.values());
    }

    /** PM2 keeps an id through a restart; a supervisor program is its name. */
    private static String key(App app, AppProcess process) {
        return app.key() + "/" + (process.id() >= 0 ? process.id() : process.instance());
    }
}
