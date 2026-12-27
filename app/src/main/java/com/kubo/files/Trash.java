package com.kubo.files;

import com.kubo.command.Script;
import com.kubo.model.files.RemoteEntry;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The trash of an account on the server, where the desktop standard puts it, so that what goes in with Kubo comes out
 * with any program that knows it. A file moved there stays on its disk: nothing is copied, and no room is freed until
 * it is emptied.
 */
public final class Trash {

    /**
     * One thing in the trash.
     *
     * @param trash  the trash it is in: each disk has its own
     * @param name   its name there, which is not always the one it had
     * @param path   where it was
     * @param when   when it was thrown away, on the server's clock, or null
     * @param folder true for a folder
     * @param bytes  what it holds, or -1 while that is not known
     */
    public record Thrown(String trash, String name, String path, LocalDateTime when, boolean folder, long bytes) {
    }

    /** How one path went: into which trash and under which name, or why not. */
    public record Went(String path, Fate fate, String trash, String name, String why) {

        public boolean kept() {
            return fate == Fate.PUT;
        }
    }

    /** PUT in the trash; GONE before; MOUNTED: another disk is there; NONE: no trash can be made on that disk. */
    public enum Fate { PUT, GONE, MOUNTED, NONE, FAILED }

    /** What a command may weigh: the kernel takes 128 kB in one argument. */
    private static final int MOST = 60_000;
    private static final String SCRIPT = Script.of(Trash.class, "trash.sh");
    static final String LIST = "set -- list\n" + SCRIPT;

    private Trash() {
    }

    /** The commands that throw these paths away, as few as their length allows. */
    static List<String> put(List<String> paths) {
        List<String> commands = new ArrayList<>();
        StringBuilder pairs = new StringBuilder();
        for (String path : paths) {
            requireRemovable(path);
            String pair = " " + ShellQuote.quote(path) + " " + ShellQuote.quote(written(path));
            if (pairs.length() > 0 && pairs.length() + pair.length() > MOST) {
                commands.add("set -- put" + pairs + "\n" + SCRIPT);
                pairs.setLength(0);
            }
            pairs.append(pair);
        }
        if (pairs.length() > 0) {
            commands.add("set -- put" + pairs + "\n" + SCRIPT);
        }
        return commands;
    }

    static List<Went> went(String output) {
        List<Went> went = new ArrayList<>();
        for (String line : output.split("\n")) {
            String[] parts = line.split("\\|", 4);
            if (parts.length < 3) {
                continue;
            }
            Fate fate = switch (parts[0]) {
                case "put" -> Fate.PUT;
                case "gone" -> Fate.GONE;
                case "mounted" -> Fate.MOUNTED;
                case "none" -> Fate.NONE;
                case "failed" -> Fate.FAILED;
                default -> null;
            };
            if (fate != null) {
                went.add(new Went(read(parts[1]), fate, fate == Fate.PUT ? parts[2] : "", parts.length > 3 ? parts[3] : "",
                        fate == Fate.FAILED ? parts[2] : ""));
            }
        }
        return went;
    }

    /** What is in the trash, the last thrown first. */
    static List<Thrown> list(String output) {
        List<Thrown> thrown = new ArrayList<>();
        String trash = "";
        Map<String, String[]> known = new HashMap<>();
        Map<String, String[]> files = new HashMap<>();
        Map<String, Long> folders = new HashMap<>();
        for (String line : (output + "\n@@@ ").split("\n")) {
            if (line.startsWith("@@@ ")) {
                String here = trash;
                for (Map.Entry<String, String[]> file : files.entrySet()) {
                    String[] info = known.get(file.getKey());
                    boolean folder = file.getValue()[0].equals("d");
                    long bytes = folder ? folders.getOrDefault(file.getKey(), -1L) : number(file.getValue()[1]);
                    thrown.add(new Thrown(here, file.getKey(), info == null ? "" : path(here, info[1]),
                            info == null ? null : when(info[0]), folder, bytes));
                }
                trash = line.substring(4);
                known.clear();
                files.clear();
                folders.clear();
                continue;
            }
            String[] parts = line.split("\\|", 4);
            if (parts[0].equals("i") && parts.length == 4) {
                known.put(parts[3], new String[]{parts[1], parts[2]});
            } else if (parts[0].equals("f") && parts.length == 4) {
                files.put(parts[3], new String[]{parts[1], parts[2]});
            } else if (parts[0].equals("d") && parts.length >= 3) {
                folders.put(line.substring(line.indexOf('|', 2) + 1), number(parts[1]));
            }
        }
        thrown.sort(Comparator.comparing((Thrown one) -> one.when() == null ? LocalDateTime.MIN : one.when()).reversed()
                .thenComparing(Thrown::name));
        return thrown;
    }

