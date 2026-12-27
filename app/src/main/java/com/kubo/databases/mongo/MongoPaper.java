package com.kubo.databases.mongo;

import static com.kubo.databases.mongo.Bson.doc;
import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.Bson.Id;
import com.kubo.databases.mongo.MongoTalk.Look;
import com.kubo.databases.mongo.MongoTalk.Put;
import com.kubo.databases.mongo.MongoTalk.Twice;
import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.io.Writer;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.zip.GZIPInputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Documents in files: as JSON any program reads, as a sheet, or as MongoDB keeps them. A whole database goes in the folders its own
 * tools make, so that {@code mongorestore} reads what Kubo wrote and Kubo what {@code mongodump} did.
 */
public final class MongoPaper {

    public enum Kind {
        /** One list of documents. */
        JSON("json"),
        /** One document on each line. */
        LINES("jsonl"), CSV("csv"),
        /** As they are kept. */
        BSON("bson");

        private final String end;

        Kind(String end) {
            this.end = end;
        }

        public String end() {
            return end;
        }

        static Kind of(Path file) {
            String name = file.getFileName().toString().toLowerCase(Locale.ROOT).replaceAll("\\.gz$", "");
            return name.endsWith(".csv") || name.endsWith(".tsv") ? CSV : name.endsWith(".bson") ? BSON : JSON;
        }
    }

    /**
     * What is in a file.
     *
     * @param first the first ones
     * @param all   whether those are all there are
     */
    public record Sheet(Path file, Kind kind, List<Map<String, Object>> first, boolean all) {
    }

    /** A collection in a saved database. @param options how it was made; @param indexes what it had to find things */
    public record Saved(String box, String entry, Map<String, Object> options, List<Map<String, Object>> indexes, long bytes) {
    }

    private static final int LOOKED = 100;

    private MongoPaper() {
    }

    // Written

    /** @return how many went out */
    public static long write(MongoTalk talk, Box box, Look look, Kind kind, OutputStream to, LongConsumer told, BooleanSupplier enough)
            throws IOException {
        List<String> names = kind != Kind.CSV ? List.of() : names(talk.samples(box.base(), List.of(box), 1_000).get(0));
        return write(kind, names, to, act -> talk.each(box.base(), box.name(), look, act, enough), told);
    }

    /** Those that are on the screen. */
    public static long write(List<Map<String, Object>> documents, Kind kind, OutputStream to) throws IOException {
        return write(kind, kind == Kind.CSV ? names(documents) : List.of(), to, act -> {
            documents.forEach(act);
            return documents.size();
        }, many -> { });
    }

    private interface Source {
        long each(java.util.function.Consumer<Map<String, Object>> act);
    }

    private static long write(Kind kind, List<String> names, OutputStream to, Source from, LongConsumer told) throws IOException {
        long[] many = {0};
        try {
            if (kind == Kind.BSON) {
                from.each(one -> {
                    put(to, Bson.write(one));
                    told.accept(++many[0]);
                });
                return many[0];
            }
            Writer out = new BufferedWriter(new OutputStreamWriter(to, StandardCharsets.UTF_8));
            if (kind == Kind.JSON) {
                out.write("[\n");
            } else if (kind == Kind.CSV) {
                out.write(String.join(",", names.stream().map(MongoPaper::cell).toList()) + "\r\n");
            }
            from.each(one -> {
                try {
                    if (kind == Kind.CSV) {
                        Map<String, String> flat = flat(one);
                        out.write(String.join(",", names.stream().map(name -> cell(flat.getOrDefault(name, ""))).toList()) + "\r\n");
                    } else {
                        out.write((kind == Kind.JSON && many[0] > 0 ? ",\n" : "") + MongoText.json(one) + (kind == Kind.LINES ? "\n" : ""));
                    }
                } catch (IOException full) {
                    throw new UncheckedIOException(full);
                }
                told.accept(++many[0]);
            });
            out.write(kind == Kind.JSON ? "\n]\n" : "");
            out.flush();
            return many[0];
        } catch (UncheckedIOException full) {
            throw full.getCause();
        }
    }

