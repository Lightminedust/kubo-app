package com.kubo.docker;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Compares the tags of an image: which ones are written the way this one is, and are newer.
 *
 * <p>Two tags are of the same kind when they differ only by their numbers: 16.3-alpine and 17.1-alpine are, 16.3-alpine and
 * 17.1-bookworm are not, nor is 1.5.0-rc1 to 1.5.0. So nobody is offered another flavour of an image, or a version not finished.
 */
public final class Tags {

    private static final Pattern NUMBER = Pattern.compile("\\d+");
    private static final Pattern LEADING = Pattern.compile("v?\\d+(\\.\\d+)*");
    private static final Pattern UNFINISHED = Pattern.compile("(?i)(?:^|[-_.\\d])(?:rc|beta|alpha|dev|nightly|preview|snapshot|pre|test|edge|canary)(?![a-z])");
    /** The short form of a commit, in which the figures are no version. */
    private static final Pattern COMMIT = Pattern.compile("(?:.*[-_.])?(?=[0-9a-f]*[a-f])(?=[0-9a-f]*\\d)[0-9a-f]{7,40}");
    /** Those that cannot read the data that the version before wrote. */
    private static final Set<String> CLOSED = Set.of("postgres", "postgis", "pgvector", "timescaledb");
    /** Those that read the data of the version just before, and of no other. */
    private static final Set<String> STEP_BY_STEP = Set.of("mongo", "mongodb", "elasticsearch", "opensearch", "rabbitmq");
    /** Those that write their data another way on their first start, and cannot go back without a copy. */
    private static final Set<String> ONE_WAY = Set.of("mysql", "mariadb", "percona-server", "influxdb", "neo4j", "clickhouse-server");

    /** Why a big step is not a matter of course for what an image keeps. */
    public enum Step { FREE, ONE_WAY, STEP_BY_STEP, CLOSED }

    private Tags() {
    }

    public static Step step(String program) {
        return CLOSED.contains(program) ? Step.CLOSED : STEP_BY_STEP.contains(program) ? Step.STEP_BY_STEP
                : ONE_WAY.contains(program) ? Step.ONE_WAY : Step.FREE;
    }

    /** Whether it says which version it is, rather than "latest" or "alpine". */
    public static boolean numbered(String tag) {
        return NUMBER.matcher(tag).find() && !COMMIT.matcher(tag).matches() && !numbers(tag).isEmpty();
    }

    private static List<Long> numbers(String tag) {
        List<Long> numbers = new ArrayList<>();
        Matcher number = NUMBER.matcher(tag);
        while (number.find()) {
            if (number.group().length() > 17) {
                return List.of();
            }
            numbers.add(Long.parseLong(number.group()));
        }
        return numbers;
    }

    /** What is left of a tag once its numbers are out of it. */
    private static String kind(String tag) {
        return NUMBER.matcher(tag).replaceAll("#");
    }

    /** The first number of a tag, or -1. */
    public static long major(String tag) {
        List<Long> numbers = numbers(tag);
        return numbers.isEmpty() ? -1 : numbers.get(0);
    }

    static int compare(String one, String other) {
        List<Long> a = numbers(one);
        List<Long> b = numbers(other);
        for (int i = 0; i < Math.min(a.size(), b.size()); i++) {
            int way = Long.compare(a.get(i), b.get(i));
            if (way != 0) {
                return way;
            }
        }
        return Integer.compare(a.size(), b.size());
    }

    /** Those of the same kind as one, the newest first; those that are plain figures for one that is no version. */
    public static List<String> like(String tag, List<String> all) {
        boolean known = numbered(tag);
        String kind = kind(tag);
        long major = known ? major(tag) : 0;
        return all.stream().filter(one -> numbered(one) && (known ? kind(one).equals(kind) : kind(one).matches("v?#(\\.#)*"))
                && !(major < 1000 && major(one) >= 1000)).distinct()
                .sorted((a, b) -> compare(b, a)).toList();
    }

    /** All the versions of an image, the newest first, and of one version the plainest first; those that are not finished are left out. */
    public static List<String> finished(List<String> all) {
        boolean small = all.stream().anyMatch(one -> numbered(one) && major(one) < 1000);
        return all.stream().filter(one -> LEADING.matcher(one).lookingAt() && numbered(one) && !UNFINISHED.matcher(one).find()
                && !(small && major(one) >= 1000))
                .distinct().sorted(Comparator.comparing(Tags::leading, Tags::compare).reversed().thenComparing(String::length)).toList();
    }

    private static String leading(String tag) {
        Matcher leading = LEADING.matcher(tag);
        return leading.find() ? leading.group() : "";
    }

    /** The tags of the same kind that are newer, the newest first. */
    public static List<String> newer(String tag, List<String> all) {
        if (!numbered(tag)) {
            return List.of();
        }
        String kind = kind(tag);
        long major = major(tag);
        return all.stream().filter(one -> kind(one).equals(kind) && numbered(one) && compare(one, tag) > 0
                // 20240115 is a day, not the version after 16.
                && !(major < 1000 && major(one) >= 1000)).distinct().sorted((a, b) -> compare(b, a)).toList();
    }

    /** The newest that goes on from this one: the same first number, so nothing it kept has to change. Null when there is none. */
    public static String next(String tag, List<String> all) {
        return newer(tag, all).stream().filter(one -> major(one) == major(tag)).findFirst().orElse(null);
    }

    /** The newest that is a big step away: the very next one for what cannot skip any. Null when there is none. */
    public static String leap(String tag, List<String> all, Step step) {
        List<String> big = newer(tag, all).stream().filter(one -> major(one) > major(tag)).toList();
        long next = big.stream().mapToLong(Tags::major).min().orElse(-1);
        return big.stream().filter(one -> step != Step.STEP_BY_STEP || major(one) == next).findFirst().orElse(null);
    }
}
