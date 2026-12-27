package com.kubo.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoBook.Place;
import com.kubo.databases.mongo.MongoBook.Word;
import com.kubo.databases.mongo.MongoText.Token;
import com.kubo.databases.mongo.Shape.Field;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.Hints.Kind;
import com.kubo.docker.Hints.Said;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

/** What fits where somebody is while they write to a MongoDB: names that are there, words it knows, values that were seen. */
public final class MongoHints {

    /** What the text is: the documents looked for, an order, one document, stages, or commands of the shell. */
    public enum Mode { FILTER, SORT, DOCUMENT, STAGES, SHELL }

    /**
     * What is known of the database.
     *
     * @param box   the collection the text is about, empty when the text says which
     * @param boxes the names of all of them
     * @param shape what the documents of one of them look like, null when nobody looked
     */
    public record About(Mode mode, String box, List<String> boxes, Function<String, Shape> shape) {
    }

    /** @param key what led there: a field, a word of MongoDB, or the name of a method with where one is in it */
    private record Frame(char mark, String key, int item) {
    }

    /** Something wrong. @param instead what was meant, empty when it is not known */
    public record Wrong(int line, int from, int to, boolean grave, String words, String instead) {
    }

    private MongoHints() {
    }

    // Where one is

    private record Spot(List<Frame> way, String box, String key, boolean value, boolean after) {
        Frame last() {
            return way.isEmpty() ? null : way.get(way.size() - 1);
        }

        String up(int steps) {
            int at = way.size() - 1 - steps;
            return at < 0 ? "" : way.get(at).key();
        }
    }

    private static Spot spot(String text, int from) {
        List<Token> all = MongoText.tokens(text.substring(0, from)).stream().filter(one -> one.kind() != MongoText.Kind.NOTE).toList();
        List<Frame> way = new ArrayList<>();
        String key = "";
        String box = "";
        boolean value = false;
        for (int i = 0; i < all.size(); i++) {
            Token one = all.get(i);
            Token before = i == 0 ? null : all.get(i - 1);
            if (one.kind() != MongoText.Kind.MARK) {
                if (way.isEmpty() && one.text().equals("db") && (before == null || !before.is("."))) {
                    box = "";
                } else if (way.isEmpty() && before != null && before.is(".")) {
                    boolean method = i + 1 < all.size() && all.get(i + 1).is("(");
                    if (!method) {
                        box = box.isEmpty() ? one.text() : box + "." + one.text();
                    }
                }
                key = one.text().replaceAll("^[\"']|[\"']$", "");
                continue;
            }
            switch (one.text()) {
                case "(" -> {
                    if (key.equals("getCollection") && i + 1 < all.size()) {
                        box = all.get(i + 1).text().replaceAll("^[\"']|[\"']$", "");
                    }
                    way.add(new Frame('(', key, 0));
                    key = "";
                }
                case "{", "[" -> {
                    way.add(new Frame(one.text().charAt(0), value || way.isEmpty() ? value ? key : "" : "", 0));
                    key = "";
                    value = false;
                }
                case ")", "}", "]" -> {
                    if (!way.isEmpty()) {
                        way.remove(way.size() - 1);
                    }
                    value = false;
                }
                case ":" -> value = true;
                case "," -> {
                    value = false;
                    if (!way.isEmpty()) {
                        Frame its = way.remove(way.size() - 1);
                        way.add(new Frame(its.mark(), its.key(), its.item() + 1));
                    }
                }
                default -> {
                }
            }
        }
        return new Spot(way, box, key, value, !all.isEmpty() && all.get(all.size() - 1).is("."));
    }

    // What is proposed

