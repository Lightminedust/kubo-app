package com.kubo.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.RedisBook.Act;
import com.kubo.databases.redis.RedisBook.Word;
import com.kubo.docker.Hints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Said;
import com.kubo.docker.Hints.Kind;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/** Commands as somebody writes them, one on each line: cut into their words, with what can be written next and what is wrong in them. */
public final class RedisLines {

    /**
     * A word of a line.
     *
     * @param start where it begins, its quote included
     * @param open  its quote was never closed
     */
    public record Piece(int start, int end, byte[] bytes, boolean quoted, boolean open) {
        public String text() {
            return Value.shown(bytes);
        }
    }

    /** @param line counted from 1 */
    public record Wrong(int line, boolean grave, String words) {
    }

    private static final int PROPOSED = 60;

    private RedisLines() {
    }

    /** The words of a line, as redis-cli reads them: in quotes, a backslash writes what cannot be typed. */
    public static List<Piece> cut(String line) {
        List<Piece> all = new ArrayList<>();
        int at = 0;
        while (at < line.length()) {
            if (Character.isWhitespace(line.charAt(at))) {
                at++;
                continue;
            }
            int start = at;
            ByteArrayOutputStream word = new ByteArrayOutputStream();
            boolean quoted = false;
            boolean open = false;
            while (at < line.length() && !Character.isWhitespace(line.charAt(at))) {
                char c = line.charAt(at);
                if (c != '"' && c != '\'') {
                    int end = at;
                    while (end < line.length() && !Character.isWhitespace(line.charAt(end)) && line.charAt(end) != '"' && line.charAt(end) != '\'') {
                        end++;
                    }
                    word.writeBytes(line.substring(at, end).getBytes(StandardCharsets.UTF_8));
                    at = end;
                    continue;
                }
                quoted = true;
                open = true;
                at++;
                StringBuilder plain = new StringBuilder();
                while (at < line.length()) {
                    char in = line.charAt(at);
                    if (in == c) {
                        open = false;
                        at++;
                        break;
                    }
                    if (in == '\\' && at + 1 < line.length()) {
                        char next = line.charAt(at + 1);
                        if (c == '\'' && next != '\'') {
                            plain.append(in);
                            at++;
                            continue;
                        }
                        if (next == 'x' && at + 3 < line.length() && line.substring(at + 2, at + 4).matches("[0-9a-fA-F]{2}")) {
                            word.writeBytes(plain.toString().getBytes(StandardCharsets.UTF_8));
                            plain.setLength(0);
                            word.write(Integer.parseInt(line.substring(at + 2, at + 4), 16));
                            at += 4;
                            continue;
                        }
                        plain.append(switch (next) {
                            case 'n' -> '\n';
                            case 'r' -> '\r';
                            case 't' -> '\t';
                            case 'a' -> '\u0007';
                            case 'b' -> '\b';
                            default -> next;
                        });
                        at += 2;
                        continue;
                    }
                    plain.append(in);
                    at++;
                }
                word.writeBytes(plain.toString().getBytes(StandardCharsets.UTF_8));
            }
            all.add(new Piece(start, at, word.toByteArray(), quoted, open));
        }
        return all;
    }

    public static boolean blank(String line) {
        return line.isBlank() || line.strip().startsWith("#");
    }

    private static List<String> texts(List<Piece> pieces) {
        return pieces.stream().map(Piece::text).toList();
    }

    /** The keys a line changes, as Redis has them; empty when it only reads, or when nobody can tell. */
    public static List<byte[]> touched(List<Piece> pieces) {
        List<String> words = texts(pieces);
        Word its = RedisBook.of(words);
        return its == null || its.act() != Act.WRITE ? List.of() : RedisBook.keys(words).stream().map(at -> pieces.get(at).bytes()).toList();
    }

    /** What the line does, null when it is not known. */
    public static Word word(List<Piece> pieces) {
        return RedisBook.of(texts(pieces));
    }

    // What can be written next