    private static void put(OutputStream to, byte[] raw) {
        try {
            to.write(raw);
        } catch (IOException full) {
            throw new UncheckedIOException(full);
        }
    }

    /** Every field that stands in one of them, in a sheet each has its column. */
    static List<String> names(Collection<Map<String, Object>> documents) {
        java.util.Set<String> all = new java.util.LinkedHashSet<>();
        documents.forEach(one -> all.addAll(flat(one).keySet()));
        return List.copyOf(all);
    }

    /** What is inside of others comes out beside them: "address.city". A list stays one value. */
    public static Map<String, String> flat(Map<String, Object> document) {
        Map<String, String> all = new LinkedHashMap<>();
        flat("", document, all);
        return all;
    }

    private static void flat(String path, Map<String, Object> its, Map<String, String> all) {
        its.forEach((name, value) -> {
            String way = path + name;
            if (value instanceof Map<?, ?> map && !map.isEmpty()) {
                flat(way + ".", Bson.map(value), all);
            } else {
                all.put(way, said(value));
            }
        });
    }

    /** A value as a sheet holds it. */
    public static String said(Object value) {
        return switch (value) {
            case null -> "";
            case String text -> text;
            case Id id -> id.hex();
            case Instant moment -> moment.toString();
            case Bson.Exact exact -> exact.toString();
            case Double part -> part == Math.rint(part) && Math.abs(part) < 1e15 ? String.valueOf(part.longValue()) : part.toString();
            case Bson.Bytes bytes when bytes.uuid() != null -> bytes.uuid();
            case Map<?, ?> map -> MongoText.json(map);
            case List<?> list -> MongoText.json(list);
            case Number figure -> figure.toString();
            case Boolean truth -> truth.toString();
            default -> MongoText.json(value);
        };
    }

    private static String cell(String its) {
        return its.matches("(?s).*[,\"\\r\\n].*") || !its.isEmpty() && (Character.isWhitespace(its.charAt(0))) ? "\"" + its.replace("\"", "\"\"")
                + "\""
                : its;
    }

    // Read

    private static InputStream open(Path file) throws IOException {
        InputStream in = new BufferedInputStream(Files.newInputStream(file), 64 * 1024);
        return unpressed(in);
    }

    private static InputStream unpressed(InputStream in) throws IOException {
        in.mark(2);
        boolean pressed = in.read() == 0x1f && in.read() == 0x8b;
        in.reset();
        return pressed ? new BufferedInputStream(new GZIPInputStream(in), 64 * 1024) : in;
    }

    public static Sheet look(Path file) throws IOException {
        Kind kind = Kind.of(file);
        List<Map<String, Object>> first = new ArrayList<>();
        try (Documents all = documents(file)) {
            while (all.hasNext() && first.size() < LOOKED) {
                first.add(all.next());
            }
            if (first.isEmpty()) {
                throw new IOException(t("no document in it"));
            }
            return new Sheet(file, kind, List.copyOf(first), !all.hasNext());
        } catch (UncheckedIOException broken) {
            throw broken.getCause();
        }
    }

    /** One after the other: a file may be larger than the memory. */
    public abstract static class Documents implements Iterator<Map<String, Object>>, AutoCloseable {
        private final AutoCloseable from;
        private Map<String, Object> ready;
        private boolean over;
        private long many;

        Documents(AutoCloseable from) {
            this.from = from;
        }

        /** Null after the last one. */
        abstract Map<String, Object> read() throws IOException;

        @Override
        public boolean hasNext() {
            if (ready == null && !over) {
                try {
                    ready = read();
                    many++;
                } catch (IOException | MongoText.Wrong broken) {
                    throw new UncheckedIOException(new IOException(t("document {0}: {1}", many + 1, broken.getMessage()), broken));
                }
                over = ready == null;
            }
            return ready != null;
        }

        @Override
        public Map<String, Object> next() {
            if (!hasNext()) {
                throw new NoSuchElementException();
            }
            Map<String, Object> its = ready;
            ready = null;
            return its;
        }

        @Override
        public void close() throws IOException {
            try {
                from.close();
            } catch (IOException failed) {
                throw failed;
            } catch (Exception never) {
                throw new IOException(never);
            }
        }
    }