    public static Ask ask(About about, String text, int caret) {
        int from = caret;
        while (from > 0 && (Character.isLetterOrDigit(text.charAt(from - 1)) || "_$.".indexOf(text.charAt(from - 1)) >= 0)) {
            from--;
        }
        char next = caret < text.length() ? text.charAt(caret) : '\n';
        if (Character.isLetterOrDigit(next) || next == '_') {
            return null;
        }
        String typed = text.substring(from, caret);
        char quote = from > 0 ? text.charAt(from - 1) : ' ';
        boolean quoted = quote == '"' || quote == '\'';
        if (about.mode() == Mode.SHELL) {
            Ask its = shell(about, text, from, typed);
            if (its != null) {
                return its;
            }
        }
        Spot at = spot(text, quoted ? from - 1 : from);
        String box = about.mode() == Mode.SHELL ? at.box() : about.box();
        Shape shape = about.shape().apply(box);
        shape = shape == null ? Shape.NONE : shape;
        List<Hint> all = new ArrayList<>();
        if (quoted && typed.startsWith("$")) {
            // A field is named by its way behind a dollar.
            for (Field one : shape.every()) {
                add(all, "$" + one.path(), "$" + one.path(), kinds(one), Kind.NAME, typed);
            }
            return done(from, typed, true, all);
        }
        if (quoted && at.value() && List.of("from", "$out", "into", "$unionWith", "coll").contains(at.key())) {
            about.boxes().forEach(one -> add(all, one, one, "", Kind.NAME, typed));
            return done(from, typed, true, all);
        }
        if (quoted && at.value() && at.key().equals("$type")) {
            MongoBook.KINDS.forEach(one -> add(all, one, one, "", Kind.VALUE, typed));
            return done(from, typed, true, all);
        }
        if (quoted && at.value() && List.of("localField", "foreignField", "path").contains(at.key()) || quoted && at.last() != null
                && at.last().key().equals("distinct")) {
            shape.every().forEach(one -> add(all, one.path(), one.path(), kinds(one), Kind.NAME, typed));
            return done(from, typed, true, all);
        }
        if (at.last() == null || at.last().mark() == '(' || at.last().mark() == '[') {
            return about.mode() != Mode.SHELL && at.way().isEmpty() && text.isBlank() && !quoted ? new Ask(from, typed, false, "", List.of(new Hint(
                    about.mode() == Mode.STAGES ? "[\n  { \u0001 }\n]" : "{ \u0001 }", about.mode() == Mode.STAGES ? "[ { } ]" : "{ }", "",
                    Kind.READY))) : at.last() != null && at.last().mark() == '[' && at.value() ? null : null;
        }
        if (at.value()) {
            return quoted ? values(shape, path(at), from, typed, true) : values(shape, path(at), from, typed, false);
        }
        names(all, about.mode(), at, shape, typed, quoted);
        return done(from, typed, false, all);
    }

    private static Ask done(int from, String typed, boolean value, List<Hint> all) {
        return all.isEmpty() ? null : new Ask(from, typed, value, "", all);
    }

    private static void add(List<Hint> all, String insert, String label, String said, Kind kind, String typed) {
        String low = label.toLowerCase(Locale.ROOT);
        String its = typed.toLowerCase(Locale.ROOT);
        if (low.startsWith(its) || its.length() > 1 && (low.contains(its) || said.toLowerCase(Locale.ROOT).contains(its))) {
            all.add(low.startsWith(its) ? firsts(all, its) : all.size(), new Hint(insert, label, said, kind));
        }
    }

    /** After those that begin the same way. */
    private static int firsts(List<Hint> all, String typed) {
        int at = 0;
        while (at < all.size() && all.get(at).label().toLowerCase(Locale.ROOT).startsWith(typed)) {
            at++;
        }
        return at;
    }

    private static String kinds(Field its) {
        int share = (int) Math.round(its.share() * 100);
        return its.kind() + (share < 100 ? "  \u00b7  " + share + " %" : "");
    }

    private static Ask shell(About about, String text, int from, String typed) {
        // "db.ord" and "db.orders.fi" are one word here.
        int dot = typed.lastIndexOf('.');
        String head = dot < 0 ? "" : typed.substring(0, dot);
        List<Hint> all = new ArrayList<>();
        Spot at = spot(text, from);
        if (!at.way().isEmpty()) {
            return null;
        }
        if (dot < 0) {
            if (text.substring(0, from).isBlank() || text.substring(0, from).stripTrailing().endsWith(";") || text.charAt(from - 1) == '\n') {
                add(all, "db.", "db", t("this database"), Kind.KEY, typed);
                add(all, "show collections", "show collections", "", Kind.KEY, typed);
                add(all, "use ", "use", t("another database"), Kind.KEY, typed);
            }
            return typed.isEmpty() && !text.isBlank() ? null : done(from, typed, false, all);
        }
        String rest = typed.substring(dot + 1);
        int start = from + dot + 1;
        if (head.equals("db")) {
            for (String one : about.boxes()) {
                boolean plain = one.matches("[A-Za-z_][A-Za-z0-9_.]*");
                add(all, plain ? one : "getCollection(" + MongoText.quoted(one) + ")", one, "", Kind.NAME, rest);
            }
            for (Word one : MongoBook.of(Place.BASE)) {
                add(all, one.insert(), one.name(), one.does(), Kind.KEY, rest);
            }
            return done(start, rest, false, all);
        }
        if (head.startsWith("db.") || head.isEmpty()) {
            boolean chained = head.isEmpty();
            for (Word one : MongoBook.of(Place.METHOD)) {
                boolean after = List.of("sort", "limit", "skip", "count", "explain").contains(one.name());
                if (after == chained) {
                    add(all, one.insert(), one.name(), one.does(), Kind.KEY, rest);
                }
            }
            return done(start, rest, false, all);
        }
        return null;
    }

