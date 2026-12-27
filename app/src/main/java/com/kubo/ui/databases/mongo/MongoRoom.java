package com.kubo.ui.databases.mongo;

import com.kubo.databases.Db;
import com.kubo.databases.Held;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.MongoFacts;
import com.kubo.databases.mongo.Shape;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.Scheme.Kind;
import com.kubo.databases.sql.Scheme.Table;
import com.kubo.ui.databases.sql.SqlRoom;
import java.util.List;
import java.util.Map;

/**
 * What is known of a MongoDB while somebody looks at it.
 *
 * @param base   the database that is open, empty for none
 * @param facts  null as long as they were not read
 * @param boxes  null as long as they were not read
 * @param shapes what the documents of each collection look like, for those that were looked at
 */
record MongoRoom(Held held, String base, MongoFacts facts, List<Box> boxes, Map<String, Shape> shapes, List<Shape.Link> links, List<BoxFlaw> flaws) {

    static MongoRoom of(Held held) {
        return new MongoRoom(held, "", null, null, Map.of(), List.of(), List.of());
    }

    MongoRoom held(Held held) {
        return new MongoRoom(held, base, facts, boxes, shapes, links, flaws);
    }

    List<Box> all() {
        return boxes == null ? List.of() : boxes;
    }

    Box box(String name) {
        return all().stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
    }

    Shape shape(String box) {
        return shapes.getOrDefault(box, Shape.NONE);
    }

    List<Shape.Link> from(String box) {
        return links.stream().filter(one -> one.box().equals(box)).toList();
    }

    List<Shape.Link> into(String box) {
        return links.stream().filter(one -> one.to().equals(box)).toList();
    }

    List<BoxFlaw> flaws(Box box) {
        return flaws.stream().filter(one -> one.box() != null && one.box().name().equals(box.name())).toList();
    }

    List<MongoFacts.Base> bases() {
        return facts == null ? List.of() : facts.bases();
    }

    long bytes() {
        return all().stream().mapToLong(one -> Math.max(0, one.stored()) + one.indexed()).sum();
    }

    /** Its collections as they are placed: one leads to another by the fields that hold its names. */
    Scheme scheme() {
        return new Scheme(base, all().stream().map(one -> new Table("", one.name(), one.kind() == Box.Kind.VIEW ? Kind.VIEW
                : one.kind() == Box.Kind.SERIES ? Kind.STORED : Kind.TABLE, one.count(), Math.max(0, one.stored()), "", List.of(),
                from(one.name()).stream().map(its -> new Scheme.Link(its.path(), List.of(its.path()), "", its.to(), List.of("_id"), "")).toList(),
                List.of("_id"))).toList(), false);
    }

    /** The same as the page of those who get in knows it. */
    SqlRoom people() {
        return new SqlRoom(held, base, bases().stream().map(one -> new Db.Database(one.name(), Math.max(0, one.bytes()), 0, 0, one.system()))
                .toList(),
                Scheme.EMPTY, null, null, List.of());
    }
}
