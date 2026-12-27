package com.kubo.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson.Exact;
import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.Bson.Pattern;
import com.kubo.databases.mongo.Shape.Field;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;

/**
 * What somebody types to find documents, turned into the question MongoDB is asked: words to look for anywhere, "total > 100 and city = Lyon",
 * or the question itself between { and }.
 */
public final class MongoAsk {

    private static final java.util.regex.Pattern ONE = java.util.regex.Pattern.compile(
            "^\\s*([A-Za-z_$][\\w$.-]*)\\s*(>=|<=|!=|=|>|<|~|\\bin\\b|\\bis\\b)\\s*(.*?)\\s*$", java.util.regex.Pattern.DOTALL
                    | java.util.regex.Pattern.CASE_INSENSITIVE);

    private MongoAsk() {
    }

    /** Throws {@link MongoText.Wrong} for a question that cannot be read. */
    public static Map<String, Object> read(String text, Shape shape) {
        String its = text.strip();
        if (its.isEmpty()) {
            return Map.of();
        }
        if (its.startsWith("{")) {
            return MongoText.document(its);
        }
        if (its.matches("[0-9a-fA-F]{24}")) {
            return doc("_id", new Id(its.toLowerCase(Locale.ROOT)));
        }
        List<Map<String, Object>> all = new ArrayList<>();
        for (String part : its.split("(?i)\\s+(and|et|&&)\\s+")) {
            Matcher one = ONE.matcher(part);
            Field field = one.matches() ? field(shape, one.group(1)) : null;
            if (field == null && one.matches() && !shape.fields().isEmpty() && !one.group(2).matches("(?i)in|is")) {
                throw new MongoText.Wrong(0, t("no document has a field {0}", one.group(1)));
            }
            all.add(field == null && !(one.matches() && !one.group(2).matches("(?i)in|is")) ? words(part, shape)
                    : asked(field == null ? one.group(1) : field.path(), field, one.group(2).toLowerCase(Locale.ROOT), one.group(3)));
        }
        if (all.size() == 1) {
            return all.get(0);
        }
        Map<String, Object> both = new LinkedHashMap<>();
        for (Map<String, Object> one : all) {
            for (Map.Entry<String, Object> each : one.entrySet()) {
                Object there = both.get(each.getKey());
                if (there == null) {
                    both.put(each.getKey(), each.getValue());
                } else if (there instanceof Map<?, ?> && each.getValue() instanceof Map<?, ?>) {
                    // Between two values: both are asked of the same field.
                    Map<String, Object> more = new LinkedHashMap<>(Bson.map(there));
                    more.putAll(Bson.map(each.getValue()));
                    both.put(each.getKey(), more);
                } else {
                    return doc("$and", List.copyOf(all));
                }
            }
        }
        return both;
    }

    private static Field field(Shape shape, String name) {
        Field exact = shape.at(name);
        return exact != null ? exact : shape.every().stream().filter(one -> one.path().equalsIgnoreCase(name)).findFirst().orElse(null);
    }

    private static Map<String, Object> asked(String path, Field field, String how, String typed) {
        if (how.equals("~")) {
            return doc(path, new Pattern(java.util.regex.Pattern.quote(typed).replaceAll("^\\\\Q|\\\\E$", "").replaceAll("([.*+?^${}()|\\[\\]\\\\/])",
                    "\\\\$1"), "i"));
        }
        if (how.equals("in")) {
            List<Object> any = new ArrayList<>();
            for (String one : typed.replaceAll("^[\\[(]|[])]$", "").split(",")) {
                any.add(value(field, one.strip()));
            }
            return doc(path, doc("$in", any));
        }
        Object value = value(field, typed);
        return switch (how) {
            case ">" -> doc(path, doc("$gt", value));
            case ">=" -> doc(path, doc("$gte", value));
            case "<" -> doc(path, doc("$lt", value));
            case "<=" -> doc(path, doc("$lte", value));
            case "!=" -> doc(path, doc("$ne", value));
            default -> doc(path, value);
        };
    }