    private static boolean word(String key) {
        return key.startsWith("$");
    }

    /** The field one is in, by its whole way. */
    private static String path(Spot at) {
        StringBuilder all = new StringBuilder();
        for (Frame one : at.way()) {
            if (one.mark() != '(' && !one.key().isEmpty() && !word(one.key())) {
                all.append(all.isEmpty() ? "" : ".").append(one.key());
            }
        }
        if (!at.key().isEmpty() && !word(at.key())) {
            all.append(all.isEmpty() ? "" : ".").append(at.key());
        }
        return all.toString();
    }

    private static void words(List<Hint> all, Place place, String typed, boolean quoted) {
        for (Word one : MongoBook.of(place)) {
            add(all, quoted ? one.name() : one.insert(), one.name(), one.does(), Kind.KEY, typed);
        }
    }

    private static void fields(List<Hint> all, Shape shape, String typed, boolean quoted, String end) {
        for (Field one : shape.every()) {
            String name = quoted ? one.path() : MongoText.name(one.path()) + ": " + end;
            add(all, name, one.path(), kinds(one), Kind.NAME, typed);
        }
    }

    private static void names(List<Hint> all, Mode mode, Spot at, Shape shape, String typed, boolean quoted) {
        Frame last = at.last();
        String key = last.key();
        Frame up = at.way().size() < 2 ? null : at.way().get(at.way().size() - 2);
        boolean top = at.way().size() == 1 && mode != Mode.SHELL && mode != Mode.STAGES;
        String method = up != null && up.mark() == '(' ? up.key() : "";
        if (up != null && up.mark() == '[' && (at.way().size() == 2 && mode == Mode.STAGES || at.way().size() == 3 && at.up(2).equals("aggregate")
                || at.way().size() > 3 && (up.key().equals("pipeline") || at.up(2).equals("$facet")))) {
            words(all, Place.STAGE, typed, quoted);
            return;
        }
        if (mode == Mode.DOCUMENT && top || method.startsWith("insert")) {
            fields(all, shape, typed, quoted, "");
            return;
        }
        if (mode == Mode.SORT && top || method.equals("sort") || method.equals("createIndex") && up.item() == 0 || key.equals("$sort") || key.equals(
                "$project")) {
            fields(all, shape, typed, quoted, method.equals("createIndex") || key.equals("$project") ? "1" : "-1");
            if (key.equals("$project")) {
                words(all, Place.MADE, typed, quoted);
            }
            return;
        }
        if (method.equals("createIndex")) {
            words(all, Place.OPTION, typed, quoted);
            return;
        }
        if (method.startsWith("update") && up.item() == 1) {
            words(all, Place.UPDATE, typed, quoted);
            return;
        }
        if (MongoBook.word(key, Place.UPDATE) != null && at.up(1).startsWith("update")) {
            fields(all, shape, typed, quoted, "");
            return;
        }
        if (key.equals("$group")) {
            add(all, "_id: \"$\u0001\"", "_id", t("what they share"), Kind.KEY, typed);
            return;
        }
        if (at.up(1).equals("$group")) {
            words(all, key.equals("_id") ? Place.MADE : Place.SUM, typed, quoted);
            return;
        }
        if (key.equals("$lookup")) {
            for (String one : List.of("from", "localField", "foreignField", "as", "let", "pipeline")) {
                add(all, one + ": \"\u0001\"", one, "", Kind.KEY, typed);
            }
            return;
        }
        if (List.of("$set", "$addFields").contains(key)) {
            fields(all, shape, typed, quoted, "");
            return;
        }
        if (List.of("$addFields", "$set", "$project", "$expr").contains(at.up(1)) || key.equals("$expr")) {
            words(all, Place.MADE, typed, quoted);
            return;
        }
        // What is left is a question: at its top or inside "all of them" a field comes first, inside of a field its words do.
        boolean question = top || !method.isEmpty() || key.equals("$match") || key.isEmpty() && up != null && up.mark() == '['
                && MongoBook.word(up.key(), Place.LOGIC) != null || key.equals("$elemMatch") || key.equals("validator");
        if (question) {
            fields(all, shape, typed, quoted, "");
            words(all, Place.LOGIC, typed, quoted);
        } else if (!word(key) || key.equals("$not")) {
            words(all, Place.QUERY, typed, quoted);
        }
    }

