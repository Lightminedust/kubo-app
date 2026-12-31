package com.kubo.here.mac;

import com.kubo.here.sh.Bytes;
import com.kubo.here.system.Papers;

import java.io.IOException;
import java.nio.file.FileStore;
import java.nio.file.FileSystems;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What only a Mac says in its own way, among the files of a Linux. */
final class Sheets extends Papers {

    private static final Pattern PAGES = Pattern.compile("(?m)^\"?([A-Za-z -]+)\"?:\\s+(\\d+)\\.");
    private static final Pattern PAGE = Pattern.compile("page size of (\\d+) bytes");
    private static final Pattern SWAP = Pattern.compile("total = ([\\d.]+)M\\s+used = ([\\d.]+)M");

    private static final Set<String> SAID = Set.of("/etc/passwd", "/etc/group", "/etc/os-release", "/etc/machine-id", "/etc/hostname");

    private final Mac mac;

    Sheets(Mac mac) {
        super(mac);
        this.mac = mac;
    }

    /** A Mac has accounts these files say nothing of, and none of the others. */
    @Override
    public boolean first(String path) {
        return path.startsWith("/proc") || path.startsWith("/sys/") || path.equals("/sys") || SAID.contains(path);
    }

    @Override
    public byte[] file(String path) {
        return path.equals("/etc/login.defs") ? Bytes.raw("UID_MIN 500\nUID_MAX 60000\n") : super.file(path);
    }

    @Override
    protected String memory() throws IOException, InterruptedException {
        long all = Mac.whole(mac.say("sysctl", "-n", "hw.memsize"));
        long free = all - used(mac.say("vm_stat"));
        Matcher swap = SWAP.matcher(mac.say("sysctl", "-n", "vm.swapusage"));
        long most = 0;
        long taken = 0;
        if (swap.find()) {
            most = (long) (Double.parseDouble(swap.group(1)) * 1024);
            taken = (long) (Double.parseDouble(swap.group(2)) * 1024);
        }
        return String.format(Locale.ROOT, "MemTotal: %d kB\nMemFree: %d kB\nMemAvailable: %d kB\nBuffers: 0 kB\nCached: 0 kB\nSwapTotal: %d kB\nSwapFree: %d kB\n",
                all / 1024, free / 1024, free / 1024, most, most - taken);
    }

    /** What is really held, as its Activity Monitor counts it: what programs made, what cannot move and what was pressed together. */
    static long used(String said) {
        Map<String, Long> pages = new HashMap<>();
        Matcher one = PAGES.matcher(said);
        while (one.find()) {
            pages.put(one.group(1), Mac.whole(one.group(2)));
        }
        Matcher size = PAGE.matcher(said);
        long page = size.find() ? Mac.whole(size.group(1)) : 4096;
        return page * (pages.getOrDefault("Anonymous pages", 0L) - pages.getOrDefault("Pages purgeable", 0L) + pages.getOrDefault("Pages wired down", 0L)
                + pages.getOrDefault("Pages occupied by compressor", 0L));
    }

    @Override
    protected String load() throws IOException, InterruptedException {
        String said = mac.say("sysctl", "-n", "vm.loadavg").replaceAll("[{}]", "").strip();
        return said.matches("[\\d.]+ [\\d.]+ [\\d.]+") ? said : "NaN NaN NaN";
    }

    @Override
    protected String mounts() {
        StringBuilder all = new StringBuilder();
        for (FileStore store : FileSystems.getDefault().getFileStores()) {
            String said = store.toString();
            int bracket = said.lastIndexOf(" (");
            String at = bracket < 0 ? said : said.substring(0, bracket);
            if (com.kubo.here.tool.Tools.disk(store.type(), at)) {
                all.append(store.name().replace(" ", "\\040")).append(' ').append(at.replace(" ", "\\040")).append(' ').append(store.type())
                        .append(store.isReadOnly() && !at.equals("/") ? " ro" : " rw").append(" 0 0\n");
            }
        }
        return Bytes.in(all.toString());
    }

    @Override
    protected String passwd() throws IOException, InterruptedException {
        return mac.people().passwd();
    }

    @Override
    protected String group() throws IOException, InterruptedException {
        return mac.people().group();
    }

    @Override
    protected String part(String path) throws IOException, InterruptedException {
        return mac.parts().file(path);
    }

    @Override
    protected List<String> parts(String path) throws IOException, InterruptedException {
        return mac.parts().folder(path);
    }

    @Override
    protected String kept(String path) {
        return null;
    }
}
