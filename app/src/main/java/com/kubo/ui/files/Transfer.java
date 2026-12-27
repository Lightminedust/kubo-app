package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.LocalScan;
import com.kubo.files.UploadCommands.Conflict;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.scope.Format;

import java.nio.file.Path;

/**
 * One upload or download and how far it went. The worker thread updates the bytes and state; the UI thread reads
 * them to show progress, speed and time left.
 */
final class Transfer {

    enum State { READING, WAITING, SENDING, CONFLICT, DONE, FAILED, CANCELLED }

    /** Work done on the server rather than bytes carried: an archive made, extracted, or read through. */
    enum Job { PACK, UNPACK, TEST }

    final boolean download;
    // Upload: what is sent. Download: the local folder receiving it.
    final Path local;
    // Upload: the folder receiving it. Download: what is fetched.
    final RemoteEntry remote;
    String name;
    volatile State state = State.WAITING;
    volatile long sent;
    volatile boolean cancelled;
    LocalScan scan;
    long total = -1;
    // The total is a folder size measured beforehand, not the exact number of bytes that will travel.
    boolean estimated;
    Conflict conflict = Conflict.REFUSE;
    String message = "";
    // Done, with some entries left out or not read: said apart from a whole success.
    boolean partial;
    String destination;
    Path saved;
    double finishedAt = -1;
    /** True while it waits for the line it broke with: it starts again once that one is back. */
    boolean cut;
    /** How many times it started again by itself. */
    int again;
    /** When it was last asked for. */
    java.time.Instant started = java.time.Instant.now();
    /** For a copy from another server: that server's files, its name, and what is sent. */
    final com.kubo.files.FileBrowser from;
    final String fromName;
    final RemoteEntry source;
    /** True to take the original away once the copy is whole. */
    final boolean move;
    /** Told once a moved original is gone, so the other side reads its folder again. */
    Runnable moved = () -> { };
    /** For a send to another server: that server's files and name. Null when it lands on this server. */
    final com.kubo.files.FileBrowser to;
    final String toName;
    /** Told where a send to another server landed, so what shows that server reads its folder again. */
    java.util.function.Consumer<String> landed = destination -> { };
    /** The work this is, or null for an upload, a download or a copy. Its counts are entries, not bytes. */
    Job job;
    /** For a job, the entry it is at, as the server names it. */
    volatile String current = "";
    /** How it runs, when not as an upload, a download or a copy: a job, a file read out of an archive. */
    Runnable work;

    private long lastNanos;
    private long lastSent;
    private double speed;

    Transfer(boolean download, Path local, RemoteEntry remote, String name) {
        this.download = download;
        this.local = local;
        this.remote = remote;
        this.name = name;
        this.from = null;
        this.fromName = "";
        this.source = null;
        this.move = false;
        this.to = null;
        this.toName = "";
    }

    /** A copy, or a move, of an entry of another server into a folder of this one. */
    Transfer(com.kubo.files.FileBrowser from, String fromName, RemoteEntry source, RemoteEntry folder, boolean move) {
        this(from, fromName, source, folder, move, null, "");
    }

    /**
     * A copy, or a move, of an entry of one server into a folder of another.
     *
     * @param to     the server it lands on, null for this one
     * @param toName that server's name
     */
    Transfer(com.kubo.files.FileBrowser from, String fromName, RemoteEntry source, RemoteEntry folder, boolean move,
             com.kubo.files.FileBrowser to, String toName) {
        this.download = false;
        this.local = null;
        this.remote = folder;
        this.name = source.name();
        this.from = from;
        this.fromName = fromName;
        this.source = source;
        this.move = move;
        this.to = to;
        this.toName = toName == null ? "" : toName;
    }

    /** Work on the server, counted in entries; it lands in {@code folder}. */
    static Transfer job(Job job, String name, RemoteEntry folder) {
        Transfer transfer = new Transfer(false, null, folder, name);
        transfer.job = job;
        // Entries are counted as tar and zip name them, which can be a few more or less than expected.
        transfer.estimated = true;
        return transfer;
    }