    /** Puts these back where they were, several commands when there are too many for one. */
    static List<String> back(List<Thrown> things) {
        List<String> commands = new ArrayList<>();
        StringBuilder threes = new StringBuilder();
        for (Thrown one : things) {
            requireTrash(one.trash(), one.name());
            requireRemovable(one.path());
            String three = " " + ShellQuote.quote(one.trash()) + " " + ShellQuote.quote(one.name()) + " "
                    + ShellQuote.quote(one.path());
            if (threes.length() > 0 && threes.length() + three.length() > MOST) {
                commands.add("set -- back" + threes + "\n" + SCRIPT);
                threes.setLength(0);
            }
            threes.append(three);
        }
        if (threes.length() > 0) {
            commands.add("set -- back" + threes + "\n" + SCRIPT);
        }
        return commands;
    }

    /** Takes these out of the trash for good, and nothing that came in since they were listed. */
    static String empty(List<Thrown> things) {
        StringBuilder pairs = new StringBuilder("set -- empty");
        for (Thrown one : things) {
            requireTrash(one.trash(), one.name());
            pairs.append(' ').append(ShellQuote.quote(one.trash())).append(' ').append(ShellQuote.quote(one.name()));
        }
        return pairs + "\n" + SCRIPT;
    }

    /** True for a path that is in a trash already: from there it only goes for good. */
    public static boolean inside(String path) {
        return path.matches("(/.*)?/(\\.local/share/Trash|\\.Trash-\\d+)(/.*)?");
    }

    // As the standard writes a path: every byte that is not a plain letter as %XX.

    static String written(String path) {
        StringBuilder text = new StringBuilder();
        for (byte one : path.getBytes(StandardCharsets.UTF_8)) {
            char c = (char) (one & 0xff);
            if (c < 128 && (Character.isLetterOrDigit(c) || "/._-~".indexOf(c) >= 0)) {
                text.append(c);
            } else {
                text.append(String.format("%%%02X", (int) c));
            }
        }
        return text.toString();
    }

    static String read(String written) {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        byte[] all = written.getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < all.length; i++) {
            if (all[i] == '%' && i + 2 < all.length && Character.digit(all[i + 1], 16) >= 0
                    && Character.digit(all[i + 2], 16) >= 0) {
                bytes.write(Character.digit(all[i + 1], 16) * 16 + Character.digit(all[i + 2], 16));
                i += 2;
            } else {
                bytes.write(all[i]);
            }
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    /** On another disk than the home, others write where a thing was from the top of that disk. */
    private static String path(String trash, String written) {
        String path = read(written);
        return path.startsWith("/") ? path : RemoteEntry.join(RemoteEntry.parentOf(trash).orElse("/"), path);
    }

    private static LocalDateTime when(String text) {
        try {
            return LocalDateTime.parse(text.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static long number(String text) {
        try {
            return Long.parseLong(text.strip());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void requireRemovable(String path) {
        if (!path.startsWith("/") || RemoteEntry.parentOf(path).isEmpty()) {
            throw new IllegalArgumentException("Refusing to remove " + path);
        }
    }

    private static void requireTrash(String trash, String name) {
        if (!inside(trash) || trash.endsWith("/files") || name.isEmpty() || name.contains("/") || name.equals(".")
                || name.equals("..")) {
            throw new IllegalArgumentException("Not in a trash: " + trash + " " + name);
        }
    }
}
