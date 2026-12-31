package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.Mount;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Stack.Access;
import com.kubo.model.docker.Stack.Fit;
import com.kubo.model.docker.Stack.Service;
import com.kubo.model.docker.Stack.Tool;
import com.kubo.monitor.parse.Sections;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The Compose commands Kubo runs and the reading of their answers.
 *
 * <p>What a stack is comes from the labels Compose puts on its containers: the file, the folder, who needs whom. What
 * it should be comes from Compose itself, asked for the fingerprint of each service of the file as it is now: the one
 * a container was made from is on its label, so two different ones mean the file changed since. The file's own text,
 * and the values of its variables, never leave the server for this.
 */
public final class ComposeCommands {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String LABEL = "com.docker.compose.";
    private static final Pattern FINGERPRINT = Pattern.compile("^(\\S+)\\s+([0-9a-f]{64})$");
    private static final Pattern UNSET = Pattern.compile("The \\\\?\"([A-Za-z_][A-Za-z0-9_]*)\\\\?\" variable is not set");
    private static final Pattern NAME = Pattern.compile("[a-z0-9][a-z0-9_.-]*");

    /** The file names Compose looks for, in its order. */
    static final List<String> FILE_NAMES = List.of("compose.yaml", "compose.yml", "docker-compose.yml",
            "docker-compose.yaml");

    /** Sets C to what runs Compose here, or to nothing. */
    private static final String TOOL = "if docker compose version >/dev/null 2>&1; then C='docker compose'; "
            + "elif command -v docker-compose >/dev/null 2>&1; then C=docker-compose; else C=; fi";

    /** One line a container: only what a stack is made of, never its variables. */
    private static final String TEMPLATE = "{\"id\":{{json .Id}},\"name\":{{json .Name}},\"image\":{{json .Config.Image}}"
            + ",\"service\":{{json (index .Config.Labels \"" + LABEL + "service\")}}"
            + ",\"oneoff\":{{json (index .Config.Labels \"" + LABEL + "oneoff\")}}"
            + ",\"needs\":{{json (index .Config.Labels \"" + LABEL + "depends_on\")}}"
            + ",\"hash\":{{json (index .Config.Labels \"" + LABEL + "config-hash\")}}"
            + ",\"files\":{{json (index .Config.Labels \"" + LABEL + "project.config_files\")}}"
            + ",\"from\":{{json .Image}},\"mounts\":{{json .Mounts}},\"ports\":{{json .NetworkSettings.Ports}}}";

    /**
     * What is kept of the whole file as Compose understands it, for the services that have no container to say it:
     * their names, images, needs, ports and folders. Never their variables, their labels nor their commands.
     */
    private static final String SHAPE = "awk '/^[^ ]/ { on = ($1 == \"services:\"); s = \"\"; next } !on { next }"
            + " /^  [^ ]/ { s = \"\"; print; next }"
            + " /^    [^ -]/ { s = $1; if (s ~ /^(image|depends_on|ports|volumes):$/) print; next }"
            + " s == \"depends_on:\" && /^      [^ ]/ { print; next }"
            + " s ~ /^(ports|volumes):$/ && /^      (- |  )(mode|type|source|target|published|host_ip|protocol): /'";

    private ComposeCommands() {
    }

