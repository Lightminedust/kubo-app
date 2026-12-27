package com.kubo.databases.line;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.Pipe;
import com.kubo.databases.mongo.Bson;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * One line to a MongoDB, in its own language: what is asked goes as a document, never through a shell, and nothing has to be installed
 * next to it. Several questions sent together cost one trip.
 */
public final class MongoLine implements AutoCloseable {

    private static final int MESSAGE = 2013;
    private static final int MOST = 64 * 1024 * 1024;
    /** What may wait to be read on the other side while more is sent. */
    private static final int TOGETHER = 40;
    private static final ScheduledExecutorService CLOCK = Executors.newSingleThreadScheduledExecutor(runnable -> {
        Thread thread = new Thread(runnable, "kubo-mongo-clock");
        thread.setDaemon(true);
        return thread;
    });

    private final Pipe pipe;
    private final InputStream in;
    private final OutputStream out;
    private int turn;
    private volatile boolean late;

    public MongoLine(Pipe pipe) {
        this.pipe = pipe;
        in = new BufferedInputStream(pipe.in(), 64 * 1024);
        out = new BufferedOutputStream(pipe.out(), 32 * 1024);
    }

    public boolean open() {
        return !late && pipe.open();
    }

    @Override
    public void close() {
        pipe.close();
    }

    /** @param command its first name is what is asked; it says in which database with {@code $db} */
    public Map<String, Object> ask(Duration within, Map<String, Object> command) throws IOException {
        return ask(within, List.of(command)).get(0);
    }

    public synchronized List<Map<String, Object>> ask(Duration within, List<Map<String, Object>> commands) throws IOException {
        ScheduledFuture<?> patience = CLOCK.schedule(() -> {
            late = true;
            pipe.close();
        }, within.toMillis(), TimeUnit.MILLISECONDS);
        try {
            List<Map<String, Object>> answers = new ArrayList<>(commands.size());
            for (int from = 0; from < commands.size(); from += TOGETHER) {
                List<Map<String, Object>> some = commands.subList(from, Math.min(commands.size(), from + TOGETHER));
                for (Map<String, Object> command : some) {
                    write(Bson.write(command));
                }
                out.flush();
                for (int i = 0; i < some.size(); i++) {
                    answers.add(read(turn - some.size() + i + 1));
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

    private void write(byte[] body) throws IOException {
        ByteBuffer head = ByteBuffer.allocate(21).order(ByteOrder.LITTLE_ENDIAN);
        head.putInt(21 + body.length).putInt(++turn).putInt(0).putInt(MESSAGE).putInt(0).put((byte) 0);
        out.write(head.array());
        out.write(body);
    }

    /** @param to the one it has to answer: some programs only send back what they are told */
    private Map<String, Object> read(int to) throws IOException {
        ByteBuffer head = ByteBuffer.wrap(whole(16)).order(ByteOrder.LITTLE_ENDIAN);
        int size = head.getInt();
        head.getInt();
        boolean its0 = head.getInt() == to;
        int kind = head.getInt();
        if (!its0 || kind != MESSAGE || size < 26 || size > MOST) {
            throw new IOException(t("not a MongoDB on the other end"));
        }
        byte[] rest = whole(size - 16);
        // Its flags, then the kind of the first part: the answer itself.
        if (rest[4] != 0) {
            throw new IOException(t("not a MongoDB on the other end"));
        }
        int its = ByteBuffer.wrap(rest, 5, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
        return Bson.read(rest, 5, Math.min(its, rest.length - 5));
    }

    private byte[] whole(int size) throws IOException {
        byte[] its = in.readNBytes(size);
        if (its.length < size) {
            throw new EOFException(t("the line to the database was closed"));
        }
        return its;
    }
}
