package com.kubo.here.sh;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Where the streams of a command go: what it reads, what it says, what it complains about, and the others it opened. */
public final class Io {

    /** One stream. Both ends are there for a file opened to be read and written. */
    public record End(InputStream in, OutputStream out) {
    }

    private static final int MOST = 10;
    private final End[] ends = new End[MOST];

    public Io(InputStream in, OutputStream out, OutputStream err) {
        ends[0] = new End(in, null);
        ends[1] = new End(null, out);
        ends[2] = new End(null, err);
    }

    private Io(End[] from) {
        System.arraycopy(from, 0, ends, 0, MOST);
    }

    Io copy() {
        return new Io(ends);
    }

    /** The same with one stream elsewhere; null closes it. */
    Io with(int fd, End end) {
        Io other = copy();
        if (fd < MOST) {
            other.ends[fd] = end;
        }
        return other;
    }

    End end(int fd) {
        return fd < 0 || fd >= MOST ? null : ends[fd];
    }

    /** What it reads; nothing when that is closed. */
    public InputStream in() {
        return ends[0] == null || ends[0].in() == null ? InputStream.nullInputStream() : ends[0].in();
    }

    public OutputStream out() {
        return ends[1] == null || ends[1].out() == null ? OutputStream.nullOutputStream() : ends[1].out();
    }

    public OutputStream err() {
        return ends[2] == null || ends[2].out() == null ? OutputStream.nullOutputStream() : ends[2].out();
    }

    /** True when nobody hears what it says. */
    public boolean deaf(int fd) {
        return ends[fd] == null || ends[fd].out() == null;
    }

    void flush() {
        for (int fd = 1; fd < MOST; fd++) {
            if (ends[fd] != null && ends[fd].out() != null) {
                try {
                    ends[fd].out().flush();
                } catch (IOException gone) {
                    // Nobody reads it any more.
                }
            }
        }
    }
}
