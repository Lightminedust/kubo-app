package com.kubo.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;

import com.kubo.databases.mongo.Shape.Field;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the documents of a collection have to be, drawn from those that are there: nothing that is right now would be refused. */
public final class MongoRule {

    private MongoRule() {
    }

    public static Map<String, Object> of(Shape shape) {
        return doc("$jsonSchema", object(shape.fields()));
    }

    private static Map<String, Object> object(List<Field> fields) {
        Map<String, Object> its = new LinkedHashMap<>();
        its.put("bsonType", "object");
        List<Object> always = new ArrayList<>(fields.stream().filter(one -> one.present() == one.of() && !one.name().equals("_id")).map(Field::name)
                .toList());
        if (!always.isEmpty()) {
            its.put("required", always);
        }
        Map<String, Object> all = new LinkedHashMap<>();
        for (Field one : fields) {
            if (!one.name().equals("*") && !one.name().equals("_id")) {
                all.put(one.name(), field(one));
            }
        }
        if (!all.isEmpty()) {
            its.put("properties", all);
        }
        return its;
    }

    private static Map<String, Object> field(Field its) {
        List<Object> kinds = new ArrayList<>(its.kinds().keySet().stream().map(MongoRule::named).distinct().toList());
        // A figure that was whole so far may not be the next time.
        if (kinds.contains("double") && !kinds.contains("int")) {
            kinds.add("int");
        }
        if (kinds.contains("int") && !kinds.contains("long")) {
            kinds.add("long");
        }
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("bsonType", kinds.size() == 1 ? kinds.get(0) : kinds);
        if (its.few() && its.kinds().size() == 1 && its.kind().equals("string") && its.present() >= 40) {
            rule.put("enum", its.some());
        }
        if (!its.inside().isEmpty() && its.kinds().size() == 1) {
            if (its.list()) {
                if (its.some().isEmpty()) {
                    rule.put("items", object(its.inside()));
                }
            } else {
                rule.putAll(object(its.inside()));
            }
        }
        return rule;
    }

    private static String named(String kind) {
        return kind.equals("uuid") ? "binData" : kind;
    }

    /** A document to fill in, with the fields most of them have. */
    public static Map<String, Object> blank(Shape shape) {
        Map<String, Object> its = new LinkedHashMap<>();
        Field id = shape.at("_id");
        its.put("_id", id == null || id.kind().equals("objectId") ? MongoText.fresh() : value(id));
        shape.fields().stream().filter(one -> one.share() >= 0.5 && !one.name().equals("_id") && !one.name().equals("*")).forEach(one ->
                its.put(one.name(), value(one)));
        return its;
    }

    private static Object value(Field its) {
        return switch (its.kind()) {
            case "string" -> its.few() ? its.some().get(0) : "";
            case "int" -> 0;
            case "long" -> 0L;
            case "double" -> 0.0;
            case "decimal" -> Bson.Exact.of("0");
            case "bool" -> false;
            case "date" -> java.time.Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
            case "object" -> {
                Map<String, Object> inside = new LinkedHashMap<>();
                its.inside().stream().filter(one -> one.share() >= 0.5 && !one.name().equals("*")).forEach(one -> inside.put(one.name(), value(one)));
                yield inside;
            }
            case "array" -> new ArrayList<>();
            default -> null;
        };
    }
}
