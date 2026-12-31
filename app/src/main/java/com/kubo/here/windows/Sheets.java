package com.kubo.here.windows;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Disk;
import com.kubo.here.system.Papers;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/** What only a Windows says in its own way, among the files of a Linux. */
final class Sheets extends Papers {

    private final Windows windows;

    Sheets(Windows windows) {
        super(windows);
        this.windows = windows;
    }

    @Override
    protected String memory() throws IOException, InterruptedException {
        long all = windows.system().getTotalMemorySize();
        long free = windows.system().getFreeMemorySize();
        long[] beside = windows.pages();
        return String.format(Locale.ROOT, "MemTotal: %d kB\nMemFree: %d kB\nMemAvailable: %d kB\nBuffers: 0 kB\nCached: 0 kB\nSwapTotal: %d kB\nSwapFree: %d kB\n",
                all / 1024, free / 1024, free / 1024, beside[0] / 1024, (beside[0] - beside[1]) / 1024);
    }

    /** Windows keeps no such numbers. */
    @Override
    protected String load() {
        return "NaN NaN NaN";
    }

    @Override
    protected String mounts() {
        StringBuilder all = new StringBuilder();
        for (Path root : java.nio.file.FileSystems.getDefault().getRootDirectories()) {
            try {
                String kind = Files.getFileStore(root).type().toLowerCase(Locale.ROOT);
                String drive = root.toString().substring(0, 2);
                all.append(drive).append(" /").append(drive).append(' ').append(kind).append(Files.getFileStore(root).isReadOnly() ? " ro" : " rw").append(" 0 0\n");
            } catch (IOException empty) {
                // A reader with nothing in it.
            }
        }
        return Bytes.in(all.toString());
    }

    @Override
    protected String passwd() throws IOException, InterruptedException {
        return windows.people().passwd();
    }

    @Override
    protected String group() throws IOException, InterruptedException {
        return windows.people().group();
    }

    @Override
    protected String part(String path) throws IOException, InterruptedException {
        return windows.parts().file(path);
    }

    @Override
    protected List<String> parts(String path) throws IOException, InterruptedException {
        return windows.parts().folder(path);
    }

    @Override
    protected String kept(String path) {
        return path.equals("/etc/hosts") ? there(System.getenv("SystemRoot"), "System32\\drivers\\etc\\hosts") : there(System.getenv("ProgramData"), "ssh");
    }

    private static String there(String root, String rest) {
        Path at = root == null ? null : Path.of(root, rest);
        return at != null && Files.exists(at) ? Disk.named(at) : null;
    }
}
