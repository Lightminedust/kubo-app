package com.kubo.here.sh;

import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

/** A script under way with all that it started: it can be stopped as a whole. */
public final class Run {

    /** Thrown where a script is when it is told to stop. */
    public static final class Stopped extends RuntimeException {
        Stopped() {
            super("stopped", null, false, false);
        }
    }

    private static final AtomicInteger COUNT = new AtomicInteger();
    private static final ExecutorService THREADS = Executors.newCachedThreadPool(work -> {
        Thread thread = new Thread(null, work, "kubo-here-" + COUNT.incrementAndGet(), 4L << 20);
        thread.setDaemon(true);
        return thread;
    });

    private Run outer;
    private final Set<Run> inner = new HashSet<>();
    private final Set<Thread> threads = new HashSet<>();
    private final Set<Process> programs = new HashSet<>();
    private volatile boolean stopped;

    public Run() {
    }

    /** A part of it that can be stopped alone. */
    public Run part() {
        Run part = new Run();
        synchronized (this) {
            part.outer = this;
            part.stopped = stopped;
            inner.add(part);
        }
        return part;
    }

    /** It goes on by itself, whatever becomes of what started it. */
    void loose() {
        Run from = outer;
        if (from != null) {
            synchronized (from) {
                from.inner.remove(this);
            }
            outer = null;
        }
    }

    /** Nothing of it is left to stop. */
    public void over() {
        loose();
    }

    public boolean stopped() {
        return stopped;
    }

    void check() {
        if (stopped) {
            throw new Stopped();
        }
    }

    public void stop() {
        Set<Run> parts;
        Set<Process> killed;
        synchronized (this) {
            stopped = true;
            threads.forEach(Thread::interrupt);
            parts = Set.copyOf(inner);
            killed = Set.copyOf(programs);
        }
        killed.forEach(Run::kill);
        parts.forEach(Run::stop);
    }

    /** Ends a program and all it started. */
    public static void kill(Process program) {
        program.descendants().forEach(ProcessHandle::destroyForcibly);
        program.destroyForcibly();
    }

    /** Something done beside, which is stopped with the rest. */
    public <T> Future<T> beside(Callable<T> work) {
        return THREADS.submit(() -> in(work));
    }

    /** Something done here, which is stopped with the rest. */
    public <T> T in(Callable<T> work) throws Exception {
        Thread here = Thread.currentThread();
        boolean first;
        synchronized (this) {
            check();
            first = threads.add(here);
        }
        try {
            return work.call();
        } finally {
            if (first) {
                synchronized (this) {
                    threads.remove(here);
                    if (stopped) {
                        // What was meant for this script is not for the next thing this thread does.
                        Thread.interrupted();
                    }
                }
            }
        }
    }

    public void add(Process program) {
        boolean late;
        synchronized (this) {
            programs.add(program);
            late = stopped;
        }
        if (late) {
            kill(program);
        }
    }

    public void remove(Process program) {
        synchronized (this) {
            programs.remove(program);
        }
    }
}
