package com.kubo.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Shape.Field;
import com.kubo.databases.mongo.Shape.Link;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Questions worth asking, drawn from what the documents of a database look like. @param command as the shell of MongoDB takes it */
public record MongoReady(String said, String command) {

    public static List<MongoReady> of(List<Box> boxes, Map<String, Shape> shapes, List<Link> links, int most) {
        List<MongoReady> all = new ArrayList<>();
        for (Box box : boxes) {
            Shape shape = shapes.getOrDefault(box.name(), Shape.NONE);
            String db = MongoTalk.of(box.name());
            Field few = shape.fields().stream().filter(Field::few).findFirst().orElse(null);
            Field moment = shape.fields().stream().filter(one -> one.kind().equals("date")).findFirst().orElse(null);
            Field figure = shape.fields().stream().filter(one -> List.of("double", "decimal").contains(one.kind()) || one.name().matches(
                    "(?i).*(total|amount|price|sum|count|quantity).*") && List.of("int", "long").contains(one.kind())).findFirst().orElse(null);
            if (few != null) {
                all.add(new MongoReady(t("{0} by {1}", box.name(), few.name()), db + ".aggregate([\n  { $group: { _id: \"$" + few.path()
                        + "\", many: { $sum: 1 } } },\n  { $sort: { many: -1 } }\n])"));
            }
            if (moment != null) {
                String sum = figure == null ? "" : ", " + figure.name() + ": { $sum: \"$" + figure.path() + "\" }";
                all.add(new MongoReady(t("{0} by day", box.name()), db + ".aggregate([\n  { $group: { _id: { $dateTrunc: { date: \"$" + moment.path()
                        + "\", unit: \"day\" } }, many: { $sum: 1 }" + sum + " } },\n  { $sort: { _id: -1 } },\n  { $limit: 30 }\n])"));
            }
            Link link = links.stream().filter(one -> one.box().equals(box.name()) && !one.path().contains(".")).findFirst().orElse(null);
            if (link != null) {
                all.add(new MongoReady(t("{0} with their {1}", box.name(), link.to()), db + ".aggregate([\n  { $limit: 50 },\n  { $lookup: { from: "
                        + MongoText.quoted(link.to()) + ", localField: " + MongoText.quoted(link.path()) + ", foreignField: \"_id\", as: "
                        + MongoText.quoted(link.to().replace('.', '_')) + " } }\n])"));
            }
        }
        // One of each kind before a second one of any.
        List<MongoReady> mixed = new ArrayList<>();
        for (int turn = 0; turn < 3; turn++) {
            for (int i = turn; i < all.size(); i += 3) {
                mixed.add(all.get(i));
            }
        }
        return mixed.stream().limit(most).toList();
    }
}