    /**
     * Reads one stack whole.
     *
     * @param known where its file is when it may have no container left to say it, or null
     */
    public static String read(String name, Stack known) {
        String files = known == null ? "" : String.join(",", known.files());
        String folder = known == null ? "" : known.folder();
        return "P=" + ShellQuote.quote(name) + "; D=" + ShellQuote.quote(folder) + "; F=" + ShellQuote.quote(files)
                + "; E=\n"
                + TOOL + "\n"
                + "echo '@@tool'; echo \"$C\"\n"
                + "ids=$(docker ps -a -q --no-trunc --filter \"label=" + LABEL + "project=$P\")\n"
                + "echo '@@containers'\n"
                + "if [ -n \"$ids\" ]; then\n"
                + "docker inspect --format " + ShellQuote.quote(TEMPLATE) + " $ids\n"
                + "one=$(echo \"$ids\" | head -n 1)\n"
                // Each program that starts costs a small server a tenth of a second: what one can answer is asked at once.
                + "W=$(docker inspect --format " + ShellQuote.quote(label("working_dir") + "{{\"\\n\"}}" + label("config_files") + "{{\"\\n\"}}"
                + label("environment_file")) + " \"$one\")\n"
                + "D=$(echo \"$W\" | sed -n 1p); F=$(echo \"$W\" | sed -n 2p); E=$(echo \"$W\" | sed -n 3p)\n"
                + "fi\n"
                + "echo '@@where'; printf 'D %s\\nF %s\\nE %s\\n' \"$D\" \"$F\" \"$E\"\n"
                + "echo '@@files'\n"
                + "set --; ok=1; [ -n \"$F\" ] || ok=\n"
                + "old=$IFS; IFS=,\n"
                + "for f in $F; do case $f in /*) ;; *) f=\"$D/$f\" ;; esac\n"
                + "if [ -r \"$f\" ]; then echo \"Y $f\"; else ok=; "
                + "if [ -e \"$f\" ] || LC_ALL=C ls -d -- \"$f\" 2>&1 | grep -q 'ermission denied'; "
                + "then echo \"X $f\"; else echo \"N $f\"; fi; fi\n"
                + "set -- \"$@\" -f \"$f\"; done\n"
                + "for e in $E; do set -- \"$@\" --env-file \"$e\"; done; IFS=$old\n"
                + "if [ -n \"$C\" ] && [ -n \"$ok\" ]; then cd \"$D\" 2>/dev/null\n"
                + "echo '@@print'; COMPOSE_PROFILES='*' $C -p \"$P\" --project-directory \"$D\" \"$@\" config --hash '*' "
                + "2>&1; echo \"exit $?\"\n"
                + "echo '@@services'; $C -p \"$P\" --project-directory \"$D\" \"$@\" config 2>/dev/null | " + SHAPE + "\n"
                + "fi\n"
                + "echo '@@images'\n"
                + "if [ -n \"$ids\" ]; then set -- $(docker inspect --format '{{.Config.Image}}' $ids | sort -u)\n"
                + "G=$(docker image inspect --format '{{.Id}}' \"$@\" 2>/dev/null)\n"
                + "if [ \"$(echo \"$G\" | wc -l)\" -eq $# ] && [ -n \"$G\" ]; then echo \"$G\" | while read -r g; do echo \"$1 $g\"; shift; done\n"
                // One of them is gone from the server: which one is only told by asking for each.
                + "else for i in \"$@\"; do printf '%s ' \"$i\"; docker image inspect --format '{{.Id}}' \"$i\" 2>/dev/null || echo; done; fi; fi\n"
                + "echo '@@end'";
    }

    private static String label(String name) {
        return "{{with index .Config.Labels \"" + LABEL + "project." + name + "\"}}{{.}}{{end}}";
    }

    public static Stack parse(String name, String output) {
        Map<String, String> parts = new LinkedHashMap<>();
        Sections.split(output).forEach((part, lines) -> parts.put(part, String.join("\n", lines)));
        Tool tool = Tool.of(parts.getOrDefault("tool", "").strip());
        String folder = where(parts, "D ");
        List<String> envFiles = split(where(parts, "E "));

        List<String> files = new ArrayList<>();
        Access access = Access.UNKNOWN;
        for (String line : parts.getOrDefault("files", "").split("\\R")) {
            if (line.length() < 3) {
                continue;
            }
            files.add(line.substring(2).strip());
            Access one = switch (line.charAt(0)) {
                case 'Y' -> Access.HERE;
                case 'N' -> Access.ELSEWHERE;
                default -> Access.CLOSED;
            };
            access = access == Access.UNKNOWN || access == Access.HERE ? one : access;
        }

        Print print = Print.parse(parts.getOrDefault("print", ""));
        Map<String, Service> asked = shape(parts.getOrDefault("services", ""));
        Map<String, String> images = new LinkedHashMap<>();
        for (String line : parts.getOrDefault("images", "").split("\\R")) {
            String[] pair = line.strip().split("\\s+");
            if (pair.length == 2) {
                images.put(pair[0], pair[1]);
            }
        }
        Map<String, Made> made = containers(parts.getOrDefault("containers", ""));
        String own = made.values().stream().map(Made::files).filter(one -> !one.isEmpty()).findFirst().orElse("");
        List<Service> services = new ArrayList<>();
        made.forEach((service, one) -> services.add(new Service(service, one.ids(), one.image(), one.madeFrom(),
                one.needs(), one.mounts(), one.ports(), fit(service, one, own, print, images))));
        if (print.read()) {
            asked.values().stream().filter(one -> !made.containsKey(one.name())).forEach(services::add);
        }
        return new Stack(name, folder, files, envFiles, access, tool, inOrder(services), print.problem(),
                print.unset());
    }

