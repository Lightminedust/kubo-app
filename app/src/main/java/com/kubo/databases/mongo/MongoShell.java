package com.kubo.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.databases.mongo.Bson.figure;
import static com.kubo.databases.mongo.Bson.map;
import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoText.Kind;
import com.kubo.databases.mongo.MongoText.Token;
import com.kubo.databases.mongo.MongoText.Wrong;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * What people write in the shell of MongoDB, as they find it in any guide: {@code db.orders.find({ paid: true }).sort({ at: -1 })}. It
 * is read here and asked on the line that is open: nothing runs it on the server.
 */
public final class MongoShell {

    public enum Act { READ, CHANGE, REMOVE }

    private record Step(String name, List<Object> with, int from) {
    }

    /**
     * One thing that is asked.
     *
     * @param base  another database than the one that is open, empty for that one
     * @param box   the collection it is about, empty when it is about the whole
     * @param steps what is done, one after the other
     */
    public record Call(int from, int to, String text, String base, String box, List<Step> steps) {

        private String first() {
            return steps.isEmpty() ? "" : steps.get(0).name();
        }

        private Object with(int which) {
            return steps.get(0).with().size() > which ? steps.get(0).with().get(which) : null;
        }

        private Step after(String name) {
            return steps.stream().skip(1).filter(one -> one.name().equals(name)).findFirst().orElse(null);
        }

        public Act act() {
            String its = first();
            if (its.matches("drop|dropDatabase|deleteOne|deleteMany|remove|dropIndexes")) {
                return Act.REMOVE;
            }
            if (its.equals("aggregate")) {
                return stages().stream().anyMatch(one -> one.containsKey("$out")) ? Act.REMOVE
                        : stages().stream().anyMatch(one -> one.containsKey("$merge")) ? Act.CHANGE : Act.READ;
            }
            if (its.equals("runCommand") || its.equals("adminCommand")) {
                String word = map(with(0)).keySet().stream().findFirst().orElse("");
                return word.matches("(?i)drop.*|delete") ? Act.REMOVE
                        : word.matches("(?i)find|aggregate|count|distinct|ping|hello|isMaster|listIndexes"
                        + "|listCollections|listDatabases|.*Stats|.*Status|usersInfo|rolesInfo|buildInfo|explain|getParameter|getLog|hostInfo|validate")
                        ? Act.READ
                        : Act.CHANGE;
            }
            return its.matches("insert.*|update.*|replaceOne|findOneAnd.*|createIndex.*|dropIndex|hideIndex|unhideIndex|renameCollection|create.*"
                    + "|dropUser|updateUser|setProfilingLevel|save") ? Act.CHANGE : Act.READ;
        }

        /** Its stages when it is a pipeline, null when it is something else. */
        public List<Map<String, Object>> stages() {
            return !first().equals("aggregate") ? null : Bson.list(with(0)).stream().map(Bson::map).toList();
        }
    }

    /**
     * What came of it.
     *
     * @param documents null when it brought none
     * @param words     what is said of it
     * @param shaped    there is something more, or less, in the database
     * @param use       the database that is open from now on, empty when it is the same
     */
    public record Told(List<Map<String, Object>> documents, long next, String box, String words, boolean shaped, String use) {
    }

    private MongoShell() {
    }

    // Read

    /** What is asked, one after the other. Throws {@link Wrong} for what cannot be read. */
    public static List<Call> read(String text) {
        List<Token> all = MongoText.tokens(text).stream().filter(one -> one.kind() != Kind.NOTE).toList();
        List<List<Token>> asked = new ArrayList<>();
        int deep = 0;
        Token before = null;
        for (Token one : all) {
            boolean begins = deep == 0 && one.kind() == Kind.WORD && List.of("db", "use", "show", "rs").contains(one.text())
                    && (before == null || !before.is(".") && !before.text().matches("use|show"));
            if (begins || asked.isEmpty()) {
                asked.add(new ArrayList<>());
            }
            deep += one.is("(") || one.is("{") || one.is("[") ? 1 : one.is(")") || one.is("}") || one.is("]") ? -1 : 0;
            if (!one.is(";") || deep != 0) {
                asked.get(asked.size() - 1).add(one);
            }
            before = one;
        }
        return asked.stream().filter(one -> !one.isEmpty()).map(one -> call(text, one)).toList();
    }

