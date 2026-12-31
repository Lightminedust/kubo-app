package com.kubo.here;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Io;
import com.kubo.here.sh.Run;
import com.kubo.platform.Host;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.DirectoryIteratorException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/** The programs of this computer that scripts call, such as git and docker: where they are, and how they are started. */
final class Programs {

    private static final boolean WINDOWS = Host.isWindows();
    /** How long what was found stays true, before the folders are looked into again. */
    private static final long FRESH = TimeUnit.SECONDS.toNanos(20);
    /** How long a program that has ended may still have something to say, through what it left behind it. */
    private static final long LAST_WORDS = TimeUnit.SECONDS.toMillis(2);
    /** What a script ends with when nobody reads what it says any more. */
    private static final int BROKEN_PIPE = 141;

    /**
     * What a Windows has in its own folder that means the same to a script. The others there have the name of a tool of
     * a Linux and do something else: {@code find}, {@code sort}, {@code timeout}, and a {@code bash} that is another system.
     */
    private static final Set<String> OF_WINDOWS = Set.of("ssh", "ssh-keygen", "ssh-add", "ssh-agent", "ssh-keyscan", "scp", "sftp", "curl",
            "powershell", "wsl", "nslookup", "winget", "explorer");
    private static final List<String> ENDINGS = List.of(".exe", ".com", ".cmd", ".bat");

    private final Disk disk;
    private Map<String, Path> known = Map.of();
    private long looked;
    private String searched = "";

    Programs(Disk disk) {
        this.disk = disk;
    }

    // Where they are

    /** The name a script gives the program, or null when there is none. */
    String find(String name, String path, String folder) {
        if (name.indexOf('/') >= 0) {
            Path at = disk.at(Disk.whole(folder, name));
            if (at == null) {
                return null;
            }
            Path program = program(at);
            return program == null ? null : Disk.named(program);
        }
        Path found = all(path).get(WINDOWS ? name.toLowerCase(Locale.ROOT) : name);
        return found == null ? null : Disk.named(found);
    }

    /** The file that runs under that name: itself, or with the ending a Windows leaves out. */
    private static Path program(Path at) {
        if (!WINDOWS) {
            return Files.isRegularFile(at) && Files.isExecutable(at) ? at : null;
        }
        String name = String.valueOf(at.getFileName()).toLowerCase(Locale.ROOT);
        if (ENDINGS.stream().anyMatch(name::endsWith)) {
            return Files.exists(at, LinkOption.NOFOLLOW_LINKS) ? at : null;
        }
        for (String ending : ENDINGS) {
            Path whole = at.resolveSibling(at.getFileName() + ending);
            if (Files.exists(whole, LinkOption.NOFOLLOW_LINKS)) {
                return whole;
            }
        }
        return null;
    }

    private synchronized Map<String, Path> all(String path) {
        String asked = path == null ? "" : path;
        if (looked != 0 && System.nanoTime() - looked < FRESH && asked.equals(searched)) {
            return known;
        }
        Map<String, Path> all = new HashMap<>();
        for (Path folder : folders(asked)) {
            look(folder, all);
        }
        known = all;
        searched = asked;
        looked = System.nanoTime();
        return all;
    }

    /** Forgets what was found: something was installed. */
    synchronized void again() {
        looked = 0;
    }

    /** What the script added first, then what this computer says, then where programs are usually put. */
    private Set<Path> folders(String path) {
        Set<Path> all = new LinkedHashSet<>();
        for (String one : path.split(":(?=/)")) {
            if (WINDOWS ? one.length() > 2 && one.charAt(2) == ':' : !one.isEmpty()) {
                add(all, disk.at(one));
            }
        }
        for (String one : (WINDOWS ? Settings.path() : System.getenv().getOrDefault("PATH", "")).split(java.io.File.pathSeparator)) {
            add(all, one);
        }
        if (WINDOWS) {
            String programs = System.getenv().getOrDefault("ProgramFiles", "C:\\Program Files");
            String own = System.getenv().getOrDefault("LOCALAPPDATA", "");
            add(all, programs + "\\Docker\\Docker\\resources\\bin");
            add(all, programs + "\\Git\\cmd");
            add(all, programs + "\\GitHub CLI");
            add(all, System.getenv().getOrDefault("SystemRoot", "C:\\Windows") + "\\System32\\OpenSSH");
            if (!own.isEmpty()) {
                add(all, own + "\\Microsoft\\WindowsApps");
                add(all, own + "\\Programs\\Git\\cmd");
            }
        } else {
            String home = System.getProperty("user.home");
            for (String one : List.of("/opt/homebrew/bin", "/usr/local/bin", home + "/.docker/bin", home + "/.local/bin", "/usr/bin", "/bin",
                    "/usr/sbin", "/sbin", "/Applications/Docker.app/Contents/Resources/bin")) {
                add(all, one);
            }
        }
        return all;
    }