    /** The services of the file as Compose understands it, with what each will use once started. */
    private static Map<String, Service> shape(String text) {
        Map<String, List<String>> blocks = new LinkedHashMap<>();
        List<String> block = new ArrayList<>();
        for (String line : text.split("\\R")) {
            if (line.matches("  [^ ].*")) {
                block = new ArrayList<>();
                blocks.put(bare(line.strip().replaceFirst(":.*$", "")), block);
            } else if (!line.isBlank()) {
                block.add(line);
            }
        }
        Map<String, Service> services = new LinkedHashMap<>();
        blocks.forEach((name, lines) -> services.put(name, service(name, lines)));
        return services;
    }

    private static Service service(String name, List<String> lines) {
        String image = "";
        String part = "";
        List<String> needs = new ArrayList<>();
        List<Map<String, String>> ports = new ArrayList<>();
        List<Map<String, String>> mounts = new ArrayList<>();
        for (String line : lines) {
            String text = line.strip();
            String key = text.replaceFirst("^- ", "").replaceFirst(":.*$", "");
            String value = bare(text.replaceFirst("^[^:]*:\\s*", ""));
            if (line.matches("    [^ ].*")) {
                part = key;
                image = key.equals("image") ? value : image;
            } else if (part.equals("depends_on")) {
                needs.add(bare(key));
            } else {
                List<Map<String, String>> list = part.equals("ports") ? ports : mounts;
                if (text.startsWith("- ") || list.isEmpty()) {
                    list.add(new LinkedHashMap<>());
                }
                list.get(list.size() - 1).put(key, value);
            }
        }
        return new Service(name, List.of(), image, "", needs, mounts.stream().filter(one -> one.containsKey("target"))
                .map(one -> new Mount(one.get("type"), one.get("source"), one.get("target"), true)).toList(),
                ports.stream().map(one -> new PortMapping(one.get("host_ip"), number(one.get("published")),
                        number(one.get("target")), one.get("protocol"))).toList(), Fit.ABSENT);
    }

    private static String bare(String value) {
        return value.strip().replaceAll("^[\"']|[\"']$", "");
    }

    /** The first port of a range, or 0 for one Docker picks. */
    private static int number(String port) {
        Matcher digits = Pattern.compile("^(\\d{1,5})").matcher(port == null ? "" : port);
        return digits.find() ? Integer.parseInt(digits.group(1)) : 0;
    }

    private static String where(Map<String, String> parts, String mark) {
        return parts.getOrDefault("where", "").lines().filter(line -> line.startsWith(mark))
                .map(line -> line.substring(mark.length()).strip()).findFirst().orElse("");
    }

    private static Fit fit(String service, Made made, String own, Print print, Map<String, String> images) {
        if (!made.files().isEmpty() && !made.files().equals(own)) {
            return Fit.OTHER_FILE;
        }
        if (!print.read()) {
            return Fit.UNKNOWN;
        }
        String now = print.services().get(service);
        if (now == null) {
            return Fit.DROPPED;
        }
        if (made.hash().isEmpty()) {
            return Fit.UNKNOWN;
        }
        if (!now.equals(made.hash())) {
            return Fit.CHANGED;
        }
        String image = images.getOrDefault(made.image(), "");
        return image.isEmpty() || made.madeFrom().isEmpty() || image.equals(made.madeFrom()) ? Fit.SAME
                : Fit.NEWER_IMAGE;
    }

    /** What Compose printed about the file as it is now. */
    private record Print(boolean read, Map<String, String> services, String problem, List<String> unset) {

