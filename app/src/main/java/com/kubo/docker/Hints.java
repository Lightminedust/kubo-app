package com.kubo.docker;

import com.kubo.docker.Book.Term;
import com.kubo.model.docker.Box;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What can be written where somebody is in a file: the keys that fit there, their values, the names the file gives to its own things,
 * and what is usually written whole.
 *
 * <p>A key is found by its name or by what it does: "log" gives {@code logging}, "memory" gives {@code mem_limit}.
 */
public abstract class Hints {

    /** Where the caret goes in what is written. */
    public static final char CARET = '\u0001';

    /** What a proposal is. */
    public enum Kind { KEY, VALUE, NAME, READY }

    /**
     * @param insert what takes the place of the word that is being typed, with {@link #CARET} where the caret goes
     * @param said   what it does, in a few words, or empty
     */
    public record Hint(String insert, String label, String said, Kind kind) {
    }

    /**
     * What is proposed at a place.
     *
     * @param from  where the word that is being typed begins
     * @param image the image whose versions would be proposed if they were known, empty when nothing is missing
     */
    public record Ask(int from, String typed, boolean value, String image, List<Hint> hints) {
        public Ask {
            hints = List.copyOf(hints);
        }
    }

    /** What the line of the caret sets, in a few words. */
    public record Said(String key, String words) {
    }

    private static final Pattern KEY = Pattern.compile("^(\\s*(?:- +)*)(\"[^\"]+\"|'[^']+'|[^\\s#:\"'\\[{][^:#]*?)\\s*:(?=\\s|$)");

    protected final Book book;
    protected final String text;
    protected final int caret;
    protected final YamlPlace place;
    private final boolean json;
    private final Function<String, List<String>> versions;

    /** @param versions the tags of an image, null for one nobody asked for yet */
    protected Hints(Book book, boolean json, String text, int caret, Function<String, List<String>> versions) {
        this.book = book;
        this.json = json;
        this.text = text;
        this.caret = caret;
        this.versions = versions;
        this.place = YamlPlace.of(text, caret);
    }

    /** Where the book tells what stands at a place of the file. */
    protected List<String> where(List<String> path) {
        return path;
    }

    /** Where the book tells what a key is, the key itself being the last of the path. */
    protected List<String> key(List<String> path) {
        return where(path);
    }

    /** The names that may stand behind a dollar, null when one means nothing there. */
    protected Collection<String> variables() {
        return null;
    }

    /** The names the file gives to its own things. */
    protected void names(List<Hint> all, List<String> path, String typed) {
        if (!path.isEmpty() && path.get(path.size() - 1).equals("[]")) {
            listed(all, path.subList(0, path.size() - 1), typed);
        }
    }

    /** What is usually written whole for a key. */
    protected List<Hint> ready(List<String> path, String key, int column) {
        return List.of();
    }

    // What is proposed

    protected final Ask ask() {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        String before = text.substring(start, caret);
        char next = caret < text.length() ? text.charAt(caret) : '\n';
        boolean inside = Character.isLetterOrDigit(next) || next == '_' || next == '-';
        if (inside || before.stripLeading().startsWith("#") || before.contains(" #")) {
            return null;
        }
        String typed = place.typed();
        int from = place.from();
        int open = typed.lastIndexOf("${");
        if (open >= 0 && typed.indexOf('}', open) < 0 && variables() != null) {
            String name = typed.substring(open + 2);
            Set<String> names = new LinkedHashSet<>(variables());
            String end = next == '}' ? "" : "}";
            List<Hint> found = names.stream().filter(one -> starts(one, name)).map(one -> new Hint("${" + one + end, one, "", Kind.NAME)).toList();
            return new Ask(from + open, typed.substring(open), true, "", found);
        }
        List<String> path = place.path();
        List<Hint> all = new ArrayList<>();
        String image = "";
        if (place.value()) {
            image = values(all, path, typed);
        } else {
            names(all, path, typed);
            keys(all, path, typed, start, from);
        }
        return new Ask(from, typed, place.value(), image, all);
    }

    protected static boolean starts(String word, String typed) {
        return word.toLowerCase(Locale.ROOT).startsWith(typed.toLowerCase(Locale.ROOT));
    }

    /** How well a key answers to what is typed, 0 the best, negative when it does not. */
    private static int rank(Term term, String typed) {
        String key = term.key();
        String its = typed.toLowerCase(Locale.ROOT);
        if (its.isEmpty()) {
            return term.said().isEmpty() ? -1 : 0;
        }
        if (key.startsWith(its)) {
            return 0;
        }
        for (String part : key.split("[_-]")) {
            if (part.startsWith(its)) {
                return 1;
            }
        }
        if (its.length() < 3) {
            return -1;
        }
        if (key.contains(its)) {
            return 2;
        }
        for (String word : term.said().toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (word.startsWith(its)) {
                return 3;
            }
        }
        return -1;
    }

    private void keys(List<Hint> all, List<String> path, String typed, int start, int from) {
        int column = from - start;
        Set<String> there = around(start, column);
        record Found(int rank, List<Hint> hints) {
        }
        List<Found> found = new ArrayList<>();
        for (Term term : book.under(where(path))) {
            int rank = there.contains(term.key()) ? -1 : rank(term, typed);
            if (rank < 0) {
                continue;
            }
            List<Hint> its = new ArrayList<>();
            its.add(new Hint(written(term, column), term.key(), term.said(), Kind.KEY));
            its.addAll(ready(path, term.key(), column));
            found.add(new Found(rank, its));
        }
        found.sort(Comparator.comparingInt(Found::rank));
        found.forEach(one -> all.addAll(one.hints()));
    }

