package com.kubo.apps;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.files.ShellQuote;
import com.kubo.model.apps.Launch;
import com.kubo.model.apps.Launch.Sight;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What is read before an application is started: whether its script is there, and for {@code npm start} what it runs. One
 * that only runs {@code node server.js} is a script PM2 can start itself, on as many cores as asked.
 */
public final class LaunchCommands {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** More of a package.json than this is not read. */
    private static final int MOST = 200_000;

    /** {@code NODE_ENV=production}, with nothing the shell would read as more than a value. */
    static final Pattern VARIABLE = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*=[A-Za-z0-9_./:@%+,-]*");
    private static final Pattern NODE = Pattern.compile("(?:(?:npx )?cross-env )?((?:" + VARIABLE.pattern()
            + " )*)node ((?![-/])[A-Za-z0-9_@./-]*[A-Za-z0-9_])");

    /** The folder nearest to a path that the account can see, and whether it may look inside. */
    private static final String NEAREST = "d=$(dirname \"$f\"); while [ ! -e \"$d\" ] && [ \"$d\" != / ]; do d=$(dirname \"$d\");"
            + " done; [ -x \"$d\" ] && echo ABSENT || echo CLOSED;";

    private LaunchCommands() {
    }

    /**
     * Whether a script is there, what it is, and the folder of its project: one kept in {@code dist} or {@code src} is
     * run from the folder above, where its package.json and its settings are.
     */
    static String script(String path) {
        return "f=" + quoted(path) + "; if [ -d \"$f\" ]; then echo FOLDER; elif [ -f \"$f\" ]; then if [ ! -r \"$f\" ]; then"
                + " echo CLOSED; elif head -c 4 \"$f\" | grep -q ELF; then echo PROGRAM; else echo SCRIPT; fi; d=$(dirname \"$f\");"
                + " case \"${d##*/}\" in dist|build|out|src|bin|lib) [ ! -f \"$d/package.json\" ] && [ -f"
                + " \"${d%/*}/package.json\" ] && d=${d%/*};; esac; echo \"$d\"; else " + NEAREST + " fi";
    }

    /** The package.json of a folder. */
    static String npm(String folder) {
        return "f=" + quoted(folder) + "; if [ -r \"$f/package.json\" ]; then echo PACKAGE; head -c " + MOST
                + " \"$f/package.json\"; elif [ -e \"$f/package.json\" ]; then echo CLOSED; elif [ -d \"$f\" ]; then [ -x \"$f\" ]"
                + " && echo NO_PACKAGE || echo CLOSED; elif [ -e \"$f\" ]; then echo NO_PACKAGE; else " + NEAREST + " fi";
    }

    /** The file Node runs for that name: it may leave out the ending, or be a folder with an index. */
    static String file(String path) {
        return "for f in " + quoted(path) + " " + quoted(path + ".js") + " " + quoted(path + "/index.js")
                + "; do if [ -f \"$f\" ] && [ -r \"$f\" ]; then echo \"$f\"; break; fi; done";
    }

    static Launch parseScript(String path, String output) {
        String[] lines = output.strip().split("\\R");
        Sight sight = sight(lines[0]);
        if (sight != Sight.THERE) {
            return Launch.of(sight);
        }
        String folder = lines.length > 1 ? lines[1].strip() : "";
        boolean node = lines[0].strip().equals("SCRIPT") && AppCommands.sharesPort(path);
        return new Launch(sight, node ? path : "", AppCommands.validPath(folder) ? folder : "", "", List.of());
    }

    /**
     * What {@code npm start} runs in that folder. Its script is the one to look for with {@link #file}: npm runs
     * {@code node server.js} where nothing says what to start.
     */
    static Launch parsePackage(String folder, String output) {
        String text = output.strip();
        int end = text.indexOf('\n');
        Sight sight = sight(end < 0 ? text : text.substring(0, end));
        if (sight != Sight.THERE) {
            return Launch.of(sight);
        }
        JsonNode scripts;
        try {
            scripts = MAPPER.readTree(end < 0 ? "" : text.substring(end)).path("scripts");
        } catch (JsonProcessingException e) {
            return Launch.UNKNOWN;
        }
        String line = scripts.path("start").asText("").strip().replaceAll("\\s+", " ");
        if (line.isEmpty()) {
            return new Launch(Sight.NO_START, folder + "/server.js", folder, "node server.js", List.of());
        }
        boolean more = !scripts.path("prestart").asText("").isBlank() || !scripts.path("poststart").asText("").isBlank();
        Matcher node = NODE.matcher(line);
        if (more || !node.matches()) {
            return new Launch(sight, "", folder, line, List.of());
        }
        String script = folder + "/" + node.group(2).replaceFirst("^\\./", "");
        return AppCommands.validPath(script) ? new Launch(sight, script, folder, line, node.group(1).isBlank() ? List.of()
                : List.of(node.group(1).strip().split(" "))) : new Launch(sight, "", folder, line, List.of());
    }

    /** What was found, once the server said which file it is: none when there is no such file. */
    static Launch found(Launch asked, String output) {
        String file = output.strip();
        boolean there = AppCommands.validPath(file) && AppCommands.sharesPort(file);
        if (asked.sight() == Sight.NO_START && !there) {
            return Launch.of(Sight.NO_START);
        }
        return new Launch(Sight.THERE, there ? file : "", asked.folder(), asked.line(), there ? asked.env() : List.of());
    }

    private static Sight sight(String said) {
        return switch (said.strip()) {
            case "SCRIPT", "PROGRAM", "PACKAGE" -> Sight.THERE;
            case "ABSENT" -> Sight.ABSENT;
            case "CLOSED" -> Sight.CLOSED;
            case "FOLDER" -> Sight.FOLDER;
            case "NO_PACKAGE" -> Sight.NO_PACKAGE;
            default -> Sight.UNKNOWN;
        };
    }

    private static String quoted(String path) {
        if (!AppCommands.validPath(path)) {
            throw new IllegalArgumentException("That path has characters Kubo does not send to a server");
        }
        return ShellQuote.quote(path);
    }
}
