package com.kubo.docker;

import com.kubo.docker.Dockerfile.Step;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The packages a line of a Dockerfile puts in, where they stand in its text.
 *
 * @param tool such as {@code apt-get}
 * @param end  where one more is written
 */
public record Installed(String tool, List<Package> packages, int end) {

    public record Package(String name, int from, int to) {
    }

    private static final Pattern CALL = Pattern.compile("(?<![\\w./-])(apt-get|apt|apk|yum|dnf|microdnf|zypper)((?:[ \\t]+-\\S+)*)[ \\t]+(install|add)(?=\\s|$)");
    private static final Pattern WORD = Pattern.compile("&&|\\|\\||[;|&]|\\\\\\r?\\n|#[^\\n]*|\\n|[^\\s;|&]+");
    /** The options that are followed by their value. */
    private static final Set<String> TAKES = Set.of("-t", "--target-release", "-X", "--repository", "--virtual", "--repo", "-o");

    /** @param raw the text of the step, as it is written; null when it puts nothing in */
    public static Installed of(Step step, String raw) {
        if (!step.is("RUN") || step.list()) {
            return null;
        }
        Matcher call = CALL.matcher(raw);
        if (!call.find()) {
            return null;
        }
        List<Package> all = new ArrayList<>();
        int end = call.end();
        Matcher word = WORD.matcher(raw);
        int at = call.end();
        boolean value = false;
        while (word.find(at)) {
            String its = word.group();
            at = word.end();
            if (its.startsWith("\\") || its.startsWith("#")) {
                continue;
            }
            if (its.equals("\n") || its.equals("&&") || its.equals("||") || its.length() == 1 && ";|&".contains(its)) {
                break;
            }
            if (value) {
                value = false;
            } else if (its.startsWith("-")) {
                value = TAKES.contains(its);
            } else {
                all.add(new Package(its, word.start(), word.end()));
            }
            end = word.end();
        }
        return new Installed(call.group(1), List.copyOf(all), end);
    }

    /** The text with one more of them, on a line of its own when the others have theirs. */
    static String with(String raw, Installed its, String name) {
        int start = raw.lastIndexOf('\n', its.end() - 1) + 1;
        String before = raw.substring(start, its.end());
        String left = before.substring(0, before.length() - before.stripLeading().length());
        boolean alone = start > 0 && !its.packages().isEmpty() && before.strip().equals(its.packages().get(its.packages().size() - 1).name());
        return raw.substring(0, its.end()) + (alone ? " \\\n" + left : " ") + name + raw.substring(its.end());
    }

    /** The text without one of them, and without its line when it had one. */
    static String without(String raw, Package one) {
        int start = raw.lastIndexOf('\n', one.from() - 1) + 1;
        int end = raw.indexOf('\n', one.to());
        String after = raw.substring(one.to(), end < 0 ? raw.length() : end).strip();
        if (start > 0 && raw.substring(start, one.from()).isBlank() && (after.isEmpty() || after.equals("\\"))) {
            if (end >= 0) {
                return raw.substring(0, start) + raw.substring(end + 1);
            }
            // It was the last line: the one before no longer goes on.
            return raw.substring(0, start).stripTrailing().replaceAll("\\s*\\\\$", "");
        }
        int from = one.from();
        while (from > 0 && (raw.charAt(from - 1) == ' ' || raw.charAt(from - 1) == '\t')) {
            from--;
        }
        return raw.substring(0, from) + raw.substring(one.to());
    }
}
