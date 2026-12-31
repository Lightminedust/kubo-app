package com.kubo.here;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Disk;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The names of files that go from a script to a program of a Windows, and back. A script says {@code /C:/Users}, the
 * program {@code C:/Users} or {@code C:\Users}, and docker says it with every backslash twice.
 */
final class Names {

    private static final Pattern THERE = Pattern.compile("(^|[=,;:\\s\"'(\\[])/([A-Za-z]):(?=[/\"',;\\s)\\]]|$)");
    private static final Pattern KEPT = Pattern.compile("(^|=)/tmp(?=/|$)");
    private static final Pattern BACK = Pattern.compile("(?<![A-Za-z0-9])([A-Za-z]):((?:\\\\\\\\|\\\\|/)[^:*?\"<>|\\r\\n\\t,;]*)");
    /** Where Docker Desktop says a folder of this computer is, from inside its own machine. */
    private static final Pattern DESKTOP = Pattern.compile("/(?:run/desktop/mnt/host|host_mnt|mnt/host)/([a-z])(?=[/\"]|$)");

    /** What git says of files by their whole name; the rest of what it says is what files hold, and stays as it is. */
    private static final Set<String> GIT = Set.of("rev-parse", "worktree", "config", "init", "clone", "submodule");
    private static final Set<String> DOCKER = Set.of("ps", "inspect", "ls", "config", "convert", "container", "volume", "compose", "context", "info");
    private static final Set<String> INSIDE = Set.of("exec", "run", "logs", "cp", "save", "export", "attach", "top");

    private Names() {
    }

    /** The words of a command as a program of a Windows reads them. */
    static List<String> there(String program, List<String> args) {
        boolean boxes = boxes(program);
        boolean git = program.equals("git");
        List<String> all = new ArrayList<>(args.size());
        boolean inside = false;
        String before = "";
        for (String arg : args) {
            // Past the name of a container, /tmp is its own.
            boolean shared = before.equals("-v") || before.equals("--volume") || before.equals("--mount") || before.equals("--env-file")
                    || arg.startsWith("--volume=") || arg.startsWith("--mount=") || arg.startsWith("--env-file=");
            String said = there(arg, !inside || shared);
            if (!git && !inside && said.equals("/dev/null")) {
                said = "NUL";
            } else if (said.equals("/dev/stdin")) {
                said = "-";
            }
            all.add(said);
            if (boxes && (arg.equals("exec") || arg.equals("run") || arg.equals("cp"))) {
                inside = true;
            }
            before = arg;
        }
        return all;
    }

    /** A text of a script, with its files as a Windows names them. */
    static String there(String text, boolean temporary) {
        String said = text;
        if (text.indexOf("/") >= 0) {
            if (text.indexOf(':') > 0) {
                Matcher found = THERE.matcher(text);
                said = found.replaceAll("$1$2:");
                if (said.length() == 2 && text.length() == 3) {
                    said += "/";
                }
            }
            if (temporary && said.contains("/tmp")) {
                String folder = Bytes.in(Path.of(System.getProperty("java.io.tmpdir")).toString().replace('\\', '/'));
                said = KEPT.matcher(said).replaceAll(found -> Matcher.quoteReplacement(found.group(1) + folder));
            }
        }
        return said;
    }

    /** Whether what a program says names files of this computer, to be read as the script knows them. */
    static boolean comesBack(String program, List<String> args) {
        if (program.equals("git")) {
            return GIT.contains(word(args));
        }
        if (boxes(program)) {
            for (String arg : args) {
                if (INSIDE.contains(arg)) {
                    return false;
                }
                if (!arg.equals("compose") && !arg.equals("container") && !arg.equals("volume") && DOCKER.contains(arg)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean boxes(String program) {
        return program.equals("docker") || program.equals("podman") || program.equals("docker-compose") || program.equals("kubectl");
    }

    /** The word that says what git does, past what is told before it. */
    static String word(List<String> args) {
        for (int i = 0; i < args.size(); i++) {
            String arg = args.get(i);
            if (arg.equals("-C") || arg.equals("-c") || arg.equals("--git-dir") || arg.equals("--work-tree")) {
                i++;
            } else if (!arg.startsWith("-")) {
                return arg;
            }
        }
        return "";
    }

    /** A line a program said, with the files it names as the script knows them. */
    static String back(String line) {
        String said = line;
        if (said.indexOf(':') >= 0) {
            said = BACK.matcher(said).replaceAll(found -> Matcher.quoteReplacement(
                    Disk.named(found.group(1) + ":" + found.group(2).replace("\\\\", "\\"))));
        }
        return said.contains("/host") ? DESKTOP.matcher(said).replaceAll(found -> "/" + found.group(1).toUpperCase(java.util.Locale.ROOT) + ":")
                : said;
    }
}
