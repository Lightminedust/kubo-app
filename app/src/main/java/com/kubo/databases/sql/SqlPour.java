package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.Pipe;
import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.SqlTalk.Tool;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Whole copies of a database, out of it and into it: through the tools that came with the server, never through a file of their own there.
 * One that is refused half way leaves nothing behind on a PostgreSQL; a MySQL keeps what was done before.
 */
public final class SqlPour {

    /**
     * What a file of statements holds.
     *
     * @param archive  whether pg_dump wrote it in its own way, which only pg_restore reads
     * @param tables   those it makes
     * @param drops    those it takes away first
     * @param named    whether it says itself which database it goes to
     * @param other    whether it was written for the other kind of server
     * @param all      whether it was read to its end
     */
    public record Copy(Path file, long bytes, boolean archive, List<String> tables, List<String> drops, boolean named, boolean other, boolean all) {
    }

    interface Opens {
        Pipe open(Tool tool) throws IOException;
    }

    /** How much of a file is looked at before it is sent. */
    private static final long LOOKED = 96L << 20;
    private static final int CHUNK = 64 * 1024;
    private static final String DONE = "kubo-all-done";
    private static final byte[] ARCHIVE = "PGDMP".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern MAKES = Pattern.compile("(?i)^\\s*create\\s+(?:unlogged\\s+)?table\\s+(?:if\\s+not\\s+exists\\s+)?((?:[\\w$]+|\"[^\"]+\"|`[^`]+`)"
            + "(?:\\.(?:[\\w$]+|\"[^\"]+\"|`[^`]+`))?)");
    private static final Pattern DROPS = Pattern.compile("(?i)^\\s*drop\\s+table\\s+(?:if\\s+exists\\s+)?((?:[\\w$]+|\"[^\"]+\"|`[^`]+`)(?:\\.(?:[\\w$]+|\"[^\"]+\"|`[^`]+`))?)");
    private static final Pattern NAMES = Pattern.compile("(?i)^\\s*(\\\\connect\\b|\\\\c\\s|use\\s+[`\\w]|create\\s+database\\b).*");
    private static final Pattern OF_POSTGRES = Pattern.compile("(?i)^(-- PostgreSQL database dump|COPY .* FROM stdin;|SET (statement_timeout|default_tablespace|search_path)\\b.*|"
            + "SELECT pg_catalog\\..*).*");
    private static final Pattern OF_MYSQL = Pattern.compile("(?i)^(-- (MySQL|MariaDB) dump|/\\*!\\d{5}|LOCK TABLES `|\\).*ENGINE=).*");

    private SqlPour() {
    }

    // What there is in it

    private static InputStream open(Path file) throws IOException {
        InputStream in = new BufferedInputStream(Files.newInputStream(file), CHUNK);
        in.mark(8);
        int first = in.read();
        int second = in.read();
        in.reset();
        return first == 0x1f && second == 0x8b ? new BufferedInputStream(new GZIPInputStream(in, CHUNK), CHUNK) : in;
    }

    /** Looks at a file without sending any of it. */
    public static Copy look(Engine engine, Path file) throws IOException {
        long bytes = Files.size(file);
        try (InputStream in = open(file)) {
            in.mark(8);
            byte[] head = in.readNBytes(ARCHIVE.length);
            in.reset();
            if (java.util.Arrays.equals(head, ARCHIVE)) {
                return new Copy(file, bytes, true, List.of(), List.of(), false, engine != Engine.POSTGRES, true);
            }
            Set<String> makes = new LinkedHashSet<>();
            Set<String> drops = new LinkedHashSet<>();
            boolean named = false;
            boolean postgres = false;
            boolean mysql = false;
            boolean rows = false;
            long read = 0;
            byte[] line = new byte[1024];
            int many = 0;
            boolean all = false;
            byte[] chunk = new byte[CHUNK];
            outer:
            while (read < LOOKED) {
                int got = in.read(chunk);
                if (got < 0) {
                    all = true;
                    break;
                }
                read += got;
                for (int i = 0; i < got; i++) {
                    if (chunk[i] != '\n') {
                        // Only how a line begins says what it is; those of rows may be very long.
                        if (many < line.length) {
                            line[many++] = chunk[i];
                        }
                        continue;
                    }
                    String its = new String(line, 0, many, StandardCharsets.UTF_8).replace("\r", "");
                    many = 0;
                    if (rows) {
                        rows = !its.equals("\\.");
                        continue;
                    }
                    if (its.isEmpty()) {
                        continue;
                    }
                    postgres |= OF_POSTGRES.matcher(its).matches();
                    mysql |= OF_MYSQL.matcher(its).matches();
                    rows = its.regionMatches(true, 0, "copy ", 0, 5) && its.toLowerCase(java.util.Locale.ROOT).contains("from stdin");
                    Matcher made = MAKES.matcher(its);
                    Matcher gone = DROPS.matcher(its);
                    if (made.find()) {
                        makes.add(plain(made.group(1)));
                    } else if (gone.find()) {
                        drops.add(plain(gone.group(1)));
                    }
                    named |= NAMES.matcher(its).matches();
                    if (read > LOOKED) {
                        break outer;
                    }
                }
            }
            if (many > 0) {
                Matcher made = MAKES.matcher(new String(line, 0, many, StandardCharsets.UTF_8));
                if (made.find()) {
                    makes.add(plain(made.group(1)));
                }
            }
            return new Copy(file, bytes, false, List.copyOf(makes), List.copyOf(drops), named,
                    engine == Engine.POSTGRES ? mysql && !postgres : postgres && !mysql, all);
        }
    }

