package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson;
import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.MongoText;
import com.kubo.databases.mongo.Shape;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.databases.DataWords;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import javafx.scene.paint.Color;

/** What the screen says of a MongoDB, in words and in colours. */
final class MongoWords {

    static final Color STRING = Color.web("#d5d5e2");
    static final Color FIGURE = Color.web("#ffb454");
    static final Color TRUTH = Color.web("#c9a8ff");
    static final Color MOMENT = Color.web("#5fd7af");
    static final Color NAME = Color.web("#9fdcff");
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private MongoWords() {
    }

    static Color ink(String kind) {
        return switch (kind) {
            case "string", "symbol" -> STRING;
            case "int", "long", "double", "decimal" -> FIGURE;
            case "bool" -> TRUTH;
            case "date", "timestamp" -> MOMENT;
            case "objectId", "uuid" -> NAME;
            case "object" -> FineSigns.BLUE;
            case "array" -> FineSigns.VIOLET;
            default -> FineSigns.DEAD;
        };
    }

    static Color ink(Object value) {
        return ink(Shape.kind(value));
    }

    /** A value in one line, as somebody reads it. */
    static String said(Object value) {
        return switch (value) {
            case null -> "null";
            case Instant moment -> WHEN.format(moment.atZone(ZoneId.systemDefault()));
            case Id id -> id.hex();
            case Map<?, ?> map -> "{ " + String.join(", ", map.keySet().stream().limit(8).map(String::valueOf).toList())
                    + (map.size() > 8 ? ", \u2026"
                    : "") + " }";
            case List<?> list when list.stream().noneMatch(one -> one instanceof Map<?, ?> || one instanceof List<?>) -> list.isEmpty() ? "[ ]" : "[ "
                    + String.join(", ", list.stream().limit(12).map(MongoWords::said).toList()) + (list.size() > 12 ? ", \u2026" : "") + " ]";
            case List<?> list -> "[ " + String.join(", ", Bson.map(list.get(0)).keySet().stream().limit(6).toList()) + " ]";
            case Bson.Bytes bytes when bytes.uuid() == null -> Figures.bytes(bytes.raw().length);
            case String text -> text;
            default -> MongoPaper.said(value);
        };
    }

    static String documents(long many) {
        return many < 0 ? "" : many == 1 ? t("1 document") : t("{0} documents", DataWords.many(many));
    }

    static String many(Box box) {
        return !box.refused().isEmpty() ? t("not read") : box.kind() == Box.Kind.VIEW ? Words.context("sql", "view")
                : box.kind() == Box.Kind.SERIES ? t("measures") : documents(box.count());
    }

    /** A question as the shell of MongoDB is asked it. */
    static String asked(Map<String, Object> filter, Map<String, Object> sort) {
        return "find(" + (filter.isEmpty() ? "" : MongoText.line(filter)) + ")" + (sort.isEmpty() ? "" : ".sort(" + MongoText.line(sort) + ")");
    }

    static Color ink(BoxFlaw flaw) {
        return flaw.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    static String said(BoxFlaw flaw) {
        String box = flaw.box() == null ? "" : flaw.box().name();
        return switch (flaw.kind()) {
            case NAKED -> t("whoever reaches it does everything");
            case HEADLESS -> t("nobody takes what is written");
            case GONE -> t("{0} does not answer", flaw.about());
            case LATE -> t("{0} is {1} late", flaw.about(), DataWords.lasts(flaw.figure()));
            case CROWDED -> t("{0} % of the connections are taken", flaw.figure());
            case IDLE -> t("{0}: {1} never helped", box, flaw.about());
            case TWICE -> t("{0}: {1} is there twice", box, flaw.about());
            case STAYS -> t("{0}: nothing ever goes away", box);
            case MIXED -> t("{0}.{1} is not always the same kind", box, flaw.about());
            case HEAVY -> t("{0}: documents of {1}", box, Figures.bytes(flaw.figure()));
        };
    }

    static String detail(BoxFlaw flaw) {
        return switch (flaw.kind()) {
            case NAKED -> t("no name, no password");
            case HEADLESS -> t("set {0} has no first server", flaw.about());
            case GONE, LATE -> t("one of the set");
            case CROWDED -> t("the next ones are turned away");
            case IDLE -> t("{0} days, and each write keeps it up to date", flaw.figure());
            case TWICE -> t("another index begins the same way") + (flaw.figure() > 0 ? "  \u00b7  " + Figures.bytes(flaw.figure()) : "");
            case STAYS -> t("{0} is no moment, its index cannot count from it", flaw.about());
            case MIXED -> flaw.figure() == 1 ? t("1 of those that were read") : t("{0} of those that were read", flaw.figure());
            case HEAVY -> t("on average, each read brings all of it");
        };
    }

    static String cure(BoxFlaw flaw) {
        return switch (flaw.kind()) {
            case NAKED -> t("let somebody in");
            case HEADLESS, GONE, LATE, CROWDED -> t("see it");
            case IDLE -> flaw.box().indexes().stream().anyMatch(one -> one.name().equals(flaw.about()) && one.hidden()) ? t("delete it")
                    : t("try without it");
            case TWICE -> t("delete it");
            case STAYS, MIXED, HEAVY -> t("show them");
        };
    }
}