    /** True for a send from this server to another one. */
    boolean outgoing() {
        return to != null;
    }

    /** True for a copy from another server. */
    boolean between() {
        return source != null;
    }

    boolean running() {
        return state == State.READING || state == State.WAITING || state == State.SENDING;
    }

    /**
     * The folder this lands in, for the user.
     */
    String where() {
        if (job != null) {
            return job == Job.TEST ? "" : t("into {0}", remote.path());
        }
        if (outgoing()) {
            return t("into {0} on {1}", remote.path(), toName);
        }
        if (between()) {
            return t("from {0} into {1}", fromName, remote.path());
        }
        return download ? t("to {0}", local) : t("into {0}", remote.path());
    }

    /**
     * Resets the counters when bytes start travelling.
     */
    void start(long nanos) {
        sent = 0;
        lastSent = 0;
        lastNanos = nanos;
        speed = 0;
        state = State.SENDING;
    }

    /** What is sent is measured again before it starts again: it may have changed since. */
    void forget() {
        scan = null;
        if (between()) {
            total = -1;
            estimated = false;
        }
    }

    /**
     * Updates the smoothed speed, at most four times a second so it does not jitter.
     */
    void measureSpeed(long nanos) {
        double seconds = (nanos - lastNanos) / 1e9;
        if (seconds >= 0.25 && lastNanos > 0) {
            double instant = (sent - lastSent) / seconds;
            speed = speed <= 0 ? instant : speed * 0.7 + instant * 0.3;
            lastSent = sent;
            lastNanos = nanos;
        }
    }

    double speed() {
        return speed;
    }

    /**
     * Sets a speed directly; for previews.
     */
    void setSpeed(double bytesPerSecond) {
        speed = bytesPerSecond;
    }

    /**
     * 0 to 1; an estimated total never reads as finished before the end.
     */
    double fraction() {
        return total > 0 ? Math.min(estimated ? 0.99 : 1, (double) sent / total) : 0;
    }

    String sizeText() {
        if (job != null) {
            if (state == State.SENDING) {
                return total > 0 ? Format.count(sent) + " / " + Format.count(total) : Format.count(sent);
            }
            return state == State.DONE && sent > 0 ? Format.count(sent) : total > 0 ? Format.count(total) : "";
        }
        String approx = estimated ? "~" : "";
        if (total < 0) {
            return state == State.SENDING ? Format.bytes(sent) : "";
        }
        return state == State.SENDING
                ? Format.bytes(sent) + " / " + approx + Format.bytes(total)
                : approx + Format.bytes(total);
    }

    String statusText() {
        if (job != null) {
            return switch (state) {
                case READING -> t("measuring…");
                case WAITING -> t("waiting");
                case SENDING -> {
                    String share = total > 0 ? Math.round(fraction() * 100) + " %" : switch (job) {
                        case PACK -> t("packing…");
                        case UNPACK -> t("extracting…");
                        case TEST -> t("reading it through…");
                    };
                    String at = current;
                    yield at.isEmpty() ? share : share + "  ·  " + at;
                }
                default -> message;
            };
        }
        return switch (state) {
            case READING -> download || between() ? t("measuring…") : t("reading…");
            case WAITING -> cut ? t("line cut, starts again once it is back  ·  {0}", where()) : t("waiting  ·  {0}", where());
            case SENDING -> {
                String approx = estimated ? "~" : "";
                String left = speed > 1 && total > sent
                        ? "  ·  " + t("{0} left", approx + duration((total - sent) / speed)) : "";
                yield (total > 0 ? Math.round(fraction() * 100) + " %  ·  " : "")
                        + Format.bytes((long) speed) + "/s" + left + "  ·  " + where();
            }
            default -> message;
        };
    }

    static String duration(double seconds) {
        long total = Math.max(0, Math.round(seconds));
        if (total < 60) {
            return total + " s";
        }
        if (total < 3600) {
            return total / 60 + " min " + total % 60 + " s";
        }
        return total / 3600 + " h " + total % 3600 / 60 + " min";
    }
}
