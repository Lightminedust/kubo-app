package com.kubo.ui.server;

import com.kubo.connection.Visits;
import com.kubo.health.Moment;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

import static com.kubo.i18n.Words.t;

/** What happened to the server since it was last looked at from here. What is wrong with it is said by the checks. */
final class ServerNews {

    /** As many as are told before the others are asked for. */
    static final int MOST = 4;

    private ServerNews() {
    }

    /**
     * The latest first. None when it was never looked at before: nobody can say what is new.
     *
     * @param up   how long the server has been up, null when that is not read yet
     * @param mine the addresses this session and the ones before it came from: who looks is no news
     */
    static List<Moment> of(List<Moment> moments, Visits.Visit before, Duration up, Instant now, Set<String> mine) {
        if (before == null) {
            return List.of();
        }
        Instant from = Instant.ofEpochMilli(before.at());
        List<Moment> since = new ArrayList<>(moments.stream().filter(one -> one.at().isAfter(from) && !one.at().isAfter(now)
                && (one.from().isEmpty() || !mine.contains(one.from()))).toList());
        if (up != null && now.minus(up).isAfter(from)) {
            since.add(new Moment(now.minus(up).truncatedTo(java.time.temporal.ChronoUnit.MINUTES), Moment.Kind.STARTED,
                    t("the machine restarted"), "", "", ""));
        }
        since.sort(Comparator.comparing(Moment::at).reversed());
        return List.copyOf(since);
    }

    /** The ones that matter the most when they are many: who came and what stopped before what was updated. */
    static List<Moment> told(List<Moment> all, int most) {
        List<Moment> first = all.stream().sorted(Comparator.comparingInt((Moment one) -> one.kind() == Moment.Kind.CHANGED ? 1 : 0)
                .thenComparing(Moment::at, Comparator.reverseOrder())).limit(most).toList();
        return all.stream().filter(first::contains).toList();
    }
}
