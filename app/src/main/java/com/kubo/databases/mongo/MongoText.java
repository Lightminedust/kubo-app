package com.kubo.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson.Bytes;
import com.kubo.databases.mongo.Bson.Code;
import com.kubo.databases.mongo.Bson.Edge;
import com.kubo.databases.mongo.Bson.Exact;
import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.Bson.Pattern;
import com.kubo.databases.mongo.Bson.Pointer;
import com.kubo.databases.mongo.Bson.Stamp;
import com.kubo.databases.mongo.Bson.Symbol;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Documents as somebody writes them: the way of the MongoDB shell, that of any JSON file, and the one its tools write their files in.
 * What is written by {@link #write} is read back as the same values, down to the kind of each figure.
 */
public final class MongoText {

    /** What is written cannot be read. */
    public static final class Wrong extends RuntimeException {
        private final int at;

        Wrong(int at, String words) {
            super(words);
            this.at = at;
        }

        public int at() {
            return at;
        }

        public int line(String text) {
            return 1 + (int) text.substring(0, Math.min(at, text.length())).chars().filter(one -> one == '\n').count();
        }
    }

    public enum Kind { KEY, WORD, OPERATOR, TEXT, FIGURE, TRUTH, MADE, NOTE, MARK }

    /** A piece of the text. */
    public record Token(Kind kind, int from, int to, String text) {
        public boolean is(String mark) {
            return kind == Kind.MARK && text.equals(mark);
        }
    }

    private final List<Token> tokens;
    private final int length;
    private int at;

    private MongoText(String text) {
        tokens = tokens(text).stream().filter(one -> one.kind() != Kind.NOTE).toList();
        length = text.length();
    }

    // Read

    /** One value and nothing after it. */
    public static Object read(String text) {
        MongoText its = new MongoText(text);
        Object value = its.value(0);
        if (its.at < its.tokens.size()) {
            throw new Wrong(its.tokens.get(its.at).from(), t("something is left after the end"));
        }
        return value;
    }

    /** The same, where nothing means an empty document. */
    public static Map<String, Object> document(String text) {
        if (text.isBlank()) {
            return new LinkedHashMap<>();
        }
        Object its = read(text);
        if (its instanceof Map<?, ?>) {
            return Bson.map(its);
        }
        throw new Wrong(0, t("a document is expected, between { and }"));
    }

    /** What stands between the brackets of a call: several values. */
    static List<Object> values(String text) {
        MongoText its = new MongoText(text);
        List<Object> all = new ArrayList<>();
        while (its.at < its.tokens.size()) {
            all.add(its.value(0));
            if (its.at < its.tokens.size()) {
                its.want(",");
            }
        }
        return all;
    }

    private Token next() {
        if (at >= tokens.size()) {
            throw new Wrong(length, t("the end is missing"));
        }
        return tokens.get(at++);
    }

    private boolean take(String mark) {
        if (at < tokens.size() && tokens.get(at).is(mark)) {
            at++;
            return true;
        }
        return false;
    }

    private void want(String mark) {
        Token its = next();
        if (!its.is(mark)) {
            throw new Wrong(its.from(), t("{0} is expected before {1}", mark, its.text()));
        }
    }

    private Object value(int deep) {
        if (deep > 150) {
            throw new Wrong(tokens.get(Math.min(at, tokens.size() - 1)).from(), t("too many documents inside one another"));
        }
        Token its = next();
        return switch (its.kind()) {
            case TEXT -> its.text().startsWith("/") ? pattern(its) : plain(its);
            case FIGURE -> figure(its);
            case TRUTH -> switch (its.text()) {
                case "true" -> true;
                case "false" -> false;
                case "null" -> null;
                case "NaN" -> Double.NaN;
                case "Infinity" -> Double.POSITIVE_INFINITY;
                default -> Edge.UNDEFINED;
            };
            case MADE -> made(its);
            case MARK -> switch (its.text()) {
                case "{" -> mapped(deep);
                case "[" -> {
                    List<Object> all = new ArrayList<>();
                    while (!take("]")) {
                        all.add(value(deep + 1));
                        if (!take(",")) {
                            want("]");
                            break;
                        }
                    }
                    yield all;
                }
                case "-" -> {
                    Object figure = value(deep + 1);
                    yield figure instanceof Double one ? (Object) (-one) : figure;
                }
                default -> throw new Wrong(its.from(), t("a value is expected before {0}", its.text()));
            };
            default -> throw new Wrong(its.from(), t("{0} is no value: a text stands between quotes", its.text()));
        };
    }

    private Object mapped(int deep) {
        Map<String, Object> all = new LinkedHashMap<>();
        while (!take("}")) {
            Token name = next();
            if (name.kind() == Kind.MARK || name.kind() == Kind.TEXT && name.text().startsWith("/")) {
                throw new Wrong(name.from(), t("the name of a field is expected before {0}", name.text()));
            }
            String its = name.text().startsWith("\"") || name.text().startsWith("'") ? plain(name) : name.text();
            Token colon = next();
            if (!colon.is(":")) {
                throw new Wrong(colon.from(), t("{0} is expected before {1}", ":", colon.text()));
            }
            all.put(its, value(deep + 1));
            if (!take(",")) {
                want("}");
                break;
            }
        }
        return told(all);
    }

    private static Pattern pattern(Token its) {
        int end = its.text().lastIndexOf('/');
        return new Pattern(its.text().substring(1, end).replace("\\/", "/"), its.text().substring(end + 1));
    }

    private static String plain(Token its) {
        String text = its.text();
        if (text.indexOf('\\') < 0) {
            return text.substring(1, text.length() - 1);
        }
        StringBuilder all = new StringBuilder(text.length());
        for (int i = 1; i < text.length() - 1; i++) {
            char one = text.charAt(i);
            if (one != '\\') {
                all.append(one);
                continue;
            }
            char after = text.charAt(++i);
            switch (after) {
                case 'n' -> all.append('\n');
                case 't' -> all.append('\t');
                case 'r' -> all.append('\r');
                case 'b' -> all.append('\b');
                case 'f' -> all.append('\f');
                case 'u' -> {
                    try {
                        all.append((char) Integer.parseInt(text.substring(i + 1, i + 5), 16));
                        i += 4;
                    } catch (RuntimeException wrong) {
                        throw new Wrong(its.from() + i, t("a letter in figures takes four of them"));
                    }
                }
                default -> all.append(after);
            }
        }
        return all.toString();
    }

    private static Object figure(Token its) {
        String text = its.text().startsWith("+") ? its.text().substring(1) : its.text();
        try {
            if (text.matches("-?\\d+")) {
                long whole = Long.parseLong(text);
                if (whole == (int) whole) {
                    return (int) whole;
                }
                return whole;
            }
            return Double.parseDouble(text);
        } catch (NumberFormatException wrong) {
            throw new Wrong(its.from(), t("{0} is too large a figure", its.text()));
        }
    }

    // What has a name of its own: ObjectId("..."), ISODate("...")

    private Object made(Token its) {
        List<Object> with = new ArrayList<>();
        if (take("(")) {
            while (!take(")")) {
                with.add(value(1));
                if (!take(",")) {
                    want(")");
                    break;
                }
            }
        }
        Object first = with.isEmpty() ? null : with.get(0);
        try {
            return switch (its.text()) {
                case "ObjectId" -> first == null ? fresh() : id(String.valueOf(first));
                case "ISODate", "Date" -> first == null ? Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS)
                        : first instanceof Number its1 ? Instant.ofEpochMilli(its1.longValue()) : moment(String.valueOf(first));
                case "NumberInt", "Int32" -> ((Number) numbered(first)).intValue();
                case "NumberLong", "Long" -> first instanceof String text ? (Object) Long.parseLong(text) : (Object) ((Number) first).longValue();
                case "Double" -> ((Number) numbered(first)).doubleValue();
                case "NumberDecimal", "Decimal128" -> decimal(String.valueOf(first));
                case "UUID" -> new Bytes(4, HexFormat.of().parseHex(String.valueOf(first).replace("-", "")));
                case "BinData" -> new Bytes(((Number) first).intValue(), Base64.getDecoder().decode((String) with.get(1)));
                case "HexData" -> new Bytes(((Number) first).intValue(), HexFormat.of().parseHex((String) with.get(1)));
                case "Timestamp" -> first instanceof Map<?, ?> map ? new Stamp((int) Bson.figure(map.get("t")), (int) Bson.figure(map.get("i")))
                        : new Stamp((int) Bson.figure(first), with.size() < 2 ? 0 : (int) Bson.figure(with.get(1)));
                case "RegExp" -> new Pattern((String) first, with.size() < 2 ? "" : (String) with.get(1));
                case "Code" -> new Code((String) first, with.size() < 2 ? null : Bson.map(with.get(1)));
                case "Symbol", "BSONSymbol" -> new Symbol((String) first);
                case "DBPointer" -> new Pointer((String) first, (Id) with.get(1));
                case "DBRef" -> Bson.doc("$ref", first, "$id", with.get(1));
                case "MinKey" -> Edge.LEAST;
                case "MaxKey" -> Edge.MOST;
                default -> throw new Wrong(its.from(), t("{0} is not known here", its.text()));
            };
        } catch (Wrong wrong) {
            throw wrong;
        } catch (RuntimeException wrong) {
            throw new Wrong(its.from(), t("{0} cannot be made of this", its.text()));
        }
    }

    private static Object numbered(Object its) {
        return its instanceof String text ? (Object) new BigDecimal(text) : its;
    }

    private static Exact decimal(String text) {
        return switch (text) {
            case "NaN" -> new Exact(0x7c00000000000000L, 0);
            case "Infinity" -> new Exact(0x7800000000000000L, 0);
            case "-Infinity" -> new Exact(0xf800000000000000L, 0);
            default -> Exact.of(text);
        };
    }

    private static Id id(String hex) {
        if (!hex.matches("[0-9a-fA-F]{24}")) {
            throw new IllegalArgumentException(hex);
        }
        return new Id(hex.toLowerCase(java.util.Locale.ROOT));
    }

    /** A name nothing has yet, made the way MongoDB makes them. */
    public static Id fresh() {
        byte[] rest = new byte[8];
        java.util.concurrent.ThreadLocalRandom.current().nextBytes(rest);
        return new Id(String.format("%08x", (int) Instant.now().getEpochSecond()) + HexFormat.of().formatHex(rest));
    }

    private static Instant moment(String text) {
        try {
            return OffsetDateTime.parse(text.replaceFirst(" ", "T").replaceFirst("([+-]\\d{2})(\\d{2})$", "$1:$2")).toInstant();
        } catch (DateTimeParseException local) {
            try {
                return LocalDateTime.parse(text.replaceFirst(" ", "T")).toInstant(ZoneOffset.UTC);
            } catch (DateTimeParseException day) {
                return LocalDate.parse(text).atStartOfDay().toInstant(ZoneOffset.UTC);
            }
        }
    }

    /** What the files of the tools write as a document of its own: {"$oid": "..."}. */
    private static Object told(Map<String, Object> its) {
        if (its.isEmpty() || its.size() > 2 || !its.keySet().iterator().next().startsWith("$")) {
            return its;
        }
        String name = its.keySet().iterator().next();
        Object value = its.get(name);
        try {
            return switch (its.size() == 1 ? name : name + its.size()) {
                case "$oid" -> id((String) value);
                case "$date" -> value instanceof Number number ? Instant.ofEpochMilli(number.longValue()) : value instanceof Long whole
                        ? Instant.ofEpochMilli(whole)
                        : moment((String) value);
                case "$numberInt" -> Integer.parseInt((String) value);
                case "$numberLong" -> Long.parseLong(String.valueOf(value));
                case "$numberDouble" -> Double.parseDouble((String) value);
                case "$numberDecimal" -> decimal(String.valueOf(value));
                case "$uuid" -> new Bytes(4, HexFormat.of().parseHex(((String) value).replace("-", "")));
                case "$binary" -> new Bytes(Integer.parseInt(String.valueOf(Bson.map(value).get("subType")), 16),
                        Base64.getDecoder().decode((String) Bson.map(value).get("base64")));
                case "$binary2" -> new Bytes(Integer.parseInt(String.valueOf(its.get("$type")), 16), Base64.getDecoder().decode((String) value));
                case "$timestamp" -> new Stamp((int) Bson.figure(Bson.map(value).get("t")), (int) Bson.figure(Bson.map(value).get("i")));
                case "$regularExpression" -> new Pattern((String) Bson.map(value).get("pattern"), (String) Bson.map(value).get("options"));
                case "$symbol" -> new Symbol((String) value);
                case "$code" -> new Code((String) value, null);
                case "$code2" -> its.containsKey("$scope") ? new Code((String) value, Bson.map(its.get("$scope"))) : its;
                case "$minKey" -> Edge.LEAST;
                case "$maxKey" -> Edge.MOST;
                case "$undefined" -> Edge.UNDEFINED;
                case "$dbPointer" -> new Pointer((String) Bson.map(value).get("$ref"), (Id) Bson.map(value).get("$id"));
                default -> its;
            };
        } catch (RuntimeException something) {
            // Another use of the same name: it stays what it is.
            return its;
        }
    }

    // Cut in pieces

    private static final java.util.Set<String> MAKERS = java.util.Set.of("ObjectId", "ISODate", "Date", "NumberInt", "Int32", "NumberLong", "Long",
            "Double", "NumberDecimal", "Decimal128", "UUID", "BinData", "HexData", "Timestamp", "RegExp", "Code", "Symbol", "BSONSymbol", "DBPointer",
            "DBRef", "MinKey", "MaxKey");

    /** Every piece of a text, even of one that is not finished. */
    public static List<Token> tokens(String text) {
        List<Token> all = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            char one = text.charAt(i);
            int from = i;
            if (Character.isWhitespace(one)) {
                i++;
                continue;
            }
            if (one == '"' || one == '\'' || one == '`') {
                i++;
                while (i < text.length() && text.charAt(i) != one && (text.charAt(i) != '\n' || one == '`')) {
                    i += text.charAt(i) == '\\' ? 2 : 1;
                }
                boolean open = i >= text.length() || text.charAt(i) != one;
                i = Math.min(text.length(), open ? i : i + 1);
                String its = text.substring(from, i);
                all.add(new Token(open ? Kind.WORD : after(text, i) == ':' ? Kind.KEY : Kind.TEXT, from, i, its));
                continue;
            }
            if (text.startsWith("//", i)) {
                int end = text.indexOf('\n', i);
                i = end < 0 ? text.length() : end;
                all.add(new Token(Kind.NOTE, from, i, text.substring(from, i)));
                continue;
            }
            if (text.startsWith("/*", i)) {
                int end = text.indexOf("*/", i + 2);
                i = end < 0 ? text.length() : end + 2;
                all.add(new Token(Kind.NOTE, from, i, text.substring(from, i)));
                continue;
            }
            if (one == '/') {
                int end = i + 1;
                boolean set = false;
                while (end < text.length() && text.charAt(end) != '\n' && (set || text.charAt(end) != '/')) {
                    set = text.charAt(end) == '[' || set && text.charAt(end) != ']';
                    end += text.charAt(end) == '\\' ? 2 : 1;
                }
                if (end < text.length() && text.charAt(end) == '/') {
                    end++;
                    while (end < text.length() && Character.isLetter(text.charAt(end))) {
                        end++;
                    }
                    i = end;
                    all.add(new Token(Kind.TEXT, from, i, text.substring(from, i)));
                    continue;
                }
            }
            if (Character.isDigit(one) || (one == '-' || one == '+' || one == '.') && i + 1 < text.length()
                    && (Character.isDigit(text.charAt(i + 1)) || text.charAt(i + 1) == '.')) {
                i++;
                while (i < text.length() && (Character.isLetterOrDigit(text.charAt(i)) || text.charAt(i) == '.'
                        || (text.charAt(i) == '-' || text.charAt(i) == '+') && "eE".indexOf(text.charAt(i - 1)) >= 0)) {
                    i++;
                }
                String its = text.substring(from, i);
                all.add(new Token(after(text, i) == ':' ? Kind.KEY : its.matches("[+-]?(\\d+\\.?\\d*|\\.\\d+)([eE][+-]?\\d+)?") ? Kind.FIGURE
                        : Kind.WORD, from, i, its));
                continue;
            }
            if (Character.isJavaIdentifierStart(one)) {
                while (i < text.length() && Character.isJavaIdentifierPart(text.charAt(i))) {
                    i++;
                }
                String its = text.substring(from, i);
                if (its.equals("new")) {
                    continue;
                }
                Kind kind = after(text, i) == ':' ? its.startsWith("$") ? Kind.OPERATOR : Kind.KEY
                        : List.of("true", "false", "null", "undefined", "NaN", "Infinity").contains(its) ? Kind.TRUTH
                        : MAKERS.contains(its) && after(text, i) == '(' || its.equals("MinKey") || its.equals("MaxKey") ? Kind.MADE : Kind.WORD;
                all.add(new Token(kind, from, i, its));
                continue;
            }
            i++;
            all.add(new Token(Kind.MARK, from, i, text.substring(from, i)));
        }
        return all;
    }

    private static char after(String text, int from) {
        int at = from;
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        return at < text.length() ? text.charAt(at) : '\0';
    }

    // Written

    /** As the shell of MongoDB writes it, one field on each line. */
    public static String write(Object its) {
        StringBuilder all = new StringBuilder();
        write(all, its, 0, true);
        return all.toString();
    }

    /** The same on one line. */
    public static String line(Object its) {
        StringBuilder all = new StringBuilder();
        write(all, its, 0, false);
        return all.toString();
    }

    private static void write(StringBuilder all, Object its, int deep, boolean aired) {
        switch (its) {
            case Map<?, ?> map -> {
                if (map.isEmpty()) {
                    all.append("{}");
                    return;
                }
                all.append(aired ? "{" : "{ ");
                boolean first = true;
                for (Map.Entry<?, ?> one : map.entrySet()) {
                    all.append(first ? "" : aired ? "," : ", ");
                    first = false;
                    down(all, deep + 1, aired);
                    all.append(name(String.valueOf(one.getKey()))).append(": ");
                    write(all, one.getValue(), deep + 1, aired);
                }
                down(all, deep, aired);
                all.append(aired ? "}" : " }");
            }
            case List<?> list -> {
                // What is short stands on one line even in a document that is set out.
                boolean wide = aired && (list.stream().anyMatch(one -> one instanceof Map<?, ?> || one instanceof List<?>)
                        || list.stream().mapToInt(one -> line(one).length() + 2).sum() > 90);
                all.append('[');
                for (int i = 0; i < list.size(); i++) {
                    all.append(i == 0 ? "" : wide ? "," : ", ");
                    down(all, deep + 1, wide);
                    write(all, list.get(i), deep + 1, wide);
                }
                if (!list.isEmpty()) {
                    down(all, deep, wide);
                }
                all.append(']');
            }
            case null, default -> all.append(plain(its));
        }
    }

    private static void down(StringBuilder all, int deep, boolean aired) {
        if (aired) {
            all.append('\n').append("  ".repeat(deep));
        }
    }

    public static String name(String its) {
        return its.matches("[A-Za-z_$][A-Za-z0-9_$]*") ? its : quoted(its);
    }

    /** A value that holds no other. */
    public static String plain(Object its) {
        return switch (its) {
            case null -> "null";
            case String text -> quoted(text);
            case Boolean truth -> truth.toString();
            case Integer whole -> whole.toString();
            case Long whole -> whole == whole.intValue() ? "NumberLong(" + whole + ")" : Math.abs(whole) < 1L << 53 ? whole.toString()
                    : "NumberLong(\"" + whole + "\")";
            case Double part -> figure(part);
            case Exact exact -> "NumberDecimal(\"" + exact + "\")";
            case Id id -> "ObjectId(\"" + id.hex() + "\")";
            case Instant moment -> "ISODate(\"" + moment + "\")";
            case Bytes bytes -> bytes.uuid() != null ? "UUID(\"" + bytes.uuid() + "\")" : "BinData(" + bytes.kind() + ", \""
                    + Base64.getEncoder().encodeToString(bytes.raw()) + "\")";
            case Pattern pattern -> pattern.options().matches("[a-z]*") && !pattern.text().isEmpty() && !pattern.text().contains("\n")
                    ? "/" + pattern.text().replaceAll("(?<!\\\\)/", "\\\\/") + "/" + pattern.options()
                    : "RegExp(" + quoted(pattern.text()) + ", " + quoted(pattern.options()) + ")";
            case Stamp stamp -> "Timestamp(" + Integer.toUnsignedString(stamp.seconds()) + ", " + Integer.toUnsignedString(stamp.turn()) + ")";
            case Code code -> "Code(" + quoted(code.text()) + (code.scope() == null ? "" : ", " + line(code.scope())) + ")";
            case Symbol symbol -> "Symbol(" + quoted(symbol.text()) + ")";
            case Pointer pointer -> "DBPointer(" + quoted(pointer.to()) + ", ObjectId(\"" + pointer.id().hex() + "\"))";
            case Edge edge -> edge == Edge.LEAST ? "MinKey" : edge == Edge.MOST ? "MaxKey" : "undefined";
            default -> line(its);
        };
    }

    private static String figure(double its) {
        if (Double.isNaN(its) || Double.isInfinite(its)) {
            return Double.isNaN(its) ? "NaN" : its > 0 ? "Infinity" : "-Infinity";
        }
        String text = Double.toString(its);
        if (text.contains("E") && Math.abs(its) < 1e15 && Math.abs(its) > 1e-6) {
            text = new BigDecimal(text).toPlainString();
        }
        return text.contains(".") || text.contains("E") ? text : text + ".0";
    }

    public static String quoted(String text) {
        StringBuilder all = new StringBuilder(text.length() + 2).append('"');
        for (int i = 0; i < text.length(); i++) {
            char one = text.charAt(i);
            switch (one) {
                case '"' -> all.append("\\\"");
                case '\\' -> all.append("\\\\");
                case '\n' -> all.append("\\n");
                case '\r' -> all.append("\\r");
                case '\t' -> all.append("\\t");
                default -> {
                    if (one < 0x20 || one == 0x7f) {
                        all.append(String.format("\\u%04x", (int) one));
                    } else {
                        all.append(one);
                    }
                }
            }
        }
        return all.append('"').toString();
    }

    /** As its tools write their files, on one line: any program reads it, and nothing is lost. */
    public static String json(Object its) {
        StringBuilder all = new StringBuilder();
        json(all, its);
        return all.toString();
    }

    private static void json(StringBuilder all, Object its) {
        switch (its) {
            case Map<?, ?> map -> {
                all.append('{');
                boolean first = true;
                for (Map.Entry<?, ?> one : map.entrySet()) {
                    all.append(first ? "" : ",").append(quoted(String.valueOf(one.getKey()))).append(':');
                    first = false;
                    json(all, one.getValue());
                }
                all.append('}');
            }
            case List<?> list -> {
                all.append('[');
                for (int i = 0; i < list.size(); i++) {
                    all.append(i == 0 ? "" : ",");
                    json(all, list.get(i));
                }
                all.append(']');
            }
            case Double part when part.isNaN() || part.isInfinite() -> named(all, "$numberDouble", quoted(figure(part)));
            case Long whole when whole == whole.intValue() || Math.abs(whole) >= 1L << 53 -> named(all, "$numberLong", quoted(whole.toString()));
            case Exact exact -> named(all, "$numberDecimal", quoted(exact.toString()));
            case Id id -> named(all, "$oid", quoted(id.hex()));
            case Instant moment -> named(all, "$date", moment.isBefore(Instant.EPOCH) || moment.isAfter(Instant.parse("9999-12-31T23:59:59.999Z"))
                    ? "{\"$numberLong\":\"" + moment.toEpochMilli() + "\"}" : quoted(moment.toString()));
            case Bytes bytes -> named(all, "$binary", "{\"base64\":\"" + Base64.getEncoder().encodeToString(bytes.raw()) + "\",\"subType\":\""
                    + String.format("%02x", bytes.kind()) + "\"}");
            case Pattern pattern -> named(all, "$regularExpression", "{\"pattern\":" + quoted(pattern.text()) + ",\"options\":"
                    + quoted(pattern.options()) + "}");
            case Stamp stamp -> named(all, "$timestamp", "{\"t\":" + Integer.toUnsignedString(stamp.seconds()) + ",\"i\":"
                    + Integer.toUnsignedString(stamp.turn())
                    + "}");
            case Code code -> {
                all.append("{\"$code\":").append(quoted(code.text()));
                if (code.scope() != null) {
                    all.append(",\"$scope\":");
                    json(all, code.scope());
                }
                all.append('}');
            }
            case Symbol symbol -> named(all, "$symbol", quoted(symbol.text()));
            case Pointer pointer -> named(all, "$dbPointer", "{\"$ref\":" + quoted(pointer.to()) + ",\"$id\":{\"$oid\":\"" + pointer.id().hex()
                    + "\"}}");
            case Edge edge -> named(all, edge == Edge.LEAST ? "$minKey" : edge == Edge.MOST ? "$maxKey" : "$undefined", edge == Edge.UNDEFINED
                    ? "true" : "1");
            case null, default -> all.append(plain(its));
        }
    }

    private static void named(StringBuilder all, String name, String value) {
        all.append("{\"").append(name).append("\":").append(value).append('}');
    }
}