        static Print parse(String text) {
            Map<String, String> services = new LinkedHashMap<>();
            Set<String> unset = new LinkedHashSet<>();
            String problem = "";
            boolean good = false;
            for (String raw : text.split("\\R")) {
                String line = raw.strip();
                Matcher print = FINGERPRINT.matcher(line);
                Matcher missing = UNSET.matcher(line);
                if (print.matches()) {
                    services.put(print.group(1), print.group(2));
                } else if (missing.find()) {
                    unset.add(missing.group(1));
                } else if (line.startsWith("exit ")) {
                    good = line.equals("exit 0");
                } else if (!line.isEmpty() && !line.contains("level=warning") && !line.startsWith("WARN")
                        && problem.isEmpty()) {
                    problem = said(line);
                }
            }
            return new Print(good, services, good || text.isBlank() ? "" : problem, List.copyOf(unset));
        }
    }

    /** Compose's own words, without what every one of them opens with. */
    public static String said(String line) {
        String text = line.replaceFirst("^(?i)(error|erreur)( response from daemon)?:\\s*", "");
        Matcher logged = Pattern.compile("msg=\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(text);
        return logged.find() ? logged.group(1).replace("\\\"", "\"") : text;
    }

    /** The containers of one service, put together. */
    private record Made(List<String> ids, String image, String madeFrom, String hash, String files, List<String> needs,
                        List<Mount> mounts, List<PortMapping> ports) {
    }

    private static Map<String, Made> containers(String text) {
        Map<String, Made> made = new LinkedHashMap<>();
        for (String line : text.split("\\R")) {
            if (line.isBlank()) {
                continue;
            }
            JsonNode one;
            try {
                one = MAPPER.readTree(line);
            } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
                continue;
            }
            String service = word(one, "service");
            if (service.isEmpty() || word(one, "oneoff").equalsIgnoreCase("true")) {
                continue;
            }
            List<String> needs = new ArrayList<>();
            for (String need : split(word(one, "needs"))) {
                needs.add(need.split(":")[0]);
            }
            // Not the image Compose wrote on its label: for one built or loaded here, Docker knows it by another id.
            List<PortMapping> ports = DockerCommands.parseInspectPorts(one.path("ports"));
            Made now = new Made(List.of(word(one, "id")), word(one, "image"), word(one, "from"),
                    word(one, "hash"), word(one, "files"), needs, DockerCommands.parseMounts(one.path("mounts")), ports);
            made.merge(service, now, (before, added) -> new Made(joined(before.ids(), added.ids()), before.image(),
                    before.madeFrom(), before.hash().equals(added.hash()) ? before.hash() : "changed", before.files(),
                    before.needs(), before.mounts(), joined(before.ports(), added.ports())));
        }
        return made;
    }

    private static <T> List<T> joined(List<T> before, List<T> added) {
        Set<T> all = new LinkedHashSet<>(before);
        all.addAll(added);
        return List.copyOf(all);
    }

    private static String word(JsonNode node, String key) {
        String text = node.path(key).asText("");
        return text.equals("null") || text.equals("<no value>") ? "" : text;
    }

    private static List<String> split(String text) {
        List<String> words = new ArrayList<>();
        for (String word : text.split(",")) {
            if (!word.isBlank()) {
                words.add(word.strip());
            }
        }
        return List.copyOf(words);
    }

    /**
     * The services so that each stands above the ones it needs, and right above them when it can: what the outside
     * reaches first among equals. A circle, which Compose refuses anyway, is left as it came.
     */
    static List<Service> inOrder(List<Service> services) {
        List<Service> left = new ArrayList<>(services.stream().sorted((a, b) -> {
            int first = Boolean.compare(doors(b), doors(a));
            return first != 0 ? first : a.name().compareTo(b.name());
        }).toList());
        List<Service> laid = new ArrayList<>();
        while (!left.isEmpty()) {
            List<Service> free = left.stream().filter(one -> left.stream().noneMatch(other -> other != one
                    && other.needs().contains(one.name()))).toList();
            Service next = free.isEmpty() ? left.get(0) : laid.reversed().stream().flatMap(above -> free.stream()
                    .filter(one -> above.needs().contains(one.name()))).findFirst().orElse(free.get(0));
            left.remove(next);
            laid.add(next);
        }
        return List.copyOf(laid);
    }