    /** The one somebody is in, null for none. */
    public static Call at(List<Call> all, int caret) {
        return all.stream().filter(one -> caret >= one.from()).reduce((one, two) -> two).orElse(all.isEmpty() ? null : all.get(0));
    }

    private static Call call(String text, List<Token> its) {
        Token first = its.get(0);
        int to = its.get(its.size() - 1).to();
        String said = text.substring(first.from(), to);
        if (first.text().equals("use") || first.text().equals("show")) {
            if (its.size() < 2) {
                throw new Wrong(first.from(), t("the end is missing"));
            }
            return new Call(first.from(), to, said, "", "", List.of(new Step(first.text(), List.of(text.substring(its.get(1).from(), to).strip()),
                    first.from())));
        }
        if (first.text().startsWith("{") || first.text().startsWith("[")) {
            throw new Wrong(first.from(), t("it begins with db, as in {0}", "db.orders.find({ })"));
        }
        if (!first.text().equals("db") && !first.text().equals("rs")) {
            throw new Wrong(first.from(), t("it begins with db, as in {0}", "db.orders.find({ })"));
        }
        List<Step> steps = new ArrayList<>();
        StringBuilder box = new StringBuilder();
        String base = "";
        String named = "";
        int at = 1;
        while (at < its.size()) {
            Token one = its.get(at);
            if (one.is("[") && at + 2 < its.size() && its.get(at + 2).is("]")) {
                box.append(box.isEmpty() ? "" : ".").append(MongoText.read(its.get(at + 1).text()));
                at += 3;
                continue;
            }
            if (!one.is(".")) {
                throw new Wrong(one.from(), t("{0} is expected before {1}", ".", one.text()));
            }
            if (at + 1 >= its.size()) {
                throw new Wrong(one.to(), t("the end is missing"));
            }
            Token name = its.get(at + 1);
            boolean asked = at + 2 < its.size() && its.get(at + 2).is("(");
            if (!asked) {
                box.append(box.isEmpty() ? "" : ".").append(name.text());
                at += 2;
                continue;
            }
            int deep = 0;
            int end = at + 2;
            for (; end < its.size(); end++) {
                Token its1 = its.get(end);
                deep += its1.is("(") || its1.is("{") || its1.is("[") ? 1 : its1.is(")") || its1.is("}") || its1.is("]") ? -1 : 0;
                if (deep == 0) {
                    break;
                }
            }
            if (end >= its.size()) {
                throw new Wrong(to, t("the bracket of {0} is not closed", name.text()));
            }
            int from = its.get(at + 2).to();
            List<Object> with;
            try {
                with = MongoText.values(text.substring(from, its.get(end).from()));
            } catch (Wrong wrong) {
                throw new Wrong(from + wrong.at(), wrong.getMessage());
            }
            if (name.text().equals("getSiblingDB") && !with.isEmpty()) {
                base = String.valueOf(with.get(0));
            } else if (name.text().equals("getCollection") && !with.isEmpty()) {
                named = String.valueOf(with.get(0));
            } else {
                steps.add(new Step(name.text(), with, name.from()));
            }
            at = end + 1;
        }
        String whole = named.isEmpty() ? box.toString() : named;
        if (steps.isEmpty()) {
            throw new Wrong(to, t("what to do is missing, as in {0}", "find({ })"));
        }
        if (first.text().equals("rs")) {
            steps = List.of(new Step("rs." + steps.get(0).name(), steps.get(0).with(), steps.get(0).from()));
        }
        return new Call(first.from(), to, said, base, whole, List.copyOf(steps));
    }

    // Asked