    public static Documents documents(Path file) throws IOException {
        InputStream in = open(file);
        return switch (Kind.of(file)) {
            case BSON -> kept(in);
            case CSV -> sheet(in, file.getFileName().toString().toLowerCase(Locale.ROOT).contains(".tsv") ? '\t' : ',');
            default -> written(in);
        };
    }

    private static Documents kept(InputStream in) {
        return new Documents(in) {
            @Override
            Map<String, Object> read() throws IOException {
                byte[] size = in.readNBytes(4);
                if (size.length == 0) {
                    return null;
                }
                int many = size.length < 4 ? 0 : ByteBuffer.wrap(size).order(ByteOrder.LITTLE_ENDIAN).getInt();
                if (many < 5 || many > 64 << 20) {
                    throw new IOException(t("this is not a document of MongoDB"));
                }
                byte[] all = new byte[many];
                System.arraycopy(size, 0, all, 0, 4);
                if (in.readNBytes(all, 4, many - 4) < many - 4) {
                    throw new EOFException(t("the end is missing"));
                }
                return Bson.read(all);
            }
        };
    }

    /** One list, or documents one after the other with or without anything between them. */
    static Documents written(InputStream in) {
        Reader from = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 64 * 1024);
        return new Documents(from) {
            @Override
            Map<String, Object> read() throws IOException {
                int one = from.read();
                while (one >= 0 && one != '{') {
                    if (!Character.isWhitespace(one) && "[],;\ufeff".indexOf(one) < 0) {
                        throw new IOException(t("a document is expected, between { and }"));
                    }
                    one = from.read();
                }
                if (one < 0) {
                    return null;
                }
                StringBuilder all = new StringBuilder("{");
                int deep = 1;
                int quote = 0;
                while (deep > 0) {
                    one = from.read();
                    if (one < 0) {
                        throw new EOFException(t("the end is missing"));
                    }
                    all.append((char) one);
                    if (quote != 0) {
                        if (one == '\\') {
                            all.append((char) from.read());
                        } else if (one == quote) {
                            quote = 0;
                        }
                    } else if (one == '"' || one == '\'') {
                        quote = one;
                    } else if (one == '{') {
                        deep++;
                    } else if (one == '}') {
                        deep--;
                    }
                }
                Object its = MongoText.read(all.toString());
                if (!(its instanceof Map<?, ?>)) {
                    throw new IOException(t("a document is expected, between { and }"));
                }
                return Bson.map(its);
            }
        };
    }

    private static Documents sheet(InputStream in, char usual) throws IOException {
        BufferedReader from = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8), 64 * 1024);
        from.mark(8_192);
        String head = from.readLine();
        from.reset();
        char mark = usual == '\t' ? '\t' : head != null && head.chars().filter(one -> one == ';').count() > head.chars().filter(one -> one == ',')
                .count()
                ? ';' : ',';
        List<String> names = row(from, mark);
        if (names == null || names.stream().allMatch(String::isBlank)) {
            throw new IOException(t("no document in it"));
        }
        names.set(0, names.get(0).replace("\ufeff", ""));
        return new Documents(from) {
            @Override
            Map<String, Object> read() throws IOException {
                List<String> its = row(from, mark);
                while (its != null && its.size() == 1 && its.get(0).isBlank()) {
                    its = row(from, mark);
                }
                if (its == null) {
                    return null;
                }
                Map<String, Object> all = new LinkedHashMap<>();
                for (int i = 0; i < Math.min(names.size(), its.size()); i++) {
                    if (!its.get(i).isEmpty() && !names.get(i).isBlank()) {
                        set(all, names.get(i).strip(), guessed(names.get(i), its.get(i)));
                    }
                }
                return all;
            }
        };
    }

    private static List<String> row(Reader in, char mark) throws IOException {
        List<String> all = new ArrayList<>();
        StringBuilder one = new StringBuilder();
        boolean quoted = false;
        int its = in.read();
        if (its < 0) {
            return null;
        }
        for (; its >= 0; its = in.read()) {
            if (quoted) {
                if (its == '"') {
                    in.mark(1);
                    if (in.read() == '"') {
                        one.append('"');
                    } else {
                        in.reset();
                        quoted = false;
                    }
                } else {
                    one.append((char) its);
                }
            } else if (its == '"' && one.isEmpty()) {
                quoted = true;
            } else if (its == mark) {
                all.add(one.toString());
                one.setLength(0);
            } else if (its == '\n') {
                break;
            } else if (its != '\r') {
                one.append((char) its);
            }
        }
        all.add(one.toString());
        return all;
    }

    /** "address.city" goes inside of "address". */
    private static void set(Map<String, Object> all, String path, Object value) {
        int dot = path.indexOf('.');
        if (dot <= 0 || dot == path.length() - 1) {
            all.put(path, value);
        } else {
            Object inside = all.computeIfAbsent(path.substring(0, dot), name -> new LinkedHashMap<String, Object>());
            if (inside instanceof Map<?, ?>) {
                set(Bson.map(inside), path.substring(dot + 1), value);
            }
        }
    }

    /** What a cell is: a sheet does not say. A figure that begins with 0, such as a telephone, stays a text. */
    static Object guessed(String name, String its) {
        String text = its.strip();
        if (text.matches("-?(0|[1-9]\\d{0,17})")) {
            long whole = Long.parseLong(text);
            return whole == (int) whole ? (Object) (int) whole : (Object) whole;
        }
        if (text.matches("-?(0|[1-9]\\d*)\\.\\d+([eE][+-]?\\d+)?")) {
            return Double.parseDouble(text);
        }
        if (text.equals("true") || text.equals("false")) {
            return text.equals("true");
        }
        if (text.matches("[0-9a-f]{24}") && (name.endsWith("_id") || name.endsWith("Id"))) {
            return new Id(text);
        }
        if (text.matches("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}.*")) {
            try {
                return MongoText.read("ISODate(\"" + text + "\")");
            } catch (MongoText.Wrong words) {
                return its;
            }
        }
        if (text.startsWith("{") && text.endsWith("}") || text.startsWith("[") && text.endsWith("]")) {
            try {
                return MongoText.read(text);
            } catch (MongoText.Wrong words) {
                return its;
            }
        }
        return its;
    }

    // A whole database

    /** @param told how many documents went, of which collection */
    public static long save(MongoTalk talk, String base, List<Box> boxes, OutputStream to, java.util.function.BiConsumer<String, Long> told,
            BooleanSupplier enough) throws IOException {
        long all = 0;
        try (ZipOutputStream out = new ZipOutputStream(to)) {
            for (Box box : boxes) {
                if (box.name().startsWith("system.")) {
                    continue;
                }
                List<Object> indexes = new ArrayList<>(box.kind() == Box.Kind.VIEW ? List.of() : talk.specs(base, box.name()));
                String name = base + "/" + java.net.URLEncoder.encode(box.name(), StandardCharsets.UTF_8);
                out.putNextEntry(new ZipEntry(name + ".metadata.json"));
                out.write(MongoText.json(doc("options", box.options(), "indexes", indexes, "collectionName", box.name(), "type",
                        box.kind() == Box.Kind.VIEW ? "view" : box.kind() == Box.Kind.SERIES ? "timeseries" : "collection"))
                        .getBytes(StandardCharsets.UTF_8));
                out.closeEntry();
                if (box.kind() == Box.Kind.VIEW) {
                    continue;
                }
                // What keeps measures is copied by its drawers, as the tools of MongoDB do.
                Box from = box.kind() == Box.Kind.SERIES && drawers(talk, base, box.name()) ? new Box(base, DRAWERS + box.name(), Box.Kind.BOX, -1,
                        -1, -1, -1, List.of(), Map.of(), "") : box;
                out.putNextEntry(new ZipEntry((from == box ? name : base + "/" + DRAWERS + name.substring(base.length() + 1)) + ".bson"));
                all += write(talk, from, Look.ALL, Kind.BSON, new Open(out), many -> told.accept(box.name(), many), enough);
                out.closeEntry();
            }
        }
        return all;
    }

    private static final String DRAWERS = "system.buckets.";

    /** Whether they may be read: the servers to come do without them. */
    private static boolean drawers(MongoTalk talk, String base, String box) {
        try {
            return !talk.find(base, DRAWERS + box, Look.ALL, 1).documents().isEmpty();
        } catch (MongoTalk.Refused closed) {
            return false;
        }
    }

    /** What is written in one entry must not close the others. */
    private static final class Open extends java.io.FilterOutputStream {
        Open(OutputStream out) {
            super(out);
        }

        @Override
        public void write(byte[] raw, int from, int many) throws IOException {
            out.write(raw, from, many);
        }

        @Override
        public void close() throws IOException {
            flush();
        }
    }

    public static List<Saved> saved(Path file) throws IOException {
        try (ZipFile zip = new ZipFile(file.toFile())) {
            List<Saved> all = new ArrayList<>();
            for (ZipEntry one : java.util.Collections.list(zip.entries())) {
                String name = one.getName();
                if (!name.matches(".*\\.metadata\\.json(\\.gz)?") || name.contains("system.")) {
                    continue;
                }
                Map<String, Object> its;
                try (InputStream in = unpressed(new BufferedInputStream(zip.getInputStream(one)))) {
                    its = MongoText.document(new String(in.readAllBytes(), StandardCharsets.UTF_8));
                } catch (MongoText.Wrong broken) {
                    throw new IOException(name + ": " + broken.getMessage(), broken);
                }
                String entry = name.replace(".metadata.json", ".bson");
                String called = Bson.text(its.get("collectionName"));
                ZipEntry documents = zip.getEntry(entry);
                if (documents == null) {
                    entry = entry.substring(0, entry.lastIndexOf('/') + 1) + DRAWERS + entry.substring(entry.lastIndexOf('/') + 1);
                    documents = zip.getEntry(entry);
                }
                all.add(new Saved(called.isEmpty() ? java.net.URLDecoder.decode(name.substring(name.lastIndexOf('/') + 1).replaceAll(
                        "\\.metadata\\.json.*", ""), StandardCharsets.UTF_8) : called, documents == null ? "" : entry, Bson.map(its.get("options")),
                        Bson.list(its.get("indexes")).stream().map(Bson::map).toList(), documents == null ? 0 : Math.max(0, documents.getSize())));
            }
            if (all.isEmpty()) {
                throw new IOException(t("no database in it"));
            }
            return all;
        }
    }

    /** Puts a saved database in this one: its collections, what is in them, then what helps to find it. */
    public static long restore(MongoTalk talk, String base, Path file, List<Saved> those, Twice twice, java.util.Set<String> there,
            java.util.function.BiConsumer<String, Long> told, BooleanSupplier enough) throws IOException {
        long all = 0;
        try (ZipFile zip = new ZipFile(file.toFile())) {
            // What another one gives comes after that one.
            for (Saved one : those.stream().sorted(java.util.Comparator.comparing((Saved its) -> its.options().containsKey("viewOn"))).toList()) {
                if (!there.contains(one.box())) {
                    talk.create(base, one.box(), one.options());
                }
                if (!one.entry().isEmpty()) {
                    try (Documents documents = kept(unpressed(new BufferedInputStream(zip.getInputStream(zip.getEntry(one.entry())), 64 * 1024)))) {
                        String to = one.entry().contains("/" + DRAWERS) || one.entry().startsWith(DRAWERS) ? DRAWERS + one.box() : one.box();
                        Put put = talk.insert(base, to, documents, twice, many -> told.accept(one.box(), many), enough);
                        all += put.put();
                        if (!put.refused().isEmpty()) {
                            throw new IOException(one.box() + ": " + put.refused());
                        }
                    } catch (UncheckedIOException broken) {
                        throw broken.getCause();
                    }
                }
                for (Map<String, Object> index : one.indexes()) {
                    if (!Bson.text(index.get("name")).equals("_id_") && !Bson.map(index.get("key")).isEmpty()) {
                        Map<String, Object> more = new LinkedHashMap<>(index);
                        more.keySet().removeAll(List.of("v", "key", "ns", "background"));
                        talk.index(base, one.box(), Bson.map(index.get("key")), more);
                    }
                }
            }
        }
        return all;
    }
}
