package com.kubo.here.tool;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/** Reads a stream line by line, as bytes: it takes from it no more than it was given. */
final class Lines {

    private final InputStream in;
    private final char end;
    private byte[] held = new byte[16 * 1024];
    private int from;
    private int to;
    private boolean over;
    private boolean ended;

    Lines(InputStream in, char end) {
        this.in = in;
        this.end = end;
    }

    /** The next line without what ends it, or null when there is none. */
    String next() throws IOException {
        int look = from;
        while (true) {
            for (int i = look; i < to; i++) {
                if (held[i] == (byte) end) {
                    String line = new String(held, from, i - from, StandardCharsets.ISO_8859_1);
                    from = i + 1;
                    ended = true;
                    return line;
                }
            }
            look = to;
            if (over) {
                if (from == to) {
                    return null;
                }
                String line = new String(held, from, to - from, StandardCharsets.ISO_8859_1);
                from = to;
                ended = false;
                return line;
            }
            if (to == held.length) {
                int many = to - from;
                byte[] into = from > held.length / 2 ? held : new byte[Math.multiplyExact(held.length, 2)];
                System.arraycopy(held, from, into, 0, many);
                look -= from;
                held = into;
                from = 0;
                to = many;
            }
            int read = in.read(held, to, held.length - to);
            if (read < 0) {
                over = true;
            } else {
                to += read;
            }
        }
    }

    /** False for a last line that nothing ends. */
    boolean ended() {
        return ended;
    }
}
