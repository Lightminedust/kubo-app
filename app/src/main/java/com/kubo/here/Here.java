package com.kubo.here;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Io;
import com.kubo.here.sh.Run;
import com.kubo.here.sh.Shell;
import com.kubo.here.sh.Tool;
import com.kubo.here.sh.World;
import com.kubo.here.tool.Tools;
import com.kubo.platform.Host;
import com.kubo.platform.LocalShell;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.List;
import java.util.Map;

/**
 * How a command written for a server runs on this computer. A Linux has all it takes: its own {@code sh} runs it. A Windows
 * and a Mac have no such tools, or others under the same names: there Kubo reads the script itself.
 */
public final class Here implements World, AutoCloseable {

    private final Local local;
    private final Disk disk;
    private final Programs programs;
    private final Map<String, String> known;

    /** @param local what stands for the readings of a Linux, or null on one */
    Here(Local local) {
        this.local = local;
        this.disk = local == null ? null : new Disk(local.files());
        this.programs = local == null ? null : new Programs(disk);
        this.known = local == null ? Map.of() : Map.copyOf(local.environment());
    }

    /**
     * Runs a script to its end.
     *
     * @param typed true for what somebody typed, in the shell of this system
     * @param in    what it reads, or null for nothing
     */
    int run(String script, boolean typed, InputStream in, Io streams, Run run) throws IOException, InterruptedException {
        if (local == null || typed) {
            ProcessBuilder builder = new ProcessBuilder(typed ? LocalShell.command(script) : List.of("/bin/sh", "-c", script));
            builder.directory(new java.io.File(System.getProperty("user.home")));
            return Programs.run(builder, in, streams.out(), streams.err(), run);
        }
        return new Shell(this, run).whole(Bytes.in(script), streams);
    }

    // What scripts find around them

    @Override
    public Disk disk() {
        return disk;
    }

    @Override
    public Tool tool(String name) {
        Tool own = local.tool(name);
        return own != null ? own : Tools.of(name);
    }

    @Override
    public String program(String name, String path, String folder) {
        return programs.find(name, path, folder);
    }

    @Override
    public int start(String where, List<String> args, Call call, boolean given) throws IOException, InterruptedException {
        return programs.start(where, args, call, given, known);
    }

    @Override
    public Map<String, String> environment() {
        return known;
    }

    @Override
    public void close() {
        if (local != null) {
            local.close();
        }
    }

    // What this computer is called

    /** The name its owner gave this computer. */
    public static String name() {
        String said = Host.isWindows() ? System.getenv("COMPUTERNAME") : System.getenv("HOSTNAME");
        if (said == null || said.isBlank()) {
            try {
                said = InetAddress.getLocalHost().getHostName();
            } catch (UnknownHostException unnamed) {
                said = "localhost";
            }
        }
        int dot = said.indexOf('.');
        String name = (dot > 0 ? said.substring(0, dot) : said).strip().replaceAll("\\s+", "-");
        return name.isEmpty() ? "localhost" : name.toLowerCase(java.util.Locale.ROOT);
    }

    /** The account Kubo runs as, in one word as a Linux has it. */
    public static String account() {
        String name = System.getProperty("user.name", "").strip().replaceAll("\\s+", "_");
        return name.isEmpty() ? "user" : name;
    }
}