    /** @param shown how many documents at most */
    public static Told run(MongoTalk talk, String open, Call its, int shown) {
        String base = its.base().isEmpty() ? open : its.base();
        String said = its.text().replaceAll("\\s+", " ");
        Step first = its.steps().get(0);
        return its.box().isEmpty() ? base(talk, base, its, first, said) : box(talk, base, its, first, said, shown);
    }

    private static Told told(List<Map<String, Object>> documents) {
        return new Told(documents, 0, "", "", false, "");
    }

    private static Told said(String words, boolean shaped) {
        return new Told(null, 0, "", words, shaped, "");
    }

    private static Told answer(Map<String, Object> its, boolean shaped) {
        Map<String, Object> bare = new LinkedHashMap<>(its);
        bare.keySet().removeIf(name -> name.startsWith("$") || name.equals("operationTime"));
        if (bare.get("cursor") instanceof Map<?, ?>) {
            return new Told(Bson.list(Bson.at(bare, "cursor", "firstBatch")).stream().map(Bson::map).toList(), 0, "", "", shaped, "");
        }
        return new Told(List.of(bare), 0, "", "", shaped, "");
    }

    private static Told base(MongoTalk talk, String base, Call its, Step first, String said) {
        return switch (first.name()) {
            case "use" -> new Told(null, 0, "", t("{0} is open", its.with(0)), false, String.valueOf(its.with(0)));
            case "show" -> String.valueOf(its.with(0)).startsWith("d") ? told(talk.bases().stream().map(one -> doc("name", one.name(), "sizeOnDisk",
                    one.bytes())).toList()) : String.valueOf(its.with(0)).startsWith("u") ? answer(talk.run(base, doc("usersInfo", 1), said), false)
                    : names(talk, base, said);
            case "getCollectionNames", "getCollectionInfos" -> names(talk, base, said);
            case "createCollection" -> {
                Map<String, Object> command = doc("create", its.with(0));
                command.putAll(map(its.with(1)));
                talk.run(base, command, said);
                yield said(t("done"), true);
            }
            case "createView" -> {
                talk.run(base, doc("create", its.with(0), "viewOn", its.with(1), "pipeline", its.with(2) == null ? List.of() : its.with(2)), said);
                yield said(t("done"), true);
            }
            case "dropDatabase" -> {
                talk.run(base, doc("dropDatabase", 1), said);
                yield said(t("done"), true);
            }
            case "runCommand" -> answer(talk.run(base, whole(its.with(0)), said), its.act() != Act.READ);
            case "adminCommand" -> answer(talk.run("admin", whole(its.with(0)), said), its.act() != Act.READ);
            case "stats" -> answer(talk.run(base, doc("dbStats", 1), said), false);
            case "serverStatus" -> answer(talk.run(base, doc("serverStatus", 1), said), false);
            case "currentOp" -> answer(talk.run("admin", doc("currentOp", 1), said), false);
            case "version" -> answer(talk.run(base, doc("buildInfo", 1), said), false);
            case "hello", "isMaster" -> answer(talk.run(base, doc("hello", 1), said), false);
            case "getUsers" -> answer(talk.run(base, doc("usersInfo", 1), said), false);
            case "createUser", "updateUser" -> {
                Map<String, Object> how = new LinkedHashMap<>(map(first.name().equals("createUser") ? its.with(0) : its.with(1)));
                Map<String, Object> command = doc(first.name(), first.name().equals("createUser") ? how.remove("user") : its.with(0));
                command.putAll(how);
                // The password it is given stays out of the journal.
                talk.run(base, command, "db." + first.name() + "( ... )");
                yield said(t("done"), true);
            }
            case "dropUser" -> {
                talk.run(base, doc("dropUser", its.with(0)), said);
                yield said(t("done"), true);
            }
            case "setProfilingLevel" -> {
                Object slow = its.with(1);
                Map<String, Object> command = doc("profile", its.with(0));
                if (slow instanceof Number) {
                    command.put("slowms", slow);
                }
                yield answer(talk.run(base, command, said), false);
            }
            case "rs.status" -> answer(talk.run("admin", doc("replSetGetStatus", 1), said), false);
            case "rs.conf", "rs.config" -> answer(talk.run("admin", doc("replSetGetConfig", 1), said), false);
            default -> throw new IllegalArgumentException(t("kubo does not know {0}", "db." + first.name()));
        };
    }