    private static boolean doors(Service service) {
        return service.ports().stream().anyMatch(PortMapping::isPublished);
    }

    // The stacks nobody started

    /**
     * Looks for Compose files next to the stacks that run, and where people keep them. One line a file: its path, and
     * the name it gives itself. Only file names and that one line are read, two folders deep at most.
     */
    public static String asleep(List<String> folders) {
        Set<String> places = new LinkedHashSet<>();
        for (String folder : folders) {
            int slash = folder.lastIndexOf('/');
            if (slash > 0) {
                places.add(folder.substring(0, slash));
            }
        }
        StringBuilder quoted = new StringBuilder();
        for (String place : places) {
            quoted.append(ShellQuote.quote(place)).append(' ');
        }
        return "H=$(getent passwd \"${SUDO_USER:-$(id -un)}\" 2>/dev/null | cut -d: -f6)\n"
                + "for d in " + quoted + "/opt/stacks /opt /srv /srv/stacks /srv/docker /opt/docker \"$H\" \"$H/docker\" "
                + "\"$H/stacks\"; do [ -d \"$d\" ] || continue\n"
                + "for p in \"$d\"/*/; do for n in " + String.join(" ", FILE_NAMES) + "; do\n"
                + "if [ -f \"$p$n\" ]; then printf '%s\\t' \"$p$n\"; "
                + "sed -n 's/^name:[[:space:]]*//p' \"$p$n\" 2>/dev/null | head -n 1 | tr -d '\\042\\047\\n'; echo; break; fi\n"
                + "done; done; done | sort -u | head -n 60";
    }

    /** The stacks of these files that have no container, by name. */
    public static List<Stack> parseAsleep(String output, Set<String> startedFolders) {
        Map<String, Stack> found = new LinkedHashMap<>();
        for (String line : output.split("\\R")) {
            String[] parts = line.split("\t", 2);
            String file = parts[0].strip();
            int slash = file.lastIndexOf('/');
            if (slash <= 0) {
                continue;
            }
            String folder = file.substring(0, slash);
            String given = parts.length > 1 ? parts[1].strip() : "";
            String name = given.isEmpty() || given.contains("$") ? nameOf(folder) : given;
            if (name.isEmpty() || startedFolders.contains(folder)) {
                continue;
            }
            found.putIfAbsent(folder, Stack.asleep(name, folder, List.of(file)));
        }
        return found.values().stream().sorted((a, b) -> a.name().compareTo(b.name())).toList();
    }

    /** The name Compose gives a stack that has none of its own: its folder's, in small letters. */
    static String nameOf(String folder) {
        String base = folder.substring(folder.lastIndexOf('/') + 1).toLowerCase(java.util.Locale.ROOT);
        String kept = base.replaceAll("[^a-z0-9_-]", "").replaceFirst("^[_-]+", "");
        return NAME.matcher(kept).matches() ? kept : "";
    }

    // Acting

    /** What can be asked of a whole stack. */
    public enum Order { APPLY, UPDATE, RESTART, STOP, TAKE_DOWN }

    /**
     * Compose, told which stack and which files.
     *
     * <p>Without a file it can read, Compose still knows a stack by its name, from the labels: enough to restart it,
     * stop it or take it down. It is then run where no Compose file can be picked up by mistake.
     */
    static String compose(Stack stack, boolean byFile) {
        String tool = stack.tool().command() + " -p " + ShellQuote.quote(stack.name());
        if (!byFile) {
            return "cd /proc && " + tool;
        }
        StringBuilder line = new StringBuilder("cd ").append(ShellQuote.quote(stack.folder())).append(" && ")
                .append(tool).append(" --project-directory ").append(ShellQuote.quote(stack.folder()));
        for (String file : stack.files()) {
            line.append(" -f ").append(ShellQuote.quote(file));
        }
        for (String file : stack.envFiles()) {
            line.append(" --env-file ").append(ShellQuote.quote(file));
        }
        return line.toString();
    }

    /** What Compose is called with for a stack whose files are here: their folder first. */
    public static String line(Stack stack) {
        return compose(stack, true);
    }