    /** The keys written beside this place, under the same one. */
    private Set<String> around(int start, int column) {
        Set<String> all = new HashSet<>();
        for (int way : new int[]{-1, 1}) {
            int at = start;
            while (true) {
                if (way < 0) {
                    if (at == 0) {
                        break;
                    }
                    at = text.lastIndexOf('\n', at - 2) + 1;
                } else {
                    int end = text.indexOf('\n', at);
                    if (end < 0) {
                        break;
                    }
                    at = end + 1;
                }
                int end = text.indexOf('\n', at);
                String line = text.substring(at, end < 0 ? text.length() : end);
                if (line.startsWith("---")) {
                    break;
                }
                if (line.isBlank() || line.strip().startsWith("#")) {
                    continue;
                }
                int left = line.length() - line.stripLeading().length();
                Matcher key = KEY.matcher(line);
                if (left < column && !(key.find() && key.group(1).length() == column)) {
                    break;
                }
                key.reset();
                if (key.find() && key.group(1).length() == column) {
                    all.add(key.group(2).replaceAll("^[\"']|[\"']$", ""));
                    if (left < column) {
                        break;
                    }
                }
            }
        }
        return all;
    }

    /** A key as it is written, ready for what follows. */
    private String written(Term term, int column) {
        String under = "\n" + " ".repeat(column + 2);
        if (json) {
            String key = quoted(term.key()) + ": ";
            return switch (term.kind()) {
                case TRUTH, FIGURE, CORES -> key + CARET;
                case LIST -> key + "[\"" + CARET + "\"]";
                case PARTS, PAIRS, NAMED -> key + "{" + under + CARET + "\n" + " ".repeat(column) + "}";
                default -> key + "\"" + CARET + "\"";
            };
        }
        return switch (term.kind()) {
            case LIST -> term.key() + ":" + under + "- " + CARET;
            case PARTS, PAIRS, NAMED -> term.key() + ":" + under + CARET;
            default -> term.key() + ": " + CARET;
        };
    }

    /** In JSON a name stands between quotes, and the first of them may be typed already. */
    protected final String quoted(String word) {
        return (open() ? "" : "\"") + word + (open() && caret < text.length() && text.charAt(caret) == '"' ? "" : "\"");
    }

    /** Whether what is typed stands behind a quote. */
    protected final boolean open() {
        int from = place.from();
        return from > 0 && (text.charAt(from - 1) == '"' || text.charAt(from - 1) == '\'');
    }

    /** How far to the right the word that is typed begins. */
    protected final int column() {
        return place.from() - (text.lastIndexOf('\n', caret - 1) + 1);
    }

    protected static void name(List<Hint> all, String insert, String label, String said, String typed) {
        if (starts(label, typed)) {
            all.add(new Hint(insert, label, said, Kind.NAME));
        }
    }

    /** The usual things of a list. */
    protected final void listed(List<Hint> all, List<String> list, String typed) {
        Term term = book.term(key(list));
        if (term != null) {
            term.values().stream().filter(one -> starts(one, typed)).forEach(one -> all.add(new Hint(one, one, "", Kind.VALUE)));
        }
    }

    /** @return the image whose versions are missing, empty when none are */
    protected String values(List<Hint> all, List<String> path, String typed) {
        Term term = book.term(key(path));
        if (term == null) {
            return "";
        }
        boolean bare = term.kind() == Book.Kind.TRUTH || term.kind() == Book.Kind.FIGURE;
        for (String one : term.kind() == Book.Kind.TRUTH ? List.of("true", "false") : term.values()) {
            if (starts(one, typed)) {
                // "no" alone means false to YAML, and a text of JSON always stands between quotes.
                boolean quoted = !open() && !bare && (json || one.equals("no") || one.equals("none"));
                all.add(new Hint(quoted ? "\"" + one + "\"" : one, one, "", Kind.VALUE));
            }
        }
        return "";
    }

    /** @param own the images the file names already */
    protected final String images(List<Hint> all, Collection<String> own, String typed) {
        int colon = typed.indexOf(':', typed.lastIndexOf('/') + 1);
        if (colon > 0) {
            String image = typed.substring(0, colon);
            List<String> tags = versions.apply(image);
            if (tags == null) {
                return image;
            }
            tags.stream().filter(one -> one.startsWith(typed.substring(colon + 1))).limit(40)
                    .forEach(one -> all.add(new Hint(image + ":" + one, one, "", Kind.VALUE)));
            return "";
        }
        own.stream().filter(one -> !one.isEmpty() && starts(one, typed)).distinct().forEach(one -> all.add(new Hint(one, one, "", Kind.VALUE)));
        for (ReadyMade one : ReadyMade.ALL) {
            String its = one.image() + ":" + one.tag();
            if ((starts(one.image(), typed) || starts(Box.program(one.image()), typed)) && all.stream().noneMatch(hint -> hint.label().equals(its))) {
                all.add(new Hint(its, its, "", Kind.VALUE));
            }
        }
        return "";
    }

    /** What the line of the caret sets. @return null on a line that sets nothing known */
    public static Said said(Book book, String text, int caret) {
        return said(book, text, caret, Function.identity());
    }

    protected static Said said(Book book, String text, int caret, Function<List<String>, List<String>> where) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        int end = text.indexOf('\n', caret);
        String line = text.substring(start, end < 0 ? text.length() : end);
        Matcher key = KEY.matcher(line);
        List<String> path = new ArrayList<>(YamlPlace.of(text, key.find() ? start + key.end() : caret).path());
        while (!path.isEmpty() && path.get(path.size() - 1).equals("[]")) {
            path.remove(path.size() - 1);
        }
        if (line.isBlank() || line.strip().startsWith("#")) {
            return null;
        }
        Term term = book.term(where.apply(path));
        return term == null || term.said().isEmpty() ? null : new Said(term.key(), term.said());
    }
}
