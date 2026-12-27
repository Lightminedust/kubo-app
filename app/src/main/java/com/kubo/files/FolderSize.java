package com.kubo.files;

import com.kubo.command.Script;
import com.kubo.model.files.RemoteEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * What a folder weighs on the disk it is on, as far as the server could say. Anything it did not say is -1.
 *
 * @param bytes   all that is in it, or what the disk holds when the folder is a whole one
 * @param of      the size of its disk, 0 for what is on none, such as /proc
 * @param whole   true when the folder is a whole disk, which knows what it holds without being read through
 * @param late    true when the time it was given ran out before the end
 * @param closed  how many entries in it are closed to the account: it weighs more than {@code bytes}
 * @param mounted how many other disks are mounted in it, never counted with it
 * @param onDisk  what it takes there, once rounded to the blocks of the disk
 * @param largest the largest entries right under it, by name
 * @param kinds   the endings of its files that weigh the most
 */
public record FolderSize(long bytes, long of, boolean whole, boolean late, long closed, long mounted, long onDisk,
                         long files, long folders, List<Map.Entry<String, Long>> largest, List<Kind> kinds) {

    /** Files of one ending inside a folder: their bytes and how many. */
    public record Kind(String ending, long bytes, long count) {
    }

    private static final String WEIGH = Script.of(FolderSize.class, "weigh.sh");

    /**
     * Reads a folder through once, after everybody else on the server, and never further than its own disk.
     *
     * @param seconds how long it may take
     * @param inside  what is in it as well: its largest entries, how many of each kind
     */
    static String command(String path, long seconds, boolean inside) {
        return "set -- " + ShellQuote.quote(path) + " " + seconds + (inside ? " all\n" : " ''\n") + WEIGH;
    }

    /** The same, giving what every entry of the folder weighs. */
    static String eachCommand(String path, long seconds) {
        return "set -- " + ShellQuote.quote(path) + " " + seconds + " each\n" + WEIGH;
    }

    /** What every entry of a folder weighs, by path; those the time given did not reach are missing. */
    static Map<String, Long> each(String path, String output) {
        Map<String, Long> weights = new java.util.HashMap<>();
        for (String line : FileFacts.sections(output).getOrDefault("each", List.of())) {
            int tab = line.indexOf('\t');
            if (tab > 0 && line.startsWith("/", tab + 1)) {
                weights.put(line.substring(tab + 1).replaceAll("/{2,}", "/"), FileFacts.number(line.substring(0, tab)));
            }
        }
        return weights;
    }

    /** The command that says the same to somebody who reads Kubo's log. */
    static String said(String path, boolean inside) {
        return "nice -n 19 du -xb" + (inside ? "a --max-depth=1" : "s") + " -- " + ShellQuote.quote(path);
    }

    public static FolderSize parse(String path, String output) {
        Map<String, List<String>> sections = FileFacts.sections(output);
        long[] mounts = numbers(sections, "mounts");
        long[] disk = numbers(sections, "df");
        long of = disk.length == 2 ? disk[0] * 1024 : -1;
        boolean whole = mounts.length == 2 && mounts[0] == 1;
        List<Map.Entry<String, Long>> largest = new ArrayList<>();
        for (String line : sections.getOrDefault("largest", List.of())) {
            int tab = line.indexOf('\t');
            if (tab > 0) {
                largest.add(Map.entry(RemoteEntry.folder(line.substring(tab + 1)).name(),
                        FileFacts.number(line.substring(0, tab))));
            }
        }
        List<Kind> kinds = new ArrayList<>();
        for (String line : sections.getOrDefault("types", List.of())) {
            String[] parts = line.split("\t");
            if (parts.length == 3) {
                kinds.add(new Kind(parts[2], FileFacts.number(parts[0]), FileFacts.number(parts[1])));
            }
        }
        long read = one(sections, "size");
        return new FolderSize(read < 0 && whole && disk.length == 2 ? disk[1] * 1024 : read, of, whole,
                sections.containsKey("late"), Math.max(0, one(sections, "closed")), mounts.length == 2 ? mounts[1] : 0,
                one(sections, "disk"), one(sections, "files"), one(sections, "folders"), largest, kinds);
    }

    /** True for what is on no disk at all, kept by the server in its memory or made up as it is read. */
    public boolean nowhere() {
        return of == 0;
    }

    private static long one(Map<String, List<String>> sections, String name) {
        long[] found = numbers(sections, name);
        return found.length == 0 ? -1 : found[0];
    }

    private static long[] numbers(Map<String, List<String>> sections, String name) {
        String line = FileFacts.first(sections, name);
        return line.isEmpty() ? new long[0] : java.util.Arrays.stream(line.split("\\s+")).mapToLong(FileFacts::number)
                .toArray();
    }
}