    /**
     * @throws IllegalArgumentException for what this stack cannot be asked: a file that is not here cannot be applied
     */
    public static String order(Stack stack, Order order) {
        if (stack.tool() == Tool.NONE) {
            throw new IllegalArgumentException("no compose on this server");
        }
        boolean applies = order == Order.APPLY || order == Order.UPDATE;
        if (applies && !stack.canApply()) {
            throw new IllegalArgumentException("the compose file cannot be applied");
        }
        String compose = compose(stack, stack.canApply());
        // What another file started under the same name is not this stack's to remove.
        boolean drops = stack.services().stream().anyMatch(one -> one.fit() == Fit.DROPPED) && !stack.sharesItsName();
        String up = compose + " up -d" + (drops ? " --remove-orphans" : "");
        return switch (order) {
            case APPLY -> up;
            // An image built here has nowhere to be fetched from; older versions do not know how to skip it.
            case UPDATE -> "S=; " + stack.tool().command() + " pull --help 2>/dev/null | grep -q -- --ignore-buildable "
                    + "&& S=--ignore-buildable; " + compose + " pull $S && " + up;
            case RESTART -> compose + " restart";
            case STOP -> compose + " stop";
            case TAKE_DOWN -> compose + " down" + (drops ? " --remove-orphans" : "");
        };
    }

    /**
     * Gives an image its earlier version back under the same name, and starts the stack on it.
     *
     * @param before the image names of the stack, each with the id it had before the update
     */
    public static String goBack(Stack stack, Map<String, String> before) {
        StringBuilder line = new StringBuilder();
        before.forEach((image, id) -> line.append("docker tag ").append(ShellQuote.quote(id)).append(' ')
                .append(ShellQuote.quote(image)).append(" && "));
        return line + order(stack, Order.APPLY);
    }

    /** The last lines of each container of a stack, each with the name of its service in front. */
    public static String logs(Map<String, String> services, int lines) {
        StringBuilder line = new StringBuilder();
        services.forEach((id, service) -> line.append(line.isEmpty() ? "" : "; ").append("docker logs --tail ")
                .append(Math.max(1, lines)).append(" --timestamps ").append(ShellQuote.quote(id))
                .append(" 2>&1 | sed ").append(ShellQuote.quote("s/^/" + service.replaceAll("[^A-Za-z0-9_.-]", "")
                        + " /")));
        return line.toString();
    }

    /** What one line Compose prints while it works says of a service. */
    public record Step(String name, Doing doing) {
    }

    public enum Doing { FETCHING, MAKING, STARTING, STOPPING, REMOVING, WAITING, DONE, FAILED }

    private static final Pattern CONTAINER = Pattern.compile("^\\s*Container\\s+(\\S+)\\s+(\\S+).*$");
    private static final Pattern IMAGE = Pattern.compile(
            "^\\s*(?:Image\\s+)?(\\S+)\\s+(Pulling|Pulled|Skipped|Error)\\b(?! response).*$");

    /**
     * Reads a line such as " Container shop-web-1  Started" or " web Pulling".
     *
     * @return null for a line that says nothing of a service
     */
    public static Step step(String line) {
        Matcher container = CONTAINER.matcher(line);
        if (container.matches()) {
            Doing doing = switch (container.group(2)) {
                case "Creating", "Recreate", "Recreating", "Created", "Recreated" -> Doing.MAKING;
                case "Starting", "Restarting" -> Doing.STARTING;
                case "Stopping", "Killing" -> Doing.STOPPING;
                case "Removing" -> Doing.REMOVING;
                case "Waiting" -> Doing.WAITING;
                case "Started", "Running", "Healthy", "Stopped", "Removed", "Exited" -> Doing.DONE;
                case "Error" -> Doing.FAILED;
                default -> null;
            };
            return doing == null ? null : new Step(container.group(1), doing);
        }
        Matcher image = IMAGE.matcher(line);
        if (image.matches()) {
            return new Step(image.group(1), switch (image.group(2)) {
                case "Pulling" -> Doing.FETCHING;
                case "Error" -> Doing.FAILED;
                default -> Doing.DONE;
            });
        }
        return null;
    }
}
