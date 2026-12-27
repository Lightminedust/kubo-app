package com.kubo.databases.mongo;

import com.kubo.databases.mongo.Bson.Bytes;
import com.kubo.databases.mongo.Bson.Code;
import com.kubo.databases.mongo.Bson.Edge;
import com.kubo.databases.mongo.Bson.Exact;
import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.Bson.Pattern;
import com.kubo.databases.mongo.Bson.Stamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What the documents of a collection have in common, out of some of them: nothing else says it, as each may be different.
 *
 * @param read how many were looked at
 */
public record Shape(List<Field> fields, int read) {

    public static final Shape NONE = new Shape(List.of(), 0);

    /**
     * @param path    how it is asked for: "address.city"
     * @param kinds   the kinds of its values with how many have each, the most frequent first
     * @param present in how many of those it could be in it is
     * @param of      how many it could be in
     * @param list    it holds several, and what is inside is in each of them
     * @param some    values it has, each one once, the most frequent first
     * @param same    how many different ones were seen among those that were looked at
     */
    public record Field(String path, String name, Map<String, Integer> kinds, int present, int of, boolean list, List<Object> some, int same,
            List<Field> inside) {

        public Field {
            inside = List.copyOf(inside);
        }

        public String kind() {
            return kinds.keySet().stream().filter(one -> !one.equals("null")).findFirst().orElse("null");
        }

        public double share() {
            return of == 0 ? 0 : (double) present / of;
        }

        /** Whether it is always one of a few words. */
        public boolean few() {
            return present >= 8 && same <= 8 && same * 3 <= present && some.stream().allMatch(one -> one instanceof String || one instanceof Boolean);
        }
    }

    /** A field whose values are the names of documents of another collection: they were looked for there. */
    public record Link(String box, String path, String to, int found, int of) {
    }

    private static final int KEPT = 8;

    /** The word MongoDB has for the kind of a value. */
    public static String kind(Object its) {
        return switch (its) {
            case null -> "null";
            case String one -> "string";
            case Integer one -> "int";
            case Long one -> "long";
            case Double one -> "double";
            case Exact one -> "decimal";
            case Boolean one -> "bool";
            case Id one -> "objectId";
            case Instant one -> "date";
            case Map<?, ?> one -> "object";
            case List<?> one -> "array";
            case Bytes one -> one.uuid() != null ? "uuid" : "binData";
            case Pattern one -> "regex";
            case Stamp one -> "timestamp";
            case Code one -> "javascript";
            case Edge one -> one == Edge.UNDEFINED ? "undefined" : one == Edge.LEAST ? "minKey" : "maxKey";
            default -> its.getClass().getSimpleName().toLowerCase(java.util.Locale.ROOT);
        };
    }

    public static Shape of(List<Map<String, Object>> documents) {
        return new Shape(fields("", documents, 0), documents.size());
    }

    private static List<Field> fields(String path, Collection<Map<String, Object>> documents, int deep) {
        Map<String, List<Object>> all = new LinkedHashMap<>();
        for (Map<String, Object> one : documents) {
            one.forEach((name, value) -> all.computeIfAbsent(name, its -> new ArrayList<>()).add(value));
        }
        // Names that are values, as with one field for each day: they are no shape.
        if (all.size() > 60 && all.values().stream().filter(one -> one.size() == 1).count() > all.size() * 0.8) {
            List<Object> every = all.values().stream().flatMap(List::stream).toList();
            return List.of(field(path, "*", every, every.size(), deep));
        }
        List<Field> fields = new ArrayList<>();
        all.forEach((name, values) -> fields.add(field(path, name, values, documents.size(), deep)));
        return fields;
    }