    private static void add(Set<Path> all, String folder) {
        String clean = folder.replace("\"", "").strip();
        if (!clean.isEmpty()) {
            try {
                all.add(Path.of(clean));
            } catch (java.nio.file.InvalidPathException impossible) {
                // Somebody wrote anything in there.
            }
        }
    }

    private static void add(Set<Path> all, Path folder) {
        if (folder != null) {
            all.add(folder);
        }
    }

    private static void look(Path folder, Map<String, Path> all) {
        if (!Files.isDirectory(folder)) {
            return;
        }
        String root = System.getenv().getOrDefault("SystemRoot", "C:\\Windows");
        boolean system = WINDOWS && folder.toString().toLowerCase(Locale.ROOT).startsWith(root.toLowerCase(Locale.ROOT));
        boolean stubs = WINDOWS && folder.endsWith("WindowsApps");
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder)) {
            for (Path file : files) {
                String name = String.valueOf(file.getFileName());
                if (!WINDOWS) {
                    if (!all.containsKey(Bytes.in(name)) && Files.isExecutable(file)) {
                        all.put(Bytes.in(name), file);
                    }
                    continue;
                }
                String low = name.toLowerCase(Locale.ROOT);
                int dot = low.lastIndexOf('.');
                if (dot <= 0 || !ENDINGS.contains(low.substring(dot))) {
                    continue;
                }
                String called = Bytes.in(low.substring(0, dot));
                // In there, python only opens the store that sells it.
                if (system && !OF_WINDOWS.contains(called) || stubs && called.startsWith("python")) {
                    continue;
                }
                Path before = all.get(called);
                if (before == null || before.getParent().equals(folder) && order(low) < order(before.toString().toLowerCase(Locale.ROOT))) {
                    all.put(called, file);
                }
                // A script may say the ending.
                all.putIfAbsent(Bytes.in(low), file);
            }
        } catch (IOException | DirectoryIteratorException closed) {
            // Not for this account.
        }
    }

    private static int order(String name) {
        for (int i = 0; i < ENDINGS.size(); i++) {
            if (name.endsWith(ENDINGS.get(i))) {
                return i;
            }
        }
        return ENDINGS.size();
    }

    // Starting them

    /** @param base what every script knows from its start: only what it changed is told to the program */
    int start(String where, List<String> args, Call call, boolean given, Map<String, String> base) throws IOException, InterruptedException {
        Path program = disk.must(where);
        String called = called(program);
        List<String> words = WINDOWS ? Names.there(called, args) : args;
        List<String> line = new ArrayList<>();
        line.add(program.toString());
        boolean batch = program.toString().toLowerCase(Locale.ROOT).matches(".*\\.(cmd|bat)");
        for (String word : words) {
            String text = Bytes.out(word);
            if (batch && text.matches("(?s).*[\"%\\r\\n!^&|<>].*")) {
                // Its words are read a second time by another shell, which would run what is written there.
                call.complain("refused: " + program.getFileName() + " cannot be given " + word);
                return 126;
            }
            line.add(WINDOWS ? quoted(text) : text);
        }
        ProcessBuilder builder = new ProcessBuilder(line);
        Path folder = disk.at(call.folder());
        builder.directory((folder != null && Files.isDirectory(folder) ? folder : Path.of(System.getProperty("user.home"))).toFile());
        Map<String, String> around = builder.environment();
        call.exported().forEach((name, value) -> {
            if (!name.equals("PATH") && !name.equals("PWD") && !name.equals("OLDPWD") && !value.equals(base.get(name))) {
                around.put(Bytes.out(name), Bytes.out(WINDOWS ? Names.there(value, true) : value));
            }
        });
        Io io = call.io();
        Back out = WINDOWS && Names.comesBack(called, args) ? new Back(io.out()) : null;
        Back err = WINDOWS && called.equals("git") ? new Back(io.err()) : null;
        int status = run(builder, given || reads(called, args) ? io.in() : null, out == null ? io.out() : out, err == null ? io.err() : err, call.run());
        if (out != null) {
            out.end();
        }
        if (err != null) {
            err.end();
        }
        return status;
    }

    /** What a program is called, without its ending. */
    private static String called(Path program) {
        String name = String.valueOf(program.getFileName()).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return WINDOWS && dot > 0 ? name.substring(0, dot) : name;
    }

    /**
     * One word of a command line of a Windows, as the programs there take it apart again. What starts and ends with a
     * quote is handed over as it is.
     */
    static String quoted(String word) {
        if (!word.isEmpty() && !word.matches("(?s).*[\\s\"].*")) {
            return word;
        }
        StringBuilder all = new StringBuilder("\"");
        int slashes = 0;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c == '\\') {
                slashes++;
                continue;
            }
            all.append("\\".repeat(c == '"' ? 2 * slashes + 1 : slashes)).append(c);
            slashes = 0;
        }
        return all.append("\\".repeat(2 * slashes)).append('"').toString();
    }

    /**
     * Whether a program reads what the script around it reads. Any other is given nothing, or it would eat what a loop
     * is reading line by line.
     */
    static boolean reads(String program, List<String> args) {
        if (args.contains("-") || args.contains("/dev/stdin") || args.contains("--stdin") || args.contains("--stdin-paths")) {
            return true;
        }
        return switch (program) {
            case "docker", "podman", "docker-compose" -> args.contains("load") && !args.contains("-i") && !args.contains("--input")
                    || args.contains("--password-stdin") || talked(args) || args.contains("compose") && args.contains("exec");
            case "kubectl" -> talked(args);
            case "gh" -> args.contains("--with-token") || args.contains("secret");
            case "git" -> args.contains("-F-") || args.contains("--batch") || args.contains("--batch-check") || args.contains("--pathspec-from-file=-")
                    || Set.of("credential", "fast-import", "mktree", "apply", "am").contains(Names.word(args));
            case "psql", "mysql", "mariadb", "sqlite3", "redis-cli", "mongosh", "ssh", "openssl", "gpg", "jq" -> true;
            default -> false;
        };
    }

    private static boolean talked(List<String> args) {
        int at = Math.max(args.indexOf("exec"), args.indexOf("run"));
        for (int i = at + 1; at >= 0 && i < args.size() && args.get(i).startsWith("-"); i++) {
            String arg = args.get(i);
            if (arg.equals("--interactive") || arg.matches("-[a-z]*i[a-z]*")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Runs a program to its end, its streams going where they are told.
     *
     * @param in what it reads, or null for nothing
     */
    static int run(ProcessBuilder builder, InputStream in, OutputStream out, OutputStream err, Run run) throws IOException, InterruptedException {
        Process program;
        try {
            program = builder.start();
        } catch (IOException refused) {
            err.write(Bytes.raw("sh: 1: " + Bytes.in(String.valueOf(refused.getMessage())) + "\n"));
            err.flush();
            return 126;
        }
        run.add(program);
        Future<?> feeding = null;
        AtomicLong heard = new AtomicLong(System.currentTimeMillis());
        try {
            if (in == null) {
                quietly(program.getOutputStream());
            } else {
                feeding = run.beside(() -> {
                    try (OutputStream to = program.getOutputStream()) {
                        pass(in, to, new AtomicLong());
                    } catch (IOException left) {
                        // It read what it wanted.
                    }
                    return null;
                });
            }
            Future<Boolean> said = run.beside(() -> heard(program, program.getInputStream(), out, heard));
            Future<Boolean> complained = run.beside(() -> heard(program, program.getErrorStream(), err, heard));
            int status = program.waitFor();
            boolean whole = last(said, heard) & last(complained, heard);
            out.flush();
            err.flush();
            return whole ? status : BROKEN_PIPE;
        } catch (InterruptedException | RuntimeException stopped) {
            Run.kill(program);
            throw stopped;
        } finally {
            if (feeding != null) {
                feeding.cancel(true);
            }
            run.remove(program);
        }
    }

    /** @return false when nobody was left to hear it */
    private static boolean heard(Process program, InputStream from, OutputStream to, AtomicLong heard) {
        try {
            pass(from, to, heard);
            return true;
        } catch (IOException nobody) {
            if (program.isAlive()) {
                Run.kill(program);
                return false;
            }
            return true;
        }
    }

    private static void pass(InputStream from, OutputStream to, AtomicLong heard) throws IOException {
        byte[] some = new byte[32 * 1024];
        for (int read = from.read(some); read >= 0; read = from.read(some)) {
            heard.set(System.currentTimeMillis());
            to.write(some, 0, read);
            if (from.available() == 0) {
                to.flush();
            }
        }
        to.flush();
    }

    /** What is still on its way once the program has ended; something it left behind may hold the stream for ever. */
    private static boolean last(Future<Boolean> stream, AtomicLong heard) throws InterruptedException {
        while (true) {
            try {
                return stream.get(LAST_WORDS, TimeUnit.MILLISECONDS);
            } catch (TimeoutException silent) {
                if (System.currentTimeMillis() - heard.get() >= LAST_WORDS) {
                    stream.cancel(true);
                    return true;
                }
            } catch (ExecutionException | java.util.concurrent.CancellationException broken) {
                return true;
            }
        }
    }

    private static void quietly(OutputStream stream) {
        try {
            stream.close();
        } catch (IOException already) {
            // It has ended.
        }
    }

    /** Hands over each line with the files it names as the script knows them. */
    private static final class Back extends OutputStream {

        private final OutputStream to;
        private final ByteArrayOutputStream line = new ByteArrayOutputStream();

        Back(OutputStream to) {
            this.to = to;
        }

        @Override
        public synchronized void write(int one) throws IOException {
            line.write(one);
            if (one == '\n') {
                hand();
            }
        }

        private void hand() throws IOException {
            to.write(Bytes.raw(Names.back(Bytes.of(line.toByteArray()))));
            line.reset();
        }

        @Override
        public synchronized void flush() throws IOException {
            to.flush();
        }

        /** What does not end with a line is handed over with the end of the stream. */
        synchronized void end() throws IOException {
            if (line.size() > 0) {
                hand();
            }
        }
    }
}
