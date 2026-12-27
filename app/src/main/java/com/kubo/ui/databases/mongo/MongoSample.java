package com.kubo.ui.databases.mongo;

import com.kubo.databases.Held;
import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.Shape;
import com.kubo.databases.sql.Scheme;
import com.kubo.ui.databases.sql.SchemeSample;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javafx.scene.Node;

/** A MongoDB that never was, for the previews. */
public final class MongoSample {

    private MongoSample() {
    }

    /** One collection that leads to nearly all the others, by many of its fields. */
    public static Node map(Held held) {
        Scheme scheme = SchemeSample.people();
        List<Box> boxes = new ArrayList<>();
        Map<String, Shape> shapes = new LinkedHashMap<>();
        List<Shape.Link> links = new ArrayList<>();
        int i = 3;
        for (Scheme.Table one : scheme.tables()) {
            boxes.add(new Box("shop", one.name(), Box.Kind.BOX, i, 4096L * i, 8192L * i, 900, List.of(), Map.of(), ""));
            shapes.put(one.name(), Shape.of(List.of(document(i))));
            one.links().forEach(link -> links.add(new Shape.Link(one.name(), link.from().get(0), link.table(), 9, 9)));
            i = i * 7 % 31 + 2;
        }
        BoxMap map = new BoxMap();
        map.show(new MongoRoom(held, "shop", null, boxes, shapes, links, List.of()), List.of());
        return map;
    }

    private static Map<String, Object> document(int seed) {
        Map<String, Object> its = new LinkedHashMap<>();
        its.put("_id", new Bson.Id("6b2ff872f4ac22f3a1e21a0" + seed % 10));
        String[] names = {"name", "description", "address", "city", "open", "score", "since", "tags", "phone", "place", "pictures", "note", "price",
            "currency", "updatedAt"};
        for (int i = 0; i < 6 + seed % 9; i++) {
            its.put(names[i], i % 5 == 4 ? (Object) true : i % 5 == 3 ? (Object) (seed * i) : i % 7 == 6 ? new ArrayList<>(List.of("a", "b"))
                    : "words ".repeat(1 + (seed + i) % 5));
        }
        return its;
    }
}