    /** The values a field was seen with, and the ways to write one of its kind. */
    private static Ask values(Shape shape, String path, int from, String typed, boolean quoted) {
        Field its = shape.at(path);
        List<Hint> all = new ArrayList<>();
        if (its != null) {
            for (Object one : its.some()) {
                String said = one instanceof String text ? quoted ? text : MongoText.quoted(text) : MongoText.plain(one);
                if (said.length() < 70 && (!quoted || one instanceof String)) {
                    add(all, said, said, "", Kind.VALUE, typed);
                }
            }
            if (!quoted) {
                if (its.kinds().containsKey("date")) {
                    add(all, "ISODate(\"" + java.time.LocalDate.now(java.time.ZoneOffset.UTC) + "\")", "ISODate(\"\u2026\")", t("a moment"),
                            Kind.READY,
                            typed);
                    add(all, "{ $gte: ISODate(\"" + java.time.LocalDate.now(java.time.ZoneOffset.UTC).minusDays(7) + "\") }",
                            "{ $gte: ISODate(\u2026) }",
                            t("since"), Kind.READY, typed);
                }
                if (its.list()) {
                    add(all, "{ $elemMatch: { \u0001 } }", "{ $elemMatch: { } }", t("one of its items is all of that at once"), Kind.READY, typed);
                }
                add(all, "{ \u0001 }", "{ }", t("more than a value: {0}", "$gt, $in, $exists"), Kind.READY, typed);
            }
        }
        return done(from, typed, true, all);
    }

    // What is said of the place

    public static Said said(String text, int caret) {
        Token its = null;
        for (Token one : MongoText.tokens(text)) {
            if (one.from() > caret) {
                break;
            }
            String bare = one.text().replaceAll("^[\"']|[\"']$", "");
            if (one.kind() != MongoText.Kind.NOTE && MongoBook.word(bare) != null && (bare.startsWith("$") || one.to() < text.length()
                    && text.charAt(one.to()) == '(' && one.from() > 0 && text.charAt(one.from() - 1) == '.')) {
                int line = text.lastIndexOf('\n', Math.max(0, caret - 1));
                its = one.from() > line ? one : its != null && its.from() > line ? its : null;
            }
        }
        if (its == null) {
            return null;
        }
        String bare = its.text().replaceAll("^[\"']|[\"']$", "");
        Word word = MongoBook.word(bare);
        return new Said(bare, word.does());
    }

    // What is wrong

    public static List<Wrong> wrong(About about, String text) {
        List<Wrong> all = new ArrayList<>();
        try {
            switch (about.mode()) {
                case SHELL -> {
                    for (MongoShell.Call one : MongoShell.read(text)) {
                        if (!one.box().isEmpty() && one.base().isEmpty() && !about.boxes().isEmpty() && !about.boxes().contains(one.box())
                                && one.act() == MongoShell.Act.READ) {
                            String near = about.boxes().stream().filter(its -> MongoBook.far(its, one.box()) < 3).findFirst().orElse("");
                            int from = text.indexOf(one.box(), one.from());
                            all.add(new Wrong(line(text, one.from()), Math.max(one.from(), from), Math.max(one.from(), from) + one.box().length(),
                                    false,
                                    t("no collection is called {0}", one.box()), near));
                        }
                    }
                }
                case STAGES -> {
                    if (!text.isBlank() && !(MongoText.read(text) instanceof List<?>)) {
                        all.add(new Wrong(1, 0, 1, true, t("the stages stand between [ and ]"), ""));
                    }
                }
                default -> MongoText.document(text);
            }
        } catch (MongoText.Wrong wrong) {
            all.add(new Wrong(wrong.line(text), wrong.at(), wrong.at(), true, wrong.getMessage(), ""));
        }
        for (Token one : MongoText.tokens(text)) {
            String bare = one.text().replaceAll("^[\"']|[\"']$", "");
            if ((one.kind() == MongoText.Kind.OPERATOR || one.kind() == MongoText.Kind.KEY && bare.startsWith("$")) && !MongoBook.known(bare)
                    && !bare.startsWith("$$")) {
                String near = MongoBook.near(bare);
                all.add(new Wrong(line(text, one.from()), one.from(), one.to(), false, t("{0} is no word of mongodb kubo knows", bare),
                        near == null ? ""
                        : near));
            }
        }
        return all;
    }

    private static int line(String text, int at) {
        return 1 + (int) text.substring(0, Math.min(at, text.length())).chars().filter(one -> one == '\n').count();
    }

    /** The question with one more thing asked of a field. @return the text with it */
    public static String with(String text, String path, Object asked) {
        Map<String, Object> its;
        try {
            its = MongoText.document(text);
        } catch (MongoText.Wrong wrong) {
            its = new java.util.LinkedHashMap<>();
        }
        its.put(path, asked);
        return MongoText.line(its);
    }
}