    private static Field field(String path, String name, List<Object> values, int of, int deep) {
        String its = path.isEmpty() ? name : path + "." + name;
        Map<String, Integer> kinds = new LinkedHashMap<>();
        Map<Object, Integer> some = new LinkedHashMap<>();
        List<Map<String, Object>> inside = new ArrayList<>();
        boolean list = false;
        for (Object value : values) {
            kinds.merge(kind(value), 1, Integer::sum);
            if (value instanceof List<?> many) {
                list = true;
                for (Object one : many) {
                    if (one instanceof Map<?, ?>) {
                        inside.add(Bson.map(one));
                    } else if (some.size() < 300) {
                        some.merge(one == null ? "null" : one, 1, Integer::sum);
                    }
                }
            } else if (value instanceof Map<?, ?>) {
                inside.add(Bson.map(value));
            } else if (value != null && some.size() < 300) {
                some.merge(value, 1, Integer::sum);
            }
        }
        List<Object> kept = some.entrySet().stream().sorted(Map.Entry.<Object, Integer>comparingByValue().reversed()).limit(KEPT)
                .map(Map.Entry::getKey).toList();
        return new Field(its, name, sorted(kinds), values.size(), of, list, kept, some.size(), inside.isEmpty() || deep > 6 ? List.of()
                : fields(its, inside, deep + 1));
    }

    private static Map<String, Integer> sorted(Map<String, Integer> kinds) {
        Map<String, Integer> all = new LinkedHashMap<>();
        kinds.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed()).forEach(one -> all.put(one.getKey(),
                one.getValue()));
        return all;
    }

    /** Every field, those inside of others too, in the order they stand. */
    public List<Field> every() {
        List<Field> all = new ArrayList<>();
        fields.forEach(one -> every(one, all));
        return all;
    }

    private static void every(Field its, List<Field> all) {
        all.add(its);
        its.inside().forEach(one -> every(one, all));
    }

    public Field at(String path) {
        return every().stream().filter(one -> one.path().equals(path)).findFirst().orElse(null);
    }

    // What leads from one collection to another

    /** What has to be asked to know where a field leads. */
    public record Question(String box, String path, String to, List<Object> names) {
    }

    /**
     * Where the fields of each collection could lead: one that holds names as MongoDB makes them may lead anywhere, any other one only
     * where its own name says.
     */
    public static List<Question> questions(Map<String, Shape> shapes) {
        List<Question> all = new ArrayList<>();
        for (Map.Entry<String, Shape> one : shapes.entrySet()) {
            for (Field field : one.getValue().every()) {
                if (field.path().equals("_id") || field.some().isEmpty() || !field.inside().isEmpty()) {
                    continue;
                }
                List<Object> names = field.some().stream().limit(5).toList();
                boolean made = names.stream().allMatch(Id.class::isInstance);
                List<String> to = shapes.keySet().stream().filter(box -> !box.equals(one.getKey()) || made && !field.name().equals("id"))
                        .filter(box -> made || near(field.name(), box) && alike(shapes.get(box), names.get(0)))
                        .sorted(Comparator.comparing((String box) -> !near(field.name(), box))).limit(made ? 12 : 1).toList();
                to.forEach(box -> all.add(new Question(one.getKey(), field.path(), box, names)));
                if (all.size() > 400) {
                    return all;
                }
            }
        }
        return all;
    }

    private static boolean alike(Shape to, Object name) {
        Field id = to.at("_id");
        return id != null && id.kinds().containsKey(kind(name));
    }

    /** Whether a field is named after a collection: customerId, customer_id, customer for "customers". */
    static boolean near(String field, String box) {
        String its = field.replaceAll("(?i)[_-]?(ids?|refs?)$", "").replaceAll("[_-]", "").toLowerCase(java.util.Locale.ROOT);
        String to = box.substring(box.lastIndexOf('.') + 1).replaceAll("[_-]", "").toLowerCase(java.util.Locale.ROOT);
        if (its.isEmpty() || its.equals(field.toLowerCase(java.util.Locale.ROOT)) && its.length() < 3) {
            return false;
        }
        Set<String> all = new LinkedHashSet<>(List.of(to, to.replaceAll("ies$", "y"), to.replaceAll("es$", ""), to.replaceAll("s$", "")));
        return all.contains(its) || all.contains(its.replaceAll("s$", ""));
    }

    /** @param found how many of the names of each question are there */
    public static List<Link> links(List<Question> questions, List<Integer> found) {
        Map<String, Link> best = new LinkedHashMap<>();
        for (int i = 0; i < questions.size(); i++) {
            Question one = questions.get(i);
            int many = found.get(i);
            if (many * 2 >= one.names().size() && many > 0) {
                best.merge(one.box() + " " + one.path(), new Link(one.box(), one.path(), one.to(), many, one.names().size()), (was, now) ->
                        now.found() > was.found() ? now : was);
            }
        }
        return List.copyOf(best.values());
    }
}
