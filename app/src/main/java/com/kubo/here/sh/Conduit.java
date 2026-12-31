package com.kubo.here.sh;

import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/** What goes from one command to the next. Who writes waits for who reads, and is told when nobody does any more. */
public final class Conduit {

    /** Whoever read has left: what is said further is for nobody, and whoever says it ends there. */
    static final class Left extends IOException {
        Left() {
            super("Broken pipe");
        }
    }

    private final byte[] ring = new byte[64 * 1024];
    private int from;
    private int held;
    private boolean ended;
    private boolean left;
    private final ReentrantLock lock = new ReentrantLock();
    private final Condition moved = lock.newCondition();

    private final InputStream in = new InputStream() {
        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xff;
        }

        @Override
        public int read(byte[] into, int at, int most) throws IOException {
            if (most == 0) {
                return 0;
            }
            take();
            try {
                while (held == 0) {
                    if (ended) {
                        return -1;
                    }
                    await();
                }
                int run = Math.min(Math.min(most, held), ring.length - from);
                System.arraycopy(ring, from, into, at, run);
                from = (from + run) % ring.length;
                held -= run;
                moved.signalAll();
                return run;
            } finally {
                lock.unlock();
            }
        }

        @Override
        public int available() throws IOException {
            take();
            try {
                return held;
            } finally {
                lock.unlock();
            }
        }

        @Override
        public void close() {
            lock.lock();
            left = true;
            moved.signalAll();
            lock.unlock();
        }
    };

    private final OutputStream out = new OutputStream() {
        @Override
        public void write(int one) throws IOException {
            write(new byte[]{(byte) one}, 0, 1);
        }

        @Override
        public void write(byte[] what, int at, int many) throws IOException {
            take();
            try {
                while (many > 0) {
                    while (held == ring.length && !left) {
                        await();
                    }
                    if (left) {
                        throw new Left();
                    }
                    int to = (from + held) % ring.length;
                    int run = Math.min(Math.min(many, ring.length - held), ring.length - to);
                    System.arraycopy(what, at, ring, to, run);
                    held += run;
                    at += run;
                    many -= run;
                    moved.signalAll();
                }
            } finally {
                lock.unlock();
            }
        }

        @Override
        public void close() {
            lock.lock();
            ended = true;
            moved.signalAll();
            lock.unlock();
        }
    };

    public InputStream in() {
        return in;
    }

    public OutputStream out() {
        return out;
    }

    private void take() throws IOException {
        try {
            lock.lockInterruptibly();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }

    private void await() throws IOException {
        try {
            moved.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException();
        }
    }
}