    /** The value in the kind the field has: "42" is a figure in one collection and a word in the next. */
    static Object value(Field field, String typed) {
        String its = typed.strip();
        if (its.matches("(?s)\".*\"|'.*'") && its.length() > 1) {
            return its.substring(1, its.length() - 1);
        }
        if (its.equals("null")) {
            return null;
        }
        String kind = field == null ? "" : field.list() && !field.some().isEmpty() ? Shape.kind(field.some().get(0)) : field.kind();
        if (kind.equals("string")) {
            return its;
        }
        if (its.matches("[0-9a-fA-F]{24}")) {
            return new Id(its.toLowerCase(Locale.ROOT));
        }
        if (its.equals("true") || its.equals("false")) {
            return its.equals("true");
        }
        if (kind.equals("decimal") && its.matches("[+-]?\\d+(\\.\\d+)?")) {
            return Exact.of(its);
        }
        if (its.matches("[+-]?\\d{1,18}") && !kind.equals("date")) {
            long whole = Long.parseLong(its);
            return whole == (int) whole ? (Object) (int) whole : (Object) whole;
        }
        if (its.matches("[+-]?\\d*\\.\\d+")) {
            return Double.parseDouble(its);
        }
        if (its.matches("\\d{4}(-\\d{2}(-\\d{2}([T ]\\d{2}:\\d{2}(:\\d{2}(\\.\\d+)?)?Z?)?)?)?") && (kind.equals("date") || its.length() >= 10)) {
            String whole = its.length() == 4 ? its + "-01-01" : its.length() == 7 ? its + "-01" : its;
            String time = whole.length() == 10 ? whole + "T00:00:00Z" : whole.replace(' ', 'T').replaceAll("Z$", "") + (whole.length() == 16 ? ":00Z"
                    : "Z");
            try {
                return Instant.parse(time);
            } catch (java.time.format.DateTimeParseException never) {
                return its;
            }
        }
        if (its.startsWith("{") || its.startsWith("[") || its.matches("[A-Z]\\w+\\(.*\\)")) {
            return MongoText.read(its);
        }
        return its;
    }

    /** Words that may stand in any of the fields that hold words. */
    private static Map<String, Object> words(String text, Shape shape) {
        String its = text.strip();
        Pattern like = new Pattern(its.replaceAll("([.*+?^${}()|\\[\\]\\\\/])", "\\\\$1"), "i");
        List<Object> any = new ArrayList<>();
        for (Field one : shape.every()) {
            boolean text0 = one.kinds().containsKey("string") || one.list() && one.some().stream().anyMatch(String.class::isInstance);
            if (text0 && one.inside().isEmpty() && any.size() < 24 && !one.path().contains("*")) {
                any.add(doc(one.path(), like));
            }
        }
        if (its.matches("[+-]?\\d{1,18}(\\.\\d+)?")) {
            for (Field one : shape.every()) {
                if (List.of("int", "long", "double").contains(one.kind()) && any.size() < 32 && !one.path().contains("*")) {
                    any.add(doc(one.path(), value(one, its)));
                }
            }
        }
        if (any.isEmpty()) {
            throw new MongoText.Wrong(0, t("no field holds words"));
        }
        return any.size() == 1 ? Bson.map(any.get(0)) : doc("$or", any);
    }

    /** One more thing asked of a field, in the way it was asked so far. */
    public static String with(String text, Shape shape, String path, Object value) {
        String its = text.strip();
        if (its.startsWith("{")) {
            return MongoHints.with(its, path, value);
        }
        Object plain = value;
        boolean simple = plain instanceof String word && !word.isBlank() && !word.contains("\n") && !word.matches("(?i).*\\s(and|et|&&)\\s.*")
                || plain instanceof Number || plain instanceof Boolean || plain instanceof Id;
        if (!simple) {
            Map<String, Object> all = new LinkedHashMap<>();
            try {
                all.putAll(read(its, shape));
            } catch (MongoText.Wrong unread) {
                // What could not be read is not asked any more.
            }
            all.put(path, value);
            return MongoText.line(all);
        }
        String said = path + " = " + (plain instanceof Id id ? id.hex() : String.valueOf(plain));
        List<String> parts = new ArrayList<>();
        for (String one : its.isEmpty() ? new String[0] : its.split("(?i)\\s+(and|et|&&)\\s+")) {
            if (!one.strip().matches("(?i)" + java.util.regex.Pattern.quote(path) + "\\s*=.*")) {
                parts.add(one.strip());
            }
        }
        parts.add(said);
        return String.join(" and ", parts);
    }

    /** The fields a question is asked of: what an index would have to begin with. Those compared to one value come first. */
    public static List<String> fields(Map<String, Object> filter, Map<String, Object> sort) {
        List<String> same = new ArrayList<>();
        List<String> range = new ArrayList<>();
        filter.forEach((path, asked) -> {
            if (!path.startsWith("$") && !(asked instanceof Pattern)) {
                boolean between = asked instanceof Map<?, ?> map && map.keySet().stream().anyMatch(one -> String.valueOf(one).startsWith("$"))
                        && !map.containsKey("$eq") && !map.containsKey("$in");
                (between ? range : same).add(path);
            }
        });
        List<String> all = new ArrayList<>(same);
        sort.keySet().stream().filter(one -> !all.contains(one)).forEach(all::add);
        range.stream().filter(one -> !all.contains(one)).forEach(all::add);
        return all;
    }
}
