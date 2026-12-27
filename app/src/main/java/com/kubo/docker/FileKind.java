package com.kubo.docker;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.regex.Pattern;

/** The files Docker and Kubernetes read, told by their name and by what is in them. */
public enum FileKind {

    COMPOSE, DOCKERFILE, DAEMON, KUBERNETES;

    private static final Pattern DOCKER = Pattern.compile("(?i)(dockerfile|containerfile)([._-].+)?|.+\\.(dockerfile|containerfile)");
    private static final Pattern NAMED = Pattern.compile("(?i)(docker-)?compose([._-][\\w.-]+)?\\.ya?ml");
    private static final Pattern YAML = Pattern.compile("(?i).+\\.ya?ml");
    private static final Pattern SERVICES = Pattern.compile("(?m)^services:\\s*(#.*)?$");
    private static final Pattern MADE = Pattern.compile("(?m)^\\s+(image|build|extends):");
    private static final Pattern VERSION = Pattern.compile("(?m)^apiVersion:\\s*\\S");
    private static final Pattern KIND = Pattern.compile("(?m)^kind:\\s*[A-Z]\\w+");
    /** The files Compose completes with the one it finds first. */
    private static final List<String> OVER = List.of("compose.override.yaml", "compose.override.yml", "docker-compose.override.yml",
            "docker-compose.override.yaml");

    /** @return null for a file that is none of them */
    public static FileKind of(String path, String text) {
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (DOCKER.matcher(name).matches() && !name.endsWith(".dockerignore")) {
            return DOCKERFILE;
        }
        if (name.equals("daemon.json") && (path.contains("docker") || text.isBlank() || text.contains("\"log-") || text.contains("\"data-root\""))) {
            return DAEMON;
        }
        if (!YAML.matcher(name).matches()) {
            return null;
        }
        if (VERSION.matcher(text).find() && KIND.matcher(text).find()) {
            return KUBERNETES;
        }
        return NAMED.matcher(name).matches() || SERVICES.matcher(text).find() && MADE.matcher(text).find() ? COMPOSE : null;
    }

    /**
     * The files Compose reads together with one of them, in the order it does, that one included.
     *
     * @param name  of the file
     * @param whole whether each of its services says what it is made of: one that does not is completed by another file
     * @param there the names in its folder
     */
    public static List<String> with(String name, boolean whole, Collection<String> there) {
        String base = ComposeCommands.FILE_NAMES.stream().filter(there::contains).findFirst().orElse(null);
        List<String> all = new ArrayList<>();
        if (name.equals(base)) {
            all.add(name);
            OVER.stream().filter(there::contains).findFirst().ifPresent(all::add);
        } else {
            if (base != null && (OVER.contains(name) || !whole)) {
                all.add(base);
            }
            all.add(name);
        }
        return all;
    }
}
