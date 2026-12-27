package com.kubo.databases.mongo;

import java.time.Instant;
import java.util.List;
import java.util.Map;

/**
 * One collection.
 *
 * @param count   how many documents, -1 when nobody counted them
 * @param bytes   what they weigh as they are read, before they are pressed
 * @param stored  what they take on the disk
 * @param average what one of them weighs
 * @param options what it was made with: its rule, its size, how long things stay
 * @param refused why nothing is known of it, empty when it said
 */
public record Box(String base, String name, Kind kind, long count, long bytes, long stored, long average, List<Index> indexes,
        Map<String, Object> options, String refused) {

    public enum Kind {
        BOX,
        /** What another one gives, worked out as it is read. */
        VIEW,
        /** Measures, kept by their moment. */
        SERIES
    }

    /**
     * @param keys    the fields in their order, each with its way: 1, -1, or a word such as "text"
     * @param expires after how many seconds a document goes, -1 for never
     * @param bytes   -1 when that is not known
     * @param used    how many times it helped since then, -1 when that is not known
     */
    public record Index(String name, Map<String, Object> keys, boolean unique, boolean sparse, boolean hidden, long expires, Map<String, Object> only,
            long bytes, long used, Instant since) {

        /** What it is made of, as somebody says it. */
        public String said() {
            StringBuilder all = new StringBuilder();
            keys.forEach((name, way) -> all.append(all.isEmpty() ? "" : ", ").append(name).append(way instanceof Number its
                    ? its.doubleValue() < 0 ? " \u2193" : "" : " " + way));
            return all.toString();
        }

        /** The one every collection has. */
        public boolean own() {
            return name.equals("_id_");
        }

        /** Whether another one does all it does: it begins with the same fields. */
        public boolean within(Index other) {
            if (other == this || unique || sparse || expires >= 0 || !only.isEmpty() || !other.only.isEmpty() || other.sparse || other.hidden
                    || other.keys.size() <= keys.size()) {
                return false;
            }
            var its = other.keys.entrySet().iterator();
            for (Map.Entry<String, Object> one : keys.entrySet()) {
                Map.Entry<String, Object> same = its.next();
                if (!same.getKey().equals(one.getKey()) || !MongoText.plain(same.getValue()).equals(MongoText.plain(one.getValue()))) {
                    return false;
                }
            }
            return true;
        }
    }

    public Box {
        indexes = List.copyOf(indexes);
    }

    public String full() {
        return base + "." + name;
    }

    /** How much it may hold before the oldest go, 0 when nothing goes. */
    public long most() {
        return Bson.yes(options.get("capped")) ? Bson.figure(options.get("size")) : 0;
    }

    /** What a document has to be, empty when nobody looks. */
    public Map<String, Object> rule() {
        return Bson.map(options.get("validator"));
    }

    /** Whether documents can be put in it and taken out. */
    public boolean writable() {
        return kind != Kind.VIEW && !name.startsWith("system.");
    }

    public long indexed() {
        return indexes.stream().mapToLong(one -> Math.max(0, one.bytes())).sum();
    }
}