    /** A name as somebody says it: without its quotes, nor the schema everything is in. */
    private static String plain(String name) {
        String its = name.replace("\"", "").replace("`", "");
        return its.startsWith("public.") ? its.substring(7) : its;
    }

    // Into it

    /** Counts what is read of a file, so that how far it is can be told whatever it is packed in. */
    private static final class Counted extends FilterInputStream {
        private long read;

        Counted(InputStream in) {
            super(in);
        }

        @Override
        public int read() throws IOException {
            int its = super.read();
            read += its < 0 ? 0 : 1;
            return its;
        }

        @Override
        public int read(byte[] into, int from, int many) throws IOException {
            int its = super.read(into, from, many);
            read += Math.max(0, its);
            return its;
        }
    }

    /** What the other end says, read as it comes: it would wait for somebody to read it otherwise. */
    private static final class Heard extends Thread {
        private final InputStream in;
        private final ByteArrayOutputStream all = new ByteArrayOutputStream();
        private volatile boolean over;

        Heard(InputStream in) {
            super("kubo-sql-heard");
            this.in = in;
            setDaemon(true);
            start();
        }

        @Override
        public void run() {
            byte[] chunk = new byte[8192];
            try {
                for (int read = in.read(chunk); read >= 0; read = in.read(chunk)) {
                    synchronized (all) {
                        all.write(chunk, 0, read);
                        if (all.size() > 1 << 20) {
                            byte[] last = all.toByteArray();
                            all.reset();
                            all.write(last, last.length - (1 << 16), 1 << 16);
                        }
                    }
                }
            } catch (IOException gone) {
                // It ended: what it said before is what counts.
            }
            over = true;
        }

        String said() {
            synchronized (all) {
                return all.toString(StandardCharsets.UTF_8);
            }
        }
    }

    /**
     * Sends a file and waits until all of it is done.
     *
     * @param sent gets how many bytes of the file are gone
     * @return how many bytes the file has
     * @throws IllegalStateException with what the server said when it refused
     */
    static long pour(Engine engine, Opens way, Path file, LongConsumer sent, BooleanSupplier cancelled) throws IOException {
        long bytes = Files.size(file);
        Copy copy = look(engine, file);
        if (copy.other()) {
            throw new IllegalStateException(engine == Engine.POSTGRES ? t("this copy is of a MySQL") : t("this copy is of a PostgreSQL"));
        }
        boolean postgres = engine == Engine.POSTGRES;
        // One that goes to another database half way cannot be one single change.
        boolean whole = postgres && !copy.archive() && !copy.named();
        Counted counted = new Counted(Files.newInputStream(file));
        try (InputStream in = unpacked(counted); Pipe pipe = way.open(copy.archive() ? Tool.RESTORE : Tool.LOAD)) {
            Heard heard = new Heard(pipe.in());
            OutputStream out = pipe.out();
            boolean cut = false;
            try {
                if (whole) {
                    out.write("begin;\n".getBytes(StandardCharsets.UTF_8));
                }
                byte[] chunk = new byte[CHUNK];
                for (int read = in.read(chunk); read >= 0; read = in.read(chunk)) {
                    if (cancelled.getAsBoolean()) {
                        throw new IllegalStateException(t("cancelled"));
                    }
                    if (heard.over || wrong(engine, copy, heard.said()) != null) {
                        cut = true;
                        break;
                    }
                    out.write(chunk, 0, read);
                    out.flush();
                    sent.accept(counted.read);
                }
                if (!cut && !copy.archive()) {
                    out.write((postgres ? "\n;\n" + (whole ? "commit;\n" : "") + "\\echo " + DONE + "\n" : "\n;\nselect '" + DONE + "';\n")
                            .getBytes(StandardCharsets.UTF_8));
                }
                out.flush();
                if (copy.archive()) {
                    out.close();
                }
            } catch (IOException gone) {
                // It refused something and left: it says what.
                cut = true;
            }
            while (!heard.over && !heard.said().contains(copy.archive() ? SqlCommands.ENDED : DONE)
                    && !(cut && wrong(engine, copy, heard.said()) != null)) {
                if (cancelled.getAsBoolean()) {
                    throw new IllegalStateException(t("cancelled"));
                }
                try {
                    Thread.sleep(40);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(t("cancelled"), stopped);
                }
            }
            String said = heard.said();
            String wrong = wrong(engine, copy, said);
            boolean done = copy.archive() ? said.contains(SqlCommands.ENDED + "0") : said.contains(DONE);
            if (wrong != null || !done) {
                throw new IllegalStateException(wrong != null ? wrong : said.isBlank() ? t("the line to the database was closed") : last(said));
            }
            return bytes;
        }
    }

