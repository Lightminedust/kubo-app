package com.kubo.databases.line;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.connection.ssh.Pipe;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class RedisLineTest {

    private static final Duration SOON = Duration.ofSeconds(5);

    private static final class Told implements Pipe {
        private final InputStream in;
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private boolean open = true;

        Told(InputStream in) {
            this.in = in;
        }

        static Told of(String answers) {
            return new Told(new ByteArrayInputStream(answers.getBytes(StandardCharsets.UTF_8)));
        }

        @Override
        public InputStream in() {
            return in;
        }

        @Override
        public OutputStream out() {
            return out;
        }

        @Override
        public boolean open() {
            return open;
        }

        @Override
        public void close() {
            open = false;
            try {
                in.close();
            } catch (IOException gone) {
                // It was to end.
            }
        }
    }

    @Test
    void whatIsAskedIsCountedInBytes() throws IOException {
        Told told = Told.of("+OK\r\n");
        assertEquals("OK", new RedisLine(told).ask(SOON, "SET", "café", "").text());
        assertEquals("*3\r\n$3\r\nSET\r\n$5\r\ncafé\r\n$0\r\n\r\n", told.out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void everyKindOfAnswerIsRead() throws IOException {
        RedisLine line = new RedisLine(Told.of(":42\r\n$-1\r\n*3\r\n$2\r\na\r\r\n:-7\r\n*1\r\n+in\r\n-ERR no such thing\r\n*-1\r\n"));
        assertEquals(42, line.ask(SOON, "DBSIZE").figure());
        assertTrue(line.ask(SOON, "GET", "nothing") instanceof Reply.Nothing);
        Reply.Many many = (Reply.Many) line.ask(SOON, "MANY");
        assertArrayEquals("a\r".getBytes(StandardCharsets.UTF_8), ((Reply.Bytes) many.all().get(0)).value());
        assertEquals(-7, many.all().get(1).figure());
        assertEquals("in", ((Reply.Many) many.all().get(2)).all().get(0).text());
        Reply refused = line.ask(SOON, "BAD");
        assertTrue(refused.refused());
        assertEquals("ERR no such thing", refused.text());
        assertTrue(line.ask(SOON, "BLPOP") instanceof Reply.Nothing);
    }

    @Test
    void severalAreAskedAtOnce() throws IOException {
        Told told = Told.of("+a\r\n+b\r\n");
        List<Reply> all = new RedisLine(told).ask(SOON, List.of(List.of("X".getBytes()), List.of("Y".getBytes())));
        assertEquals(List.of("a", "b"), all.stream().map(Reply::text).toList());
    }

    @Test
    void aLineThatIsCutIsOverAndSaysSo() {
        Told told = Told.of("$10\r\nhalf");
        RedisLine line = new RedisLine(told);
        assertThrows(IOException.class, () -> line.ask(SOON, "GET", "it"));
        assertTrue(!line.open());
    }

    @Test
    void whoNeverAnswersIsNotWaitedFor() throws IOException {
        PipedInputStream silent = new PipedInputStream(new PipedOutputStream());
        RedisLine line = new RedisLine(new Told(new InputStream() {
            private volatile boolean closed;

            @Override
            public int read() throws IOException {
                while (!closed) {
                    try {
                        Thread.sleep(10);
                    } catch (InterruptedException e) {
                        break;
                    }
                }
                throw new IOException("closed");
            }

            @Override
            public void close() throws IOException {
                closed = true;
                silent.close();
            }
        }));
        long from = System.nanoTime();
        assertThrows(IOException.class, () -> line.ask(Duration.ofMillis(300), "PING"));
        assertTrue(System.nanoTime() - from < 3_000_000_000L);
    }

    @Test
    void whatIsHeardGoesOnUntilItIsEnough() throws IOException {
        List<String> heard = new ArrayList<>();
        new RedisLine(Told.of("+one\r\n+two\r\n+three\r\n")).listen(reply -> {
            heard.add(reply.text());
            return heard.size() < 2;
        });
        assertEquals(List.of("one", "two"), heard);
    }
}