    private static Map<String, Object> whole(Object its) {
        return its instanceof String word ? doc(word, 1) : map(its);
    }

    private static Told names(MongoTalk talk, String base, String said) {
        return told(answer(talk.run(base, doc("listCollections", 1), said), false).documents().stream()
                .filter(one -> !Bson.text(one.get("name")).startsWith("system."))
                .map(one -> doc("name", one.get("name"), "type",
                one.get("type"))).toList());
    }

    private static Told changed(Map<String, Object> its) {
        long many = its.containsKey("nModified") ? figure(its.get("nModified")) : figure(its.get("n"));
        long made = Bson.list(its.get("upserted")).size();
        return said(made > 0 ? t("1 made") : many == 1 ? t("1 changed") : t("{0} changed", many), false);
    }

    private static Told box(MongoTalk talk, String base, Call its, Step first, String said, int shown) {
        String box = its.box();
        switch (first.name()) {
            case "find", "findOne" -> {
                Map<String, Object> command = doc("find", box, "filter", map(its.with(0)), "maxTimeMS", 60_000);
                put(command, "projection", its.with(1));
                put(command, "projection", with(its.after("project")));
                put(command, "projection", with(its.after("projection")));
                put(command, "sort", with(its.after("sort")));
                put(command, "skip", with(its.after("skip")));
                put(command, "hint", with(its.after("hint")));
                Object limit = first.name().equals("findOne") ? Integer.valueOf(1) : with(its.after("limit"));
                put(command, "limit", limit);
                if (its.after("count") != null) {
                    long many = talk.count(base, box, map(its.with(0)));
                    return told(List.of(doc("n", many)));
                }
                if (its.after("explain") != null) {
                    command.remove("maxTimeMS");
                    return answer(talk.run(base, doc("explain", command, "verbosity", "executionStats"), said), false);
                }
                command.put("batchSize", shown);
                return page(talk.run(base, command, said), box);
            }
            case "aggregate" -> {
                Map<String, Object> command = doc("aggregate", box, "pipeline", its.with(0) == null ? List.of() : its.with(0), "cursor",
                        doc("batchSize",
                        shown), "maxTimeMS", 60_000, "allowDiskUse", true);
                Told told = page(talk.run(base, command, said), box);
                return its.act() == Act.READ ? told : said(t("done"), true);
            }
            case "countDocuments", "count" -> {
                return told(List.of(doc("n", talk.count(base, box, map(its.with(0))))));
            }
            case "estimatedDocumentCount" -> {
                return told(List.of(doc("n", talk.count(base, box, Map.of()))));
            }
            case "distinct" -> {
                List<?> all = Bson.list(talk.run(base, doc("distinct", box, "key", its.with(0), "query", map(its.with(1))), said).get("values"));
                return told(all.stream().map(one -> doc(String.valueOf(its.with(0)), one)).toList());
            }
            case "insertOne", "insertMany", "insert", "save" -> {
                List<?> all = its.with(0) instanceof List<?> many ? many : List.of(map(its.with(0)));
                long many = figure(talk.run(base, doc("insert", box, "documents", named(all)), said).get("n"));
                return said(many == 1 ? t("1 put in") : t("{0} put in", many), false);
            }
            case "updateOne", "updateMany", "replaceOne" -> {
                Map<String, Object> one = doc("q", map(its.with(0)), "u", its.with(1), "multi", first.name().equals("updateMany"));
                Map<String, Object> more = map(its.with(2));
                put(one, "upsert", more.get("upsert"));
                put(one, "arrayFilters", more.get("arrayFilters"));
                boolean bare = !(its.with(1) instanceof List<?>) && map(its.with(1)).keySet().stream().noneMatch(name -> name.startsWith("$"));
                if (its.with(1) == null || bare != first.name().equals("replaceOne")) {
                    throw new IllegalArgumentException(first.name().equals("replaceOne") ? t("a whole document is expected, without {0}", "$set")
                            : t("what is changed goes in {0}", "{ $set: { } }"));
                }
                return changed(talk.run(base, doc("update", box, "updates", List.of(one)), said));
            }
            case "deleteOne", "deleteMany", "remove" -> {
                if (its.with(0) == null) {
                    throw new IllegalArgumentException(t("which ones is missing: { } takes all of them"));
                }
                long many = figure(talk.run(base, doc("delete", box, "deletes",
                        List.of(doc("q", its.with(0), "limit", first.name().equals("deleteOne")
                        ? 1 : 0))), said).get("n"));
                return said(many == 1 ? t("1 taken away") : t("{0} taken away", many), false);
            }
            case "findOneAndUpdate", "findOneAndReplace", "findOneAndDelete" -> {
                Map<String, Object> command = doc("findAndModify", box, "query", map(its.with(0)));
                boolean gone = first.name().endsWith("Delete");
                command.put(gone ? "remove" : "update", gone ? Boolean.TRUE : its.with(1));
                Map<String, Object> more = map(its.with(gone ? 1 : 2));
                put(command, "sort", more.get("sort"));
                put(command, "upsert", more.get("upsert"));
                put(command, "new", "after".equals(more.get("returnDocument")) ? Boolean.TRUE : null);
                Object one = talk.run(base, command, said).get("value");
                return one == null ? said(t("none fits"), false) : told(List.of(map(one)));
            }
            case "createIndex" -> {
                String name = talk.index(base, box, map(its.with(0)), map(its.with(1)));
                return said(t("{0} is there", name), true);
            }
            case "dropIndex" -> {
                talk.run(base, doc("dropIndexes", box, "index", its.with(0)), said);
                return said(t("done"), true);
            }
            case "dropIndexes" -> {
                talk.run(base, doc("dropIndexes", box, "index", "*"), said);
                return said(t("done"), true);
            }
            case "hideIndex", "unhideIndex" -> {
                talk.hide(base, box, String.valueOf(its.with(0)), first.name().startsWith("h"));
                return said(t("done"), true);
            }
            case "getIndexes", "indexes" -> {
                return answer(talk.run(base, doc("listIndexes", box), said), false);
            }
            case "stats" -> {
                return answer(talk.run(base, doc("collStats", box), said), false);
            }
            case "drop" -> {
                talk.run(base, doc("drop", box), said);
                return said(t("done"), true);
            }
            case "renameCollection" -> {
                talk.run("admin", doc("renameCollection", base + "." + box, "to", base + "." + its.with(0)), said);
                return said(t("done"), true);
            }
            case "validate" -> {
                return answer(talk.run(base, doc("validate", box), said), false);
            }
            default -> throw new IllegalArgumentException(t("kubo does not know {0}", first.name()));
        }
    }

    /** Every document has a name of its own before it goes, as the shell does. */
    static List<Object> named(List<?> all) {
        List<Object> its = new ArrayList<>();
        for (Object one : all) {
            Map<String, Object> document = map(one);
            if (document.containsKey("_id")) {
                its.add(document);
            } else {
                Map<String, Object> named = doc("_id", MongoText.fresh());
                named.putAll(document);
                its.add(named);
            }
        }
        return its;
    }

    private static Object with(Step its) {
        return its == null || its.with().isEmpty() ? null : its.with().get(0);
    }

    private static void put(Map<String, Object> command, String name, Object value) {
        if (value != null) {
            command.put(name, value);
        }
    }

    private static Told page(Map<String, Object> said, String box) {
        String of = Bson.text(Bson.at(said, "cursor", "ns"));
        return new Told(Bson.list(Bson.at(said, "cursor", "firstBatch")).stream().map(Bson::map).toList(), figure(Bson.at(said, "cursor", "id")),
                of.contains(".") ? of.substring(of.indexOf('.') + 1) : box, "", false, "");
    }
}
