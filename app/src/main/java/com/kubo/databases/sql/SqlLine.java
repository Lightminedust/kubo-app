package com.kubo.databases.sql;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.Pipe;
import com.kubo.databases.Db.Engine;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A line kept open to a PostgreSQL or a MySQL, through the client that came with it: the same session from one question to the next, so
 * that a change can be looked at before it is kept.
 *
 * <p>Both clients are asked for something no value can be taken for: psql puts marks no text holds between its fields, mysql writes XML.
 * After each statement comes a mark of its own, by which the end of the answer is known.
 */
public final class SqlLine implements AutoCloseable {

    /** Between two fields, between two rows, for no value, and before the rows. */
    static final char FIELD = '\u001f';
    static final char ROW = '\u001e';
    static final char NULL = '\u001d';
    static final char TITLE = '\u0002';
    /** What ends a statement for mysql, so that one may hold as many semicolons as it likes. */
    static final String STOP = "//kubo//";
    /** How much of one answer is taken before it is too much for a screen. */
    private static final int MOST = 48 * 1024 * 1024;

    private static final Pattern PLACE = Pattern.compile("(?m)^LINE (\\d+): (.*)\\n( *)\\^");
    private static final Pattern REFUSED = Pattern.compile("(?m)^(?:psql:[^\\n]*?:\\d+: )?(ERROR|FATAL|PANIC|psql: error|psql):\\s+(.*)$");
    private static final Pattern MORE = Pattern.compile("(?m)^(DETAIL|HINT):\\s+(.*)$");
    private static final Pattern NOTE = Pattern.compile("(?m)^(?:psql:[^\\n]*?:\\d+: )?(NOTICE|WARNING|INFO):\\s+(.*)$");
    private static final Pattern MY_REFUSED = Pattern.compile("(?m)^(?:.*: )?ERROR (\\d+)(?: \\(\\w+\\))?(?: at line \\d+)?: (.*(?:\\n(?!ERROR|<).+)*)");
    private static final Pattern NEAR = Pattern.compile("near '(.*)' at line (\\d+)", Pattern.DOTALL);
    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-sql-clock");
        thread.setDaemon(true);
        return thread;
    });

    private final Engine engine;
    private final Pipe pipe;
    private final InputStream in;
    private final OutputStream out;
    private final String mark = "kubo-" + UUID.randomUUID().toString().substring(0, 13);
    private final byte[] chunk = new byte[32 * 1024];
    private int asked;
    private volatile boolean late;
    private volatile boolean busy;
    private volatile boolean held;

    public SqlLine(Engine engine, Pipe pipe) {
        this.engine = engine;
        this.pipe = pipe;
        this.in = pipe.in();
        this.out = pipe.out();
    }

    public boolean open() {
        return !late && pipe.open();
    }

    /** Something waits on it to be kept or taken back: it is not to be closed for another one. */
    void hold(boolean now) {
        held = now;
    }

    /** Whether it has to stay: it is being answered, or something waits on it. */
    boolean kept() {
        return busy || held;
    }

    @Override
    public void close() {
        pipe.close();
    }

    /** One statement, without what ends it. What the database refuses is an answer like another. */
    public SqlAnswer ask(String statement, Duration within) throws IOException {
        List<List<String>> rows = new ArrayList<>();
        return ask(statement, within, MOST, rows::add).rows(rows, false);
    }

    /** The same, each row told as it comes, however many there are. */
    public SqlAnswer ask(String statement, Duration within, Consumer<List<String>> row) throws IOException {
        return ask(statement, within, Long.MAX_VALUE, row);
    }

    /**
     * @param most how many bytes of answer are taken
     * @throws IOException when the line is gone, or nothing whole came back in time: nothing more can be asked on it
     */
    private synchronized SqlAnswer ask(String statement, Duration within, long most, Consumer<List<String>> row) throws IOException {
        long from = System.nanoTime();
        busy = true;
        ScheduledFuture<?> patience = CLOCK.schedule(() -> {
            late = true;
            pipe.close();
        }, within.toMillis(), TimeUnit.MILLISECONDS);
        try {
            String end = mark + "-" + ++asked;
            out.write(sent(statement, end).getBytes(StandardCharsets.UTF_8));
            out.flush();
            Reading reading = engine == Engine.POSTGRES ? new Marks(end, row) : new Xml(end, row);
            long taken = 0;
            while (!reading.done()) {
                int read = in.read(chunk);
                if (read < 0) {
                    throw new EOFException(reading.left().isBlank() ? t("the line to the database was closed") : refused(reading.left()));
                }
                taken += read;
                if (taken > most) {
                    throw new IOException(t("too much for one answer"));
                }
                reading.take(chunk, read);
            }
            return reading.answer(statement, Duration.ofNanos(System.nanoTime() - from));
        } catch (IOException broken) {
            pipe.close();
            throw late ? new IOException(t("no complete answer within {0} s", within.toSeconds()), broken) : broken;
        } finally {
            busy = false;
            patience.cancel(false);
        }
    }

    private String sent(String statement, String end) {
        if (engine == Engine.POSTGRES) {
            return statement + "\n;\n\\echo '" + end + "' :ERROR :ROW_COUNT\n";
        }
        return statement + "\n" + STOP + "\nselect '" + end + "' as kubo, row_count() as n" + STOP + "\n";
    }

    /** What the client said before it left. */
    private String refused(String said) {
        String wrong = engine == Engine.POSTGRES ? wrong(said) : myWrong(said);
        return wrong.isEmpty() ? said.strip().lines().reduce((first, second) -> second).orElse("").strip() : wrong;
    }

    // Reading what comes back

    /** An answer that comes in pieces. */
    private abstract static class Reading {
        protected final String end;
        protected final Consumer<List<String>> row;
        private byte[] held = new byte[8 * 1024];
        private int many;
        protected List<String> names = List.of();
        protected long given;
        protected long touched = -1;

        Reading(String end, Consumer<List<String>> row) {
            this.end = end;
            this.row = row;
        }

        final void take(byte[] some, int read) {
            for (int i = 0; i < read; i++) {
                if (many == held.length) {
                    held = Arrays.copyOf(held, held.length * 2);
                }
                held[many++] = some[i];
                read(some[i]);
            }
        }

        /** Told each byte once it is held. */
        abstract void read(byte one);

        abstract boolean done();

        abstract SqlAnswer answer(String statement, Duration took);

        final String left() {
            return new String(held, 0, many, StandardCharsets.UTF_8);
        }

        final void drop() {
            many = 0;
            if (held.length > 1024 * 1024) {
                held = new byte[8 * 1024];
            }
        }

        /** Whether these stand among the last bytes that are held. */
        protected final boolean ends(byte[] with, int among) {
            for (int from = Math.max(0, many - among); from <= many - with.length; from++) {
                int same = 0;
                while (same < with.length && held[from + same] == with[same]) {
                    same++;
                }
                if (same == with.length) {
                    return true;
                }
            }
            return false;
        }
    }

    /** What psql writes: the words it has beside the rows, then a title, then the rows, then the mark. */
    private static final class Marks extends Reading {
        private String before = "";
        private boolean titled;
        private boolean named;
        private boolean over;
        private String last = "";
        private final byte[] mark;

        Marks(String end, Consumer<List<String>> row) {
            super(end, row);
            mark = (end + " ").getBytes(StandardCharsets.US_ASCII);
        }

        @Override
        void read(byte one) {
            if (one == TITLE && !titled) {
                before = left().substring(0, left().length() - 1);
                titled = true;
                drop();
            } else if (one == ROW && titled) {
                String text = left();
                drop();
                record(text.substring(0, text.length() - 1));
            } else if (one == '\n' && ends(mark, mark.length + 40)) {
                String text = left();
                int at = text.lastIndexOf(end + " ");
                if (at >= 0) {
                    over = true;
                    last = text.substring(at + end.length()).strip();
                    String rest = text.substring(0, at);
                    drop();
                    if (titled && last.startsWith("true")) {
                        // It stumbled on its way: the rows that came before are not all of them.
                        before = rest;
                    } else if (titled) {
                        // The last row ends with a line of its own; what follows it was said after it.
                        record(rest.endsWith("\n") ? rest.substring(0, rest.length() - 1) : rest);
                    } else {
                        before = rest;
                    }
                }
            }
        }

        private void record(String text) {
            if (text.isEmpty() && !named) {
                return;
            }
            List<String> fields = new ArrayList<>();
            int from = 0;
            for (int at = text.indexOf(FIELD); at >= 0; at = text.indexOf(FIELD, from)) {
                fields.add(value(text.substring(from, at)));
                from = at + 1;
            }
            fields.add(value(text.substring(from)));
            if (!named) {
                named = true;
                names = fields;
            } else {
                given++;
                row.accept(fields);
            }
        }

        private static String value(String text) {
            return text.length() == 1 && text.charAt(0) == NULL ? null : text;
        }

        @Override
        boolean done() {
            return over;
        }

        @Override
        SqlAnswer answer(String statement, Duration took) {
            String[] said = last.split("\\s+");
            boolean failed = said.length > 0 && said[0].equals("true");
            String wrong = wrong(before);
            if (failed && wrong.isEmpty()) {
                wrong = t("refused");
            }
            Matcher place = PLACE.matcher(before);
            int line = 0;
            int column = 0;
            if (!wrong.isEmpty() && place.find()) {
                line = Integer.parseInt(place.group(1));
                column = place.group(3).length() - ("LINE " + place.group(1) + ": ").length() + 1;
                // A long line is shown from its middle.
                String shown = place.group(2);
                if (shown.startsWith("...")) {
                    String[] lines = statement.split("\n", -1);
                    int at = line <= lines.length ? lines[line - 1].indexOf(shown.substring(3, Math.min(shown.length(), 30))) : -1;
                    column = at < 0 ? 0 : column + at - 3;
                }
            }
            long many = said.length > 1 && said[1].matches("\\d+") ? Long.parseLong(said[1]) : -1;
            List<String> notes = new ArrayList<>();
            Matcher note = NOTE.matcher(before);
            while (note.find()) {
                notes.add(note.group(2).strip());
            }
            return new SqlAnswer(names, List.of(), many, wrong, line, Math.max(0, column), notes, took, false);
        }
    }

    static String wrong(String said) {
        Matcher refused = REFUSED.matcher(said);
        if (!refused.find()) {
            return "";
        }
        StringBuilder all = new StringBuilder(refused.group(2).strip());
        Matcher more = MORE.matcher(said);
        while (more.find()) {
            all.append(". ").append(more.group(2).strip().replaceAll("\\.$", ""));
        }
        return all.toString();
    }

    static String myWrong(String said) {
        Matcher refused = MY_REFUSED.matcher(said);
        return refused.find() ? refused.group(2).strip() : "";
    }

    /** What mysql writes: one set of rows as XML, then the one of the mark. */
    private static final class Xml extends Reading {
        private static final byte[] ROW_END = "</row>".getBytes(StandardCharsets.US_ASCII);
        private static final byte[] SET_END = "</resultset>".getBytes(StandardCharsets.US_ASCII);
        private static final Pattern FIELD = Pattern.compile("<field name=\"([^\"]*)\"(?: xsi:nil=\"true\" />|>(.*?)</field>)", Pattern.DOTALL);
        private static final String HEAD = "<?xml version=\"1.0\"?>";
        private final StringBuilder beside = new StringBuilder();
        /** Whether a set of rows has begun. */
        private boolean inside;
        private boolean marked;
        private boolean over;

        Xml(String end, Consumer<List<String>> row) {
            super(end, row);
        }

        @Override
        void read(byte one) {
            if (one != '>') {
                return;
            }
            if (ends(ROW_END, ROW_END.length)) {
                String text = left();
                inside |= text.contains(HEAD);
                // MariaDB says the statement it refuses again: what looks like a row in it is none.
                if (inside) {
                    row(text);
                    drop();
                }
            } else if (ends(SET_END, SET_END.length)) {
                String text = left();
                if (inside || text.contains(HEAD)) {
                    beside(text);
                    drop();
                    inside = false;
                    over = marked;
                }
            }
        }

        /** What stands before the rows was said by the client. */
        private void beside(String text) {
            int head = text.lastIndexOf(HEAD);
            beside.append(text, 0, Math.max(0, head < 0 ? text.indexOf('<') : head));
        }

        private void row(String text) {
            int at = text.lastIndexOf("<row>");
            beside(text);
            List<String> its = new ArrayList<>();
            List<String> fields = new ArrayList<>();
            Matcher field = FIELD.matcher(text).region(Math.max(0, at), text.length());
            while (field.find()) {
                its.add(plain(field.group(1)));
                fields.add(field.group(2) == null ? null : plain(field.group(2)));
            }
            if (its.size() == 2 && its.get(0).equals("kubo") && end.equals(fields.get(0))) {
                marked = true;
                touched = fields.get(1) == null ? -1 : Long.parseLong(fields.get(1));
                return;
            }
            names = its;
            given++;
            row.accept(fields);
        }

        private static String plain(String text) {
            return text.indexOf('&') < 0 ? text : text.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&amp;", "&");
        }

        @Override
        boolean done() {
            return over;
        }

        @Override
        SqlAnswer answer(String statement, Duration took) {
            String wrong = myWrong(beside.toString());
            int line = 0;
            int column = 0;
            Matcher near = NEAR.matcher(wrong);
            if (near.find()) {
                line = Integer.parseInt(near.group(2));
                String[] lines = statement.split("\n", -1);
                String first = near.group(1).lines().findFirst().orElse("");
                int at = line >= 1 && line <= lines.length && !first.isEmpty() ? lines[line - 1].indexOf(first) : -1;
                column = at < 0 ? 0 : at + 1;
            }
            return new SqlAnswer(names, List.of(), touched >= 0 ? touched : given > 0 ? given : touched, wrong, line, column, List.of(), took, false);
        }
    }

    /** Whether this is what a client says when nobody lets it in. */
    public static boolean locked(String said) {
        String low = said == null ? "" : said.toLowerCase(Locale.ROOT);
        return low.contains("password authentication failed") || low.contains("no password supplied") || low.contains("access denied for user");
    }
}
