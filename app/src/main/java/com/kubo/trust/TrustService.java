package com.kubo.trust;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;
import com.kubo.files.ShellQuote;
import com.kubo.model.users.AuthorizedKey;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static com.kubo.i18n.Words.t;

/**
 * Reads a server's keys and doors, and changes the two things the trust map acts on: a door taken out of its file,
 * a key kept to its owner. Methods block: call them off the UI thread.
 */
public final class TrustService {

    public static final String SCRIPT = load();
    /** What the journal shows for the reading. */
    public static final String MARK = "sh -s  # kubo trust";

    private static final Duration READ = Duration.ofSeconds(45);
    private static final Duration ACT = Duration.ofSeconds(20);

    private final RemoteRunner runner;

    public TrustService(RemoteRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    /** Reads every account as root when root is on, the signed in account alone otherwise. */
    public ServerTrust read() {
        return OnlyReading.of(() -> readNow());
    }

    private ServerTrust readNow() {
        return ServerTrust.parse(runner.reading(MARK, SCRIPT + "\nkubo_trust\n", runner.elevated(), READ).answered()
                .output());
    }

    /**
     * Takes a door out of its file, every other line kept as it was. The file is read again first: the line is
     * found by what it says, not where it was, and nothing is written when it is gone or no longer alone.
     *
     * @param own true when the door is the signed in account's own, written without root
     */
    public void close(Door door, boolean own) {
        String path = checkedPath(door.file());
        String read = "cat -- " + ShellQuote.quote(path);
        CommandEntry now = own ? runner.run(read, ACT) : runner.asRoot(read, ACT);
        if (!now.success()) {
            throw new IllegalStateException(problem(now, t("the file could not be read")));
        }
        String without = without(now.output(), door);
        String write = "umask 077; f=" + ShellQuote.quote(path) + "; cat > \"$f.kubo\""
                + " && chown \"$(stat -c %u:%g \"$f\")\" \"$f.kubo\" && chmod \"$(stat -c %a \"$f\")\" \"$f.kubo\""
                + " && mv -f \"$f.kubo\" \"$f\"";
        CommandEntry done = runner.reading(write, without, !own, ACT);
        if (!done.success()) {
            throw new IllegalStateException(problem(done, t("the file could not be written")));
        }
    }

    /** Takes group and others' rights off a private key: only its owner reads it then. */
    public void keepToOwner(Held key, boolean own) {
        String command = "chmod go-rwx -- " + ShellQuote.quote(checkedPath(key.file()));
        CommandEntry done = own ? runner.run(command, ACT) : runner.asRoot(command, ACT);
        if (!done.success()) {
            throw new IllegalStateException(problem(done, t("the rights could not be changed")));
        }
    }

    /**
     * The file without the door's line: the one line that holds the same key with the same options. Refused when
     * no line or more than one does.
     */
    static String without(String file, Door door) {
        String[] lines = (file == null ? "" : file).replace("\r", "").split("\n", -1);
        List<Integer> same = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            AuthorizedKey key = AuthorizedKey.parse(i, lines[i]);
            if (key != null && key.fingerprint().equals(door.fingerprint())
                    && key.options().equals(door.key().options())) {
                same.add(i);
            }
        }
        if (same.isEmpty()) {
            throw new IllegalStateException(t("that door is not in the file any more"));
        }
        int index = same.size() == 1 ? same.get(0) : same.contains(door.key().line()) ? door.key().line() : -1;
        if (index < 0) {
            throw new IllegalStateException(t("the file changed: read it again"));
        }
        List<String> kept = new ArrayList<>(List.of(lines));
        kept.remove(index);
        String text = String.join("\n", kept).replaceAll("\\s+$", "");
        return text.isEmpty() ? "" : text + "\n";
    }

    /** A path as the server printed it, refused when it is not a plain absolute path. */
    static String checkedPath(String path) {
        if (path == null || !path.startsWith("/") || path.contains("\n") || path.contains("\0")
                || path.contains("/../")) {
            throw new IllegalArgumentException("not a path Kubo writes to");
        }
        return path;
    }

    private static String problem(CommandEntry entry, String fallback) {
        String error = entry.error() == null ? "" : entry.error().strip();
        return error.isEmpty() ? fallback : error.lines().reduce((a, b) -> b).orElse(fallback);
    }

    private static String load() {
        try (InputStream in = TrustService.class.getResourceAsStream("trust.sh")) {
            if (in == null) {
                throw new IllegalStateException("trust.sh is missing from Kubo");
            }
            // A script written on Windows must still run in bash: no carriage return reaches the server.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