    /**
     * @param keys   the names that begin like this one, or hold it
     * @param fields the fields of a key, or its members: empty when they were not read
     */
    public static Ask ask(String text, int caret, Function<String, List<String>> keys, Function<String, List<String>> fields) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        String line = text.substring(start, caret);
        if (line.strip().startsWith("#")) {
            return null;
        }
        List<Piece> pieces = cut(line);
        boolean fresh = line.isEmpty() || Character.isWhitespace(line.charAt(line.length() - 1))
                && (pieces.isEmpty() || !pieces.get(pieces.size() - 1).open());
        Piece last = fresh || pieces.isEmpty() ? null : pieces.get(pieces.size() - 1);
        String typed = last == null ? "" : last.text();
        int from = start + (last == null ? line.length() : last.start());
        List<String> words = new ArrayList<>(texts(pieces));
        int at = last == null ? words.size() : words.size() - 1;
        List<Hint> all = new ArrayList<>();
        if (at == 0 || at == 1 && RedisBook.opens(words.get(0)) && RedisBook.all().get(words.get(0).toUpperCase(Locale.ROOT)) == null) {
            commands(all, at == 0 ? "" : words.get(0).toUpperCase(Locale.ROOT) + " ", typed);
            return new Ask(from, typed, false, "", all);
        }
        if (last == null) {
            words.add("");
        }
        Word its = RedisBook.of(words);
        if (its == null) {
            return null;
        }
        if (RedisBook.keys(words).contains(at)) {
            for (String key : keys.apply(typed)) {
                all.add(new Hint(quoted(key), key, "", Kind.NAME));
            }
        } else {
            String upper = typed.toUpperCase(Locale.ROOT);
            for (String option : options(its.needs())) {
                if (option.startsWith(upper) && words.stream().noneMatch(option::equalsIgnoreCase)) {
                    all.add(new Hint(option + " ", option, "", Kind.VALUE));
                }
            }
            if (at == its.long0() + 1 && List.of("field", "member", "element").stream().anyMatch(one -> its.needs().startsWith("key " + one)
                    || its.needs().startsWith("key [" + one))) {
                String low = typed.toLowerCase(Locale.ROOT);
                fields.apply(words.get(its.long0())).stream().filter(one -> one.toLowerCase(Locale.ROOT).contains(low)).limit(PROPOSED)
                        .forEach(one -> all.add(new Hint(quoted(one), one, "", Kind.KEY)));
            }
        }
        return new Ask(from, typed, true, "", all.subList(0, Math.min(PROPOSED, all.size())));
    }

    /** A command is found by its name or by what it does: "queue" gives nothing, "head" gives LPUSH and LPOP. */
    private static void commands(List<Hint> all, String before, String typed) {
        String upper = typed.toUpperCase(Locale.ROOT);
        String low = typed.toLowerCase(Locale.ROOT);
        Set<Word> found = new LinkedHashSet<>();
        List<Word> words = RedisBook.all().values().stream().filter(one ->
                one.name().startsWith(before) && (!before.isEmpty() || !one.name().contains(" ")
                || typed.length() > 1)).toList();
        words.stream().filter(one -> one.name().startsWith(before + upper)).sorted(Comparator.comparingInt((Word one) -> one.name().length()))
                .forEach(found::add);
        if (typed.length() > 1) {
            words.stream().filter(one -> one.name().contains(upper)).forEach(found::add);
            words.stream().filter(one -> one.said().toLowerCase(Locale.ROOT).contains(low)).forEach(found::add);
        }
        found.stream().limit(PROPOSED).forEach(one -> all.add(new Hint(one.name().substring(before.length())
                + (one.needs().isEmpty() ? "" : " " + Hints.CARET),
                one.name().substring(before.length()), one.said(), Kind.KEY)));
    }

    /** The words in capitals among what follows a command. */
    private static List<String> options(String needs) {
        List<String> all = new ArrayList<>();
        for (String word : needs.split("[\\s\\[\\]|]+")) {
            if (word.matches("[A-Z]{2,}")) {
                all.add(word);
            }
        }
        return all;
    }

    /** A name as it is written in a line: between quotes when it needs them. */
    public static String quoted(String name) {
        return !name.isEmpty() && name.matches("[^\\s\"'\\\\]+") ? name : "\""
                + name.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r")
                .replace("\t", "\\t") + "\"";
    }

    /** What the line of the caret does, and what it still needs. */
    public static Said said(String text, int caret) {
        int start = text.lastIndexOf('\n', caret - 1) + 1;
        int end = text.indexOf('\n', caret);
        List<Piece> pieces = cut(text.substring(start, end < 0 ? text.length() : end));
        Word its = word(pieces);
        return its == null || its.said().isEmpty() ? null : new Said(its.name() + (its.needs().isEmpty() ? "" : " " + its.needs()), its.said());
    }

    // What is wrong

    public static List<Wrong> wrong(String text) {
        List<Wrong> all = new ArrayList<>();
        String[] lines = text.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (blank(lines[i])) {
                continue;
            }
            List<Piece> pieces = cut(lines[i]);
            Word its = word(pieces);
            String first = pieces.get(0).text().toUpperCase(Locale.ROOT);
            if (pieces.get(pieces.size() - 1).open()) {
                all.add(new Wrong(i + 1, true, t("a quote is not closed")));
            } else if (its == null) {
                if (RedisBook.opens(first)) {
                    all.add(new Wrong(i + 1, pieces.size() > 1, t("{0} wants one more word", first)));
                }
            } else if (missing(its, pieces.size())) {
                all.add(new Wrong(i + 1, true, t("it wants {0}", its.needs())));
            } else if (its.whole()) {
                all.add(new Wrong(i + 1, false, t("nobody else is answered while it runs")));
            } else if (its.act() == Act.END) {
                all.add(new Wrong(i + 1, false, its.said()));
            } else if (List.of("SUBSCRIBE", "PSUBSCRIBE", "MONITOR").contains(first)) {
                all.add(new Wrong(i + 1, true, t("it never ends")));
            }
        }
        return all;
    }

    /** Whether something it cannot do without is not there. */
    private static boolean missing(Word its, int words) {
        String needs = its.needs().replaceAll("\\[[^\\[\\]]*(?:\\[[^\\]]*])?[^\\[\\]]*]", " ").replaceAll("\\s*\\|\\s*\\S+", "").strip();
        int wanted = needs.isEmpty() ? 0 : needs.split("\\s+").length;
        return words - its.long0() < Math.min(wanted, 3);
    }
}
