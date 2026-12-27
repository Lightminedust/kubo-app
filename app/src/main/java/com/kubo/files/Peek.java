package com.kubo.files;

import com.kubo.command.Script;
import com.kubo.model.files.RemoteEntry;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What is seen of a file beside the tree: its first lines, or the last ones of a log.
 *
 * @param kind what came: lines, something that is not text, or nothing
 * @param what for what is not text, what the server says it is; empty when it does not know
 */
public record Peek(Kind kind, List<String> lines, String what) {

    public enum Kind { FIRST, LAST, BINARY, CLOSED, UNREAD }

    private static final String SCRIPT = Script.of(Peek.class, "peek.sh");
    /** Names of files that hold keys: they are opened on purpose, never shown in passing. */
    private static final Set<String> KEYS = Set.of("pem", "key", "p12", "pfx", "jks", "ppk", "kdbx");

    static String command(String path, boolean end) {
        return "set -- " + ShellQuote.quote(path) + (end ? " end\n" : " ''\n") + SCRIPT;
    }

    static String said(String path, boolean end) {
        return (end ? "tail -n 60" : "head -n 90") + " -- " + ShellQuote.quote(path);
    }

    public static Peek parse(String output, boolean ran) {
        if (!ran || !output.startsWith("@@")) {
            return new Peek(Kind.UNREAD, List.of(), "");
        }
        int cut = output.indexOf('\n');
        String head = cut < 0 ? output.strip() : output.substring(0, cut).strip();
        String rest = cut < 0 ? "" : output.substring(cut + 1);
        return switch (head) {
            case "@@first" -> new Peek(Kind.FIRST, rest.lines().toList(), "");
            case "@@last" -> new Peek(Kind.LAST, rest.lines().toList(), "");
            case "@@binary" -> new Peek(Kind.BINARY, List.of(), rest.strip());
            default -> new Peek(Kind.CLOSED, List.of(), "");
        };
    }

    /** True for a file read by its end: what matters in a log is what was written last. */
    public static boolean byItsEnd(RemoteEntry file) {
        String name = file.name().toLowerCase(Locale.ROOT);
        return name.endsWith(".log") || name.endsWith(".err") || name.endsWith(".out") || name.matches(".*\\.log\\.\\d+")
                || file.path().startsWith("/var/log/") && !name.endsWith(".gz");
    }

    /** True for a file whose content is a key by its name: nobody asked to see it by picking it. */
    public static boolean isKey(RemoteEntry file) {
        String name = file.name().toLowerCase(Locale.ROOT);
        return KEYS.contains(file.extension()) || name.matches("id_(rsa|dsa|ecdsa|ed25519)(_sk)?") || name.equals("shadow")
                || name.equals("shadow-") || name.equals("gshadow") || name.matches("ssh_host_.*_key");
    }
}
