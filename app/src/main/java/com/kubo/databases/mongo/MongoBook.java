package com.kubo.databases.mongo;

import static com.kubo.i18n.Words.t;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What the words of MongoDB do, each in a few words. Nobody opens it: it speaks where something is being written. */
public final class MongoBook {

    /** Where a word may stand. */
    public enum Place { QUERY, LOGIC, UPDATE, STAGE, SUM, MADE, METHOD, BASE, OPTION }

    /** @param insert what is written with it, with a mark where one goes on */
    public record Word(String name, Place place, String insert, String does) {
    }

    private static final char AT = com.kubo.docker.Hints.CARET;
    private static final Map<Place, Map<String, Word>> ALL = new LinkedHashMap<>();

    private MongoBook() {
    }

    private static void put(Place place, String name, String insert, String does) {
        ALL.computeIfAbsent(place, its -> new LinkedHashMap<>()).put(name, new Word(name, place, insert.replace('|', AT), does));
    }

    static {
        put(Place.QUERY, "$eq", "$eq: |", t("is"));
        put(Place.QUERY, "$ne", "$ne: |", t("is not"));
        put(Place.QUERY, "$gt", "$gt: |", t("more than"));
        put(Place.QUERY, "$gte", "$gte: |", t("at least"));
        put(Place.QUERY, "$lt", "$lt: |", t("less than"));
        put(Place.QUERY, "$lte", "$lte: |", t("at most"));
        put(Place.QUERY, "$in", "$in: [|]", t("one of these"));
        put(Place.QUERY, "$nin", "$nin: [|]", t("none of these"));
        put(Place.QUERY, "$exists", "$exists: |true", t("it has the field, or it does not"));
        put(Place.QUERY, "$type", "$type: \"|\"", t("the kind of its value"));
        put(Place.QUERY, "$regex", "$regex: /|/i", t("holds these letters"));
        put(Place.QUERY, "$not", "$not: { | }", t("everything else"));
        put(Place.QUERY, "$elemMatch", "$elemMatch: { | }", t("one of its items is all of that at once"));
        put(Place.QUERY, "$all", "$all: [|]", t("has all of these"));
        put(Place.QUERY, "$size", "$size: |", t("has that many items"));
        put(Place.QUERY, "$mod", "$mod: [|, 0]", t("what is left of a division"));
        put(Place.QUERY, "$near", "$near: { $geometry: { type: \"Point\", coordinates: [|] } }", t("the nearest places first"));
        put(Place.QUERY, "$geoWithin", "$geoWithin: { | }", t("places inside of an area"));
        put(Place.LOGIC, "$and", "$and: [{ | }]", t("all of them"));
        put(Place.LOGIC, "$or", "$or: [{ | }, { }]", t("one of them at least"));
        put(Place.LOGIC, "$nor", "$nor: [{ | }]", t("none of them"));
        put(Place.LOGIC, "$expr", "$expr: { | }", t("compares fields with each other"));
        put(Place.LOGIC, "$text", "$text: { $search: \"|\" }", t("words, with a text index"));
        put(Place.LOGIC, "$comment", "$comment: \"|\"", t("a word for who reads the journal"));

        put(Place.UPDATE, "$set", "$set: { | }", t("writes these fields"));
        put(Place.UPDATE, "$unset", "$unset: { |: \"\" }", t("takes a field away"));
        put(Place.UPDATE, "$inc", "$inc: { |: 1 }", t("adds to a figure"));
        put(Place.UPDATE, "$mul", "$mul: { |: 1 }", t("multiplies a figure"));
        put(Place.UPDATE, "$min", "$min: { | }", t("keeps the smallest"));
        put(Place.UPDATE, "$max", "$max: { | }", t("keeps the largest"));
        put(Place.UPDATE, "$rename", "$rename: { |: \"\" }", t("gives a field another name"));
        put(Place.UPDATE, "$push", "$push: { | }", t("adds an item to a list"));
        put(Place.UPDATE, "$addToSet", "$addToSet: { | }", t("adds an item that is not there yet"));
        put(Place.UPDATE, "$pull", "$pull: { | }", t("takes items out of a list"));
        put(Place.UPDATE, "$pop", "$pop: { |: 1 }", t("takes the last item out"));
        put(Place.UPDATE, "$setOnInsert", "$setOnInsert: { | }", t("only when it is made by this"));
        put(Place.UPDATE, "$currentDate", "$currentDate: { |: true }", t("writes the moment it is done"));

        put(Place.STAGE, "$match", "$match: { | }", t("keeps those that fit"));
        put(Place.STAGE, "$group", "$group: { _id: \"$|\", many: { $sum: 1 } }", t("puts together those that share something"));
        put(Place.STAGE, "$sort", "$sort: { |: -1 }", t("puts them in order"));
        put(Place.STAGE, "$limit", "$limit: |10", t("only the first ones"));
        put(Place.STAGE, "$skip", "$skip: |", t("passes over the first ones"));
        put(Place.STAGE, "$project", "$project: { |: 1 }", t("only these fields"));
        put(Place.STAGE, "$addFields", "$addFields: { | }", t("adds fields that are worked out"));
        put(Place.STAGE, "$set", "$set: { | }", t("adds fields that are worked out"));
        put(Place.STAGE, "$unset", "$unset: \"|\"", t("takes a field away"));
        put(Place.STAGE, "$lookup", "$lookup: { from: \"|\", localField: \"\", foreignField: \"_id\", as: \"\" }",
                t("brings documents of another collection"));
        put(Place.STAGE, "$unwind", "$unwind: \"$|\"", t("one document for each item of a list"));
        put(Place.STAGE, "$count", "$count: \"|many\"", t("only how many there are"));
        put(Place.STAGE, "$sortByCount", "$sortByCount: \"$|\"", t("how many of each, the most frequent first"));
        put(Place.STAGE, "$bucket", "$bucket: { groupBy: \"$|\", boundaries: [0, 10, 100] }", t("puts them in drawers with these limits"));
        put(Place.STAGE, "$bucketAuto", "$bucketAuto: { groupBy: \"$|\", buckets: 5 }", t("puts them in drawers of the same size"));
        put(Place.STAGE, "$facet", "$facet: { |: [] }", t("several ways on at once"));
        put(Place.STAGE, "$replaceRoot", "$replaceRoot: { newRoot: \"$|\" }", t("a part takes the place of the whole"));
        put(Place.STAGE, "$sample", "$sample: { size: |10 }", t("some, taken by chance"));
        put(Place.STAGE, "$unionWith", "$unionWith: \"|\"", t("those of another collection after them"));
        put(Place.STAGE, "$graphLookup", "$graphLookup: { from: \"|\", startWith: \"\", connectFromField: \"\", connectToField: \"\", as: \"\" }",
                t("follows links from one to the next"));
        put(Place.STAGE, "$setWindowFields", "$setWindowFields: { partitionBy: \"$|\", sortBy: { }, output: { } }",
                t("works out with those around it"));
        put(Place.STAGE, "$geoNear", "$geoNear: { near: { type: \"Point\", coordinates: [|] }, distanceField: \"distance\" }",
                t("the nearest places first"));
        put(Place.STAGE, "$merge", "$merge: { into: \"|\" }", t("writes them in a collection, beside what is there"));
        put(Place.STAGE, "$out", "$out: \"|\"", t("writes them in the place of a collection"));

        put(Place.SUM, "$sum", "$sum: |1", t("adds up, or counts with 1"));
        put(Place.SUM, "$avg", "$avg: \"$|\"", t("the average"));
        put(Place.SUM, "$min", "$min: \"$|\"", t("the smallest"));
        put(Place.SUM, "$max", "$max: \"$|\"", t("the largest"));
        put(Place.SUM, "$first", "$first: \"$|\"", t("the first one"));
        put(Place.SUM, "$last", "$last: \"$|\"", t("the last one"));
        put(Place.SUM, "$push", "$push: \"$|\"", t("all of them in a list"));
        put(Place.SUM, "$addToSet", "$addToSet: \"$|\"", t("all of them in a list, each once"));
        put(Place.SUM, "$count", "$count: { }", t("how many"));

        put(Place.MADE, "$concat", "$concat: [\"$|\"]", t("puts texts one after the other"));
        put(Place.MADE, "$dateToString", "$dateToString: { format: \"%Y-%m-%d\", date: \"$|\" }", t("a moment as a text"));
        put(Place.MADE, "$dateTrunc", "$dateTrunc: { date: \"$|\", unit: \"day\" }", t("the day, the month or the hour of a moment"));
        put(Place.MADE, "$cond", "$cond: [{ | }, 1, 0]", t("one or the other"));
        put(Place.MADE, "$ifNull", "$ifNull: [\"$|\", 0]", t("something else when it is missing"));
        put(Place.MADE, "$multiply", "$multiply: [\"$|\", ]", t("multiplies"));
        put(Place.MADE, "$divide", "$divide: [\"$|\", ]", t("divides"));
        put(Place.MADE, "$add", "$add: [\"$|\", ]", t("adds"));
        put(Place.MADE, "$subtract", "$subtract: [\"$|\", ]", t("takes away"));
        put(Place.MADE, "$size", "$size: \"$|\"", t("how many items a list has"));
        put(Place.MADE, "$toUpper", "$toUpper: \"$|\"", t("in capitals"));
        put(Place.MADE, "$toLower", "$toLower: \"$|\"", t("in small letters"));
        put(Place.MADE, "$toString", "$toString: \"$|\"", t("as a text"));
        put(Place.MADE, "$toDate", "$toDate: \"$|\"", t("as a moment"));
        put(Place.MADE, "$round", "$round: [\"$|\", 2]", t("with that many decimals"));

        put(Place.METHOD, "find", "find({ | })", t("the documents that fit"));
        put(Place.METHOD, "findOne", "findOne({ | })", t("the first one that fits"));
        put(Place.METHOD, "aggregate", "aggregate([\n  { | }\n])", t("one stage after the other"));
        put(Place.METHOD, "countDocuments", "countDocuments({ | })", t("how many fit"));
        put(Place.METHOD, "estimatedDocumentCount", "estimatedDocumentCount()", t("about how many there are, at once"));
        put(Place.METHOD, "distinct", "distinct(\"|\")", t("each value once"));
        put(Place.METHOD, "insertOne", "insertOne({ | })", t("puts one in"));
        put(Place.METHOD, "insertMany", "insertMany([{ | }])", t("puts several in"));
        put(Place.METHOD, "updateOne", "updateOne({ | }, { $set: { } })", t("changes the first one that fits"));
        put(Place.METHOD, "updateMany", "updateMany({ | }, { $set: { } })", t("changes all that fit"));
        put(Place.METHOD, "replaceOne", "replaceOne({ | }, { })", t("puts another one in its place"));
        put(Place.METHOD, "deleteOne", "deleteOne({ | })", t("takes the first one that fits away"));
        put(Place.METHOD, "deleteMany", "deleteMany({ | })", t("takes all that fit away"));
        put(Place.METHOD, "createIndex", "createIndex({ |: 1 })", t("finds faster by these fields"));
        put(Place.METHOD, "dropIndex", "dropIndex(\"|\")", t("takes an index away"));
        put(Place.METHOD, "getIndexes", "getIndexes()", t("its indexes"));
        put(Place.METHOD, "stats", "stats()", t("what it takes"));
        put(Place.METHOD, "renameCollection", "renameCollection(\"|\")", t("gives it another name"));
        put(Place.METHOD, "drop", "drop()", t("takes all of it away"));
        put(Place.METHOD, "sort", "sort({ |: -1 })", t("puts them in order"));
        put(Place.METHOD, "limit", "limit(|20)", t("only the first ones"));
        put(Place.METHOD, "skip", "skip(|)", t("passes over the first ones"));
        put(Place.METHOD, "count", "count()", t("only how many there are"));
        put(Place.METHOD, "explain", "explain()", t("how it goes about it"));

        put(Place.BASE, "createCollection", "createCollection(\"|\")", t("one more collection"));
        put(Place.BASE, "createView", "createView(\"|\", \"\", [])", t("what another one gives, under a name"));
        put(Place.BASE, "runCommand", "runCommand({ | })", t("any command, in the words of the server"));
        put(Place.BASE, "adminCommand", "adminCommand({ | })", t("the same, for the whole server"));
        put(Place.BASE, "stats", "stats()", t("what it takes"));
        put(Place.BASE, "getCollectionNames", "getCollectionNames()", t("the names of its collections"));
        put(Place.BASE, "getSiblingDB", "getSiblingDB(\"|\")", t("another database"));
        put(Place.BASE, "serverStatus", "serverStatus()", t("how the server is"));
        put(Place.BASE, "getUsers", "getUsers()", t("who may come in"));
        put(Place.BASE, "dropDatabase", "dropDatabase()", t("takes all of it away"));

        put(Place.OPTION, "unique", "unique: true", t("no two with the same value"));
        put(Place.OPTION, "expireAfterSeconds", "expireAfterSeconds: |3600", t("they go by themselves after that long"));
        put(Place.OPTION, "sparse", "sparse: true", t("leaves out those without the field"));
        put(Place.OPTION, "partialFilterExpression", "partialFilterExpression: { | }", t("only for those that fit"));
        put(Place.OPTION, "name", "name: \"|\"", t("what it is called"));
    }

