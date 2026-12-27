package com.kubo.logs;

import com.kubo.logs.SessionHistory.Command;
import com.kubo.logs.SessionHistory.Listed;
import com.kubo.logs.SessionHistory.Session;
import com.kubo.vault.Vault;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Everything the sessions of one server hold, by the day: what was done on it, whole, and how much was only read. It is read once
 * from the sealed files, away from the window, then kept as long as Kubo runs.
 */
public final class LogBook {

    /**
     * What is kept of one session.
     *
     * @param end   when its last command came back
     * @param reads how many commands only read
     * @param acts  what was done, and everything a person typed, in the order it ran
     */
    public record Digest(Path path, String target, Instant start, Instant end, int commands, int reads, int failed, List<Command> acts) {

        public Digest {
            acts = List.copyOf(acts);
        }

        /** The day it began, here. */
        public LocalDate day() {
            return LogBook.day(start);
        }

        public static Digest of(Session session) {
            List<Command> acts = new ArrayList<>();
            int failed = 0;
            for (Command command : session.commands()) {
                if (Story.tells(command)) {
                    acts.add(command);
                    failed += Story.failed(command) ? 1 : 0;
                }
            }
            Command last = session.commands().isEmpty() ? null : session.commands().getLast();
            return new Digest(session.path(), session.target(), session.startedAt(), last == null ? session.startedAt()
                    : last.at().plusMillis(last.durationMs()), session.commands().size(), session.commands().size() - acts.size(), failed, acts);
        }
    }

    /** A sealed file that has not changed is not read twice: its size is what grows. */
    private record Kept(long size, Digest digest) {
    }

    private static final Map<Path, Kept> KEPT = new ConcurrentHashMap<>();

    private final Vault vault;
    private final Map<Path, Digest> digests = new LinkedHashMap<>();
    private final Map<Path, Session> given = new LinkedHashMap<>();
    private List<Listed> listed = List.of();

    public LogBook(Vault vault) {
        this.vault = vault;
    }

    /** One made of these sessions instead of sealed files, for the previews and the tests. */
    public static LogBook of(List<Session> sessions) {
        LogBook book = new LogBook(null);
        sessions.stream().sorted(java.util.Comparator.comparing(Session::startedAt).reversed())
                .forEach(one -> book.given.put(one.path(), one));
        return book;
    }

    public static LocalDate day(Instant at) {
        return LocalDate.ofInstant(at, ZoneId.systemDefault());
    }

    public Vault vault() {
        return vault;
    }

    /** Which sessions there are, newest first: quick, only their first line is read. */
    public void list() throws IOException {
        List<Listed> found = vault == null ? given.values().stream().map(one -> new Listed(one.path(), one.target(), one.startedAt())).toList()
                : SessionHistory.list(vault);
        synchronized (this) {
            listed = found;
            Set<Path> there = new HashSet<>();
            found.forEach(one -> there.add(one.path()));
            digests.keySet().retainAll(there);
        }
    }

    /**
     * Reads what is not read yet, newest first.
     *
     * @param more     called now and then with how many are read, on this thread
     * @param unwanted asked between two files
     */
    public void read(java.util.function.IntConsumer more, BooleanSupplier unwanted) {
        int done = 0;
        for (Listed one : listed()) {
            if (unwanted.getAsBoolean()) {
                return;
            }
            Session its = given.get(one.path());
            if (its != null) {
                put(Digest.of(its));
                continue;
            }
            try {
                long size = Files.size(one.path());
                Kept kept = KEPT.get(one.path());
                Digest digest = kept != null && kept.size() == size ? kept.digest() : Digest.of(SessionHistory.read(one.path(), vault));
                KEPT.put(one.path(), new Kept(size, digest));
                put(digest);
            } catch (IOException | RuntimeException unreadable) {
                // Broken beyond its first line: it is listed, with nothing in it.
                put(new Digest(one.path(), one.target(), one.startedAt(), one.startedAt(), 0, 0, 0, List.of()));
            }
            if (++done % 12 == 0) {
                more.accept(done);
            }
        }
        more.accept(done);
    }

    /** One session whole. */
    public Session session(Path path) throws IOException {
        Session its = given.get(path);
        return its != null ? its : SessionHistory.read(path, vault);
    }

    public synchronized void put(Digest digest) {
        digests.put(digest.path(), digest);
    }

    public synchronized List<Listed> listed() {
        return listed;
    }

    /** What is known of a session, or null while it is not read. */
    public synchronized Digest digest(Path path) {
        return digests.get(path);
    }

    /** Every session read so far, newest first. */
    public synchronized List<Digest> digests() {
        List<Digest> all = new ArrayList<>(digests.values());
        all.sort(java.util.Comparator.comparing(Digest::start).reversed());
        return all;
    }

    /** How much room the sessions take on this computer. */
    public long bytes(java.util.Collection<Path> paths) {
        long sum = 0;
        for (Path path : paths) {
            try {
                sum += Files.size(path);
            } catch (IOException gone) {
                // It takes none any more.
            }
        }
        return sum;
    }

    /** The sessions that began before this moment. */
    public List<Path> before(Instant moment) {
        return listed().stream().filter(one -> one.startedAt().isBefore(moment)).map(Listed::path).toList();
    }

    /** Deletes these sessions for good. Gives back how many are gone. */
    public int delete(List<Path> paths) throws IOException {
        int gone = 0;
        for (Path path : paths) {
            if (Files.deleteIfExists(path)) {
                gone++;
            }
            KEPT.remove(path);
            synchronized (this) {
                digests.remove(path);
            }
        }
        list();
        return gone;
    }
}
