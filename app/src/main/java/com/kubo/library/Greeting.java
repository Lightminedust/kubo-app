package com.kubo.library;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * What Kubo shows once at start: the thank-you message the first time this computer starts a version that has
 * it, then, after each update, what is new in it. Never twice the same thing.
 *
 * <p>Kept in a small file of plain words under {@code .kubo}: which version said thank you, and the last version
 * whose news was shown. Nothing in it says anything about a server.
 */
public final class Greeting {

    /** What the start has to show. */
    public enum Due { THANKS, NEWS, NOTHING }

    private static final String THANKED = "thanked";
    private static final String NEWS = "news";

    private final Path file;

    public Greeting(Path file) {
        this.file = file;
    }

    /** The file in this account's Kubo folder. */
    public static Greeting here() {
        return new Greeting(Path.of(System.getProperty("user.home"), ".kubo", "greeted.properties"));
    }

    public Path file() {
        return file;
    }

    /**
     * @param version  the version running, or null for a build that has none
     * @param hasNews  whether the news has a chapter for it
     */
    public Due due(String version, boolean hasNews) {
        Properties seen = read();
        if (seen.getProperty(THANKED) == null) {
            return Due.THANKS;
        }
        if (version != null && hasNews && !version.equals(seen.getProperty(NEWS))) {
            return Due.NEWS;
        }
        return Due.NOTHING;
    }

    /**
     * The thank-you message was shown. Its version's news counts as seen too: the message is enough for one start,
     * and the news is one click away from it.
     */
    public void thanked(String version) {
        Properties seen = read();
        String shown = version == null ? "unknown" : version;
        seen.setProperty(THANKED, shown);
        seen.setProperty(NEWS, shown);
        write(seen);
    }

    /** The news of that version was shown. */
    public void newsSeen(String version) {
        if (version == null) {
            return;
        }
        Properties seen = read();
        seen.setProperty(NEWS, version);
        write(seen);
    }

    private Properties read() {
        Properties seen = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                seen.load(in);
            } catch (IOException | IllegalArgumentException unreadable) {
                // A file that cannot be read is a file that says nothing: the message has been shown, so do not
                // show it again on a file that only went bad.
                seen.setProperty(THANKED, "unknown");
            }
        }
        return seen;
    }

    /** Written beside, then moved over: a start that stops halfway leaves the old file or the new, never half. */
    private void write(Properties seen) {
        try {
            Files.createDirectories(file.getParent());
            Path fresh = file.resolveSibling(file.getFileName() + ".tmp");
            try (OutputStream out = Files.newOutputStream(fresh)) {
                seen.store(out, null);
            }
            Files.move(fresh, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException unwritable) {
            // Nowhere to keep it: the next start asks again, which is the lesser harm.
        }
    }
}
