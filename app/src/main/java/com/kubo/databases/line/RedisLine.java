package com.kubo.databases.line;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.Pipe;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;

/**
 * One line to a Redis, in its own language. Whatever is asked goes as it is, never through a shell, and what comes back keeps its shape:
 * a value with line breaks, or one that is no text at all, is not cut in pieces.
 *
 * <p>Several questions sent together cost one trip. A line that got no answer in time is closed: what would come later is of another
 * question.
 */
public final class RedisLine implements AutoCloseable {

    /** More than Redis keeps in one value. */
    private static final int MOST = 512 * 1024 * 1024;
    private static final int DEEP = 64;
    private static final byte[] END = {'\r', '\n'};
    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-database-clock");
        thread.setDaemon(true);
        return thread;
    });

    private final Pipe pipe;
    private final InputStream in;
    private final OutputStream out;
    private volatile boolean late;

    public RedisLine(Pipe pipe) {
        this.pipe = pipe;
        this.in = new BufferedInputStream(pipe.in(), 32 * 1024);
        this.out = new BufferedOutputStream(pipe.out(), 16 * 1024);
    }

    public boolean open() {
        return !late && pipe.open();
    }

    @Override
    public void close() {
        pipe.close();
    }

    public Reply ask(Duration within, String... words) throws IOException {
        List<byte[]> asked = new ArrayList<>(words.length);
        for (String word : words) {
            asked.add(word.getBytes(StandardCharsets.UTF_8));
        }
        return ask(within, List.of(asked)).get(0);
    }

    /** Several questions in one trip, each a list of words. One that is refused does not stop the others. */
    public synchronized List<Reply> ask(Duration within, List<List<byte[]>> questions) throws IOException {
        ScheduledFuture<?> patience = CLOCK.schedule(() -> {
            late = true;
            pipe.close();
        }, within.toMillis(), TimeUnit.MILLISECONDS);
        try {
            List<Reply> answers = new ArrayList<>(questions.size());
            // Not all at once: what is not read yet on one side must not stop what is written on the other.
            for (int from = 0; from < questions.size(); from += 2_000) {
                List<List<byte[]>> some = questions.subList(from, Math.min(questions.size(), from + 2_000));
                for (List<byte[]> question : some) {
                    write(question);
                }
                out.flush();
                for (int i = 0; i < some.size(); i++) {
                    answers.add(read(in, 0));
                }
            }
            return answers;
        } catch (IOException broken) {
            pipe.close();
            throw late ? new IOException(t("no complete answer within {0} s", within.toSeconds()), broken) : broken;
        } finally {
            patience.cancel(false);
        }
    }

    /**
     * What comes without being asked for, as after {@code MONITOR} and {@code SUBSCRIBE}, until the line is closed or somebody has had enough.
     *
     * @param more told each of them, and says whether to go on
     */
    public synchronized void listen(Predicate<Reply> more) throws IOException {
        while (more.test(read(in, 0))) {
            Thread.onSpinWait();
        }
    }

    private void write(List<byte[]> words) throws IOException {
        out.write('*');
        out.write(String.valueOf(words.size()).getBytes(StandardCharsets.US_ASCII));
        out.write(END);
        for (byte[] word : words) {
            out.write('$');
            out.write(String.valueOf(word.length).getBytes(StandardCharsets.US_ASCII));
            out.write(END);
            out.write(word);
            out.write(END);
        }
    }

    static Reply read(InputStream in, int depth) throws IOException {
        int kind = in.read();
        if (kind < 0) {
            throw new EOFException(t("the line to the database was closed"));
        }
        String head = line(in);
        return switch (kind) {
            case '+' -> new Reply.Said(head);
            case '-' -> new Reply.Refused(head);
            case ':' -> new Reply.Figure(count(head));
            case '$' -> {
                long size = count(head);
                if (size < 0) {
                    yield Reply.NOTHING;
                }
                if (size > MOST) {
                    throw new IOException(t("not a Redis on the other end"));
                }
                byte[] value = in.readNBytes((int) size);
                if (value.length < size || in.read() != '\r' || in.read() != '\n') {
                    throw new EOFException(t("the line to the database was closed"));
                }
                yield new Reply.Bytes(value);
            }
            case '*' -> {
                long many = count(head);
                if (many < 0) {
                    yield Reply.NOTHING;
                }
                if (depth > DEEP) {
                    throw new IOException(t("not a Redis on the other end"));
                }
                List<Reply> all = new ArrayList<>((int) Math.min(many, 10_000));
                for (long i = 0; i < many; i++) {
                    all.add(read(in, depth + 1));
                }
                yield new Reply.Many(all);
            }
            default -> throw new IOException(t("not a Redis on the other end"));
        };
    }

    private static long count(String text) throws IOException {
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException e) {
            throw new IOException(t("not a Redis on the other end"), e);
        }
    }

    private static String line(InputStream in) throws IOException {
        ByteArrayOutputStream line = new ByteArrayOutputStream(32);
        while (true) {
            int one = in.read();
            if (one < 0) {
                throw new EOFException(t("the line to the database was closed"));
            }
            if (one == '\r') {
                in.read();
                return line.toString(StandardCharsets.UTF_8);
            }
            if (line.size() > 64 * 1024) {
                throw new IOException(t("not a Redis on the other end"));
            }
            line.write(one);
        }
    }
}