    private static InputStream unpacked(InputStream file) throws IOException {
        InputStream in = new BufferedInputStream(file, CHUNK);
        in.mark(8);
        int first = in.read();
        int second = in.read();
        in.reset();
        return first == 0x1f && second == 0x8b ? new GZIPInputStream(in, CHUNK) : in;
    }

    /** What it refused, with the line of the file; null when it refused nothing. */
    private static String wrong(Engine engine, Copy copy, String said) {
        if (copy.archive()) {
            int at = said.indexOf("pg_restore: error: ");
            return at < 0 ? null : said.substring(at + 19).lines().findFirst().orElse("");
        }
        if (engine == Engine.POSTGRES) {
            Matcher its = Pattern.compile("(?m)^(?:psql:[^\\n:]*:(\\d+): )?(?:ERROR|FATAL|psql: error):\\s+(.*)$").matcher(said);
            return !its.find() ? null : its.group(1) == null ? its.group(2) : t("line {0}: {1}", its.group(1), its.group(2));
        }
        Matcher its = Pattern.compile("(?m)^(?:.*: )?ERROR \\d+(?: \\(\\w+\\))?(?: at line (\\d+))?: (.*)$").matcher(said);
        return !its.find() ? null : its.group(1) == null ? its.group(2) : t("line {0}: {1}", its.group(1), its.group(2));
    }

    private static String last(String said) {
        return said.strip().lines().filter(one -> !one.startsWith(SqlCommands.ENDED)).reduce((first, second) -> second).orElse(t("no answer"));
    }

    // Out of it

    /** Takes what is written until its end, and what was said beside it from there on. */
    static void save(Pipe from, OutputStream out, LongConsumer got, BooleanSupplier cancelled) throws IOException {
        byte[] mark = ("\n" + SqlCommands.SAID).getBytes(StandardCharsets.UTF_8);
        // The end is kept back: it is no part of the copy.
        byte[] kept = new byte[0];
        long all = 0;
        try (Pipe pipe = from) {
            InputStream in = pipe.in();
            byte[] chunk = new byte[CHUNK];
            for (int read = in.read(chunk); read >= 0; read = in.read(chunk)) {
                if (cancelled.getAsBoolean()) {
                    throw new IllegalStateException(t("cancelled"));
                }
                byte[] both = new byte[kept.length + read];
                System.arraycopy(kept, 0, both, 0, kept.length);
                System.arraycopy(chunk, 0, both, kept.length, read);
                int keep = Math.min(both.length, 8192);
                out.write(both, 0, both.length - keep);
                all += both.length - keep;
                kept = java.util.Arrays.copyOfRange(both, both.length - keep, both.length);
                got.accept(all);
            }
        }
        int at = found(kept, mark);
        String said = at < 0 ? "" : new String(kept, at + mark.length, kept.length - at - mark.length, StandardCharsets.UTF_8);
        if (!said.contains(SqlCommands.ENDED + "0")) {
            String why = said.lines().filter(one -> !one.startsWith(SqlCommands.ENDED)).filter(one -> !one.isBlank() && !one.contains("[Warning]"))
                    .findFirst().orElse("");
            throw new IllegalStateException(why.isEmpty() ? t("the copy did not get to its end") : why);
        }
        out.write(kept, 0, at);
        got.accept(all + at);
    }

    private static int found(byte[] in, byte[] what) {
        for (int i = in.length - what.length; i >= 0; i--) {
            boolean same = true;
            for (int j = 0; same && j < what.length; j++) {
                same = in[i + j] == what[j];
            }
            if (same) {
                return i;
            }
        }
        return -1;
    }

    /** Which of the tables a file makes are there already. */
    public static List<String> there(Copy copy, Scheme scheme) {
        List<String> all = new ArrayList<>(copy.tables());
        all.removeIf(one -> scheme.table(one) == null);
        return all;
    }
}