    public static Collection<Word> of(Place place) {
        return ALL.get(place).values();
    }

    public static Word word(String name, Place... places) {
        for (Place one : places.length == 0 ? Place.values() : places) {
            Word its = ALL.get(one).get(name);
            if (its != null) {
                return its;
            }
        }
        return null;
    }

    /** The kinds a value may be asked to have. */
    public static final List<String> KINDS = List.of("string", "int", "long", "double", "decimal", "bool", "date", "objectId", "object", "array",
            "null",
            "binData", "regex", "timestamp");

    /** Words MongoDB knows and this book says nothing of. */
    static boolean known(String name) {
        return word(name) != null || MORE.contains(name);
    }

    private static final java.util.Set<String> MORE = java.util.Set.of("$abs", "$accumulator", "$acos", "$allElementsTrue", "$anyElementTrue",
            "$arrayElemAt", "$arrayToObject", "$binarySize", "$bit", "$bitsAllClear", "$bitsAllSet", "$bitsAnyClear", "$bitsAnySet", "$bottom",
            "$bottomN", "$box", "$bsonSize", "$case", "$ceil", "$center", "$centerSphere", "$changeStream", "$cmp", "$collStats", "$concatArrays",
            "$convert", "$currentOp", "$date", "$dateAdd", "$dateDiff", "$dateFromParts", "$dateFromString", "$dateSubtract", "$dateToParts",
            "$dayOfMonth", "$dayOfWeek", "$dayOfYear", "$denseRank", "$densify", "$derivative", "$documentNumber", "$documents", "$each", "$exp",
            "$expMovingAvg", "$fill", "$filter", "$firstN", "$floor", "$function", "$geoIntersects", "$geometry", "$getField", "$hour", "$id",
            "$indexOfArray", "$indexOfBytes", "$indexOfCP", "$indexStats", "$integral", "$isArray", "$isNumber", "$isoDayOfWeek", "$isoWeek",
            "$isoWeekYear", "$jsonSchema", "$lastN", "$let", "$linearFill", "$listSessions", "$literal", "$ln", "$locf", "$log", "$log10", "$ltrim",
            "$map", "$maxDistance", "$maxN", "$median", "$mergeObjects", "$meta", "$millisecond", "$minDistance", "$minN", "$minute", "$month",
            "$nearSphere", "$objectToArray", "$oid", "$options", "$percentile", "$planCacheStats", "$polygon", "$position", "$pow", "$pullAll",
            "$rand", "$range", "$rank", "$redact", "$reduce", "$ref", "$regexFind", "$regexFindAll", "$regexMatch", "$replaceAll", "$replaceOne",
            "$replaceWith", "$reverseArray", "$rtrim", "$sampleRate", "$search", "$searchMeta", "$second", "$setDifference", "$setEquals",
            "$setField",
            "$setIntersection", "$setIsSubset", "$setUnion", "$shift", "$sin", "$slice", "$sortArray", "$split", "$sqrt", "$stdDevPop", "$stdDevSamp",
            "$strcasecmp", "$strLenBytes", "$strLenCP", "$substr", "$substrBytes", "$substrCP", "$switch", "$toBool", "$toDecimal", "$toDouble",
            "$toInt",
            "$toLong", "$toObjectId", "$top", "$topN", "$trim", "$trunc", "$type", "$uniqueDocs", "$unsetField", "$vectorSearch", "$week", "$where",
            "$year", "$zip", "$numberLong", "$numberInt", "$numberDouble", "$numberDecimal", "$binary", "$uuid", "$timestamp", "$regularExpression",
            "$minKey", "$maxKey", "$undefined", "$symbol", "$code", "$scope", "$dbPointer", "$caseSensitive", "$diacriticSensitive", "$language",
            "$db",
            "$cos", "$tan", "$asin", "$atan", "$atan2", "$sinh", "$cosh", "$tanh", "$degreesToRadians", "$radiansToDegrees", "$tsSecond",
            "$tsIncrement");

    /** The word that was meant, null when none is near. */
    static String near(String name) {
        String best = null;
        int least = 3;
        for (Map<String, Word> place : ALL.values()) {
            for (String one : place.keySet()) {
                int far = one.startsWith("$") ? far(one, name) : 9;
                if (far < least) {
                    least = far;
                    best = one;
                }
            }
        }
        return best;
    }

    static int far(String one, String other) {
        int[] before = new int[other.length() + 1];
        for (int j = 0; j <= other.length(); j++) {
            before[j] = j;
        }
        for (int i = 1; i <= one.length(); i++) {
            int[] now = new int[other.length() + 1];
            now[0] = i;
            for (int j = 1; j <= other.length(); j++) {
                now[j] = Math.min(Math.min(now[j - 1], before[j]) + 1, before[j - 1] + (one.charAt(i - 1) == other.charAt(j - 1) ? 0 : 1));
            }
            before = now;
        }
        return before[other.length()];
    }
}
