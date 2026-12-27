package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ContainerInside;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.Health;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import javafx.scene.paint.Color;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What Docker says, in the language chosen: states, ages, and how a container ended. */
final class DockerWords {

    private static final Pattern AGE = Pattern.compile("(\\d+) (second|minute|hour|day|week|month|year)s? ago");

    private DockerWords() {
    }

    /** Why Docker refused, in its own words. */
    static String problem(CommandEntry entry) {
        String error = entry.error().strip();
        if (!error.isEmpty()) {
            return Parts.lower(error.lines().findFirst().orElse(""));
        }
        return entry.ran() ? t("code {0}", entry.exitCode()) : t("could not run");
    }

    static String containers(int count) {
        return count == 1 ? t("1 container") : t("{0} containers", count);
    }

    static String state(ContainerState state) {
        return switch (state) {
            case RUNNING -> Words.context("container", "running");
            case PAUSED -> Words.context("container", "paused");
            case RESTARTING -> t("restarting");
            case CREATED -> Words.context("container", "never started");
            case EXITED -> Words.context("container", "stopped");
            case DEAD -> Words.context("container", "dead");
            case REMOVING -> t("removing");
            case OTHER -> t("unknown");
        };
    }

    static String health(Health health) {
        return switch (health) {
            case HEALTHY -> Words.context("container", "healthy");
            case UNHEALTHY -> t("no longer answers");
            case STARTING -> t("starting");
            case NONE -> "";
        };
    }

    /** The one word said of a container: its health when it has one, what it does otherwise. */
    static String word(DockerContainer container) {
        return container.state().isRunning() && container.health().isKnown() ? health(container.health())
                : state(container.state());
    }

    static Color colour(DockerContainer container) {
        if (container.health() == Health.UNHEALTHY && container.state().isRunning()) {
            return KuboCard.RED;
        }
        return switch (container.state()) {
            case RUNNING -> container.health() == Health.STARTING ? KuboCard.AMBER : KuboCard.GREEN;
            case RESTARTING, PAUSED, REMOVING -> KuboCard.AMBER;
            case CREATED -> KuboCard.GREY;
            case EXITED -> calm(container) ? KuboCard.GREY : KuboCard.RED;
            case DEAD, OTHER -> KuboCard.RED;
        };
    }

    /** True for one that ended the way it should: by itself, or told to. */
    private static boolean calm(DockerContainer container) {
        return container.status().startsWith("Exited (0)") || container.status().startsWith("Exited (143)");
    }

    /** True for one somebody has to look at. */
    static boolean broken(DockerContainer container) {
        return switch (container.state()) {
            case RESTARTING, DEAD -> true;
            case EXITED -> !calm(container);
            case RUNNING -> container.health() == Health.UNHEALTHY;
            default -> false;
        };
    }

    /**
     * The database an image is, as the screens Kubo has can open it: postgres, mysql or redis; empty for anything
     * else, a tool that goes with a database included.
     */
    static String database(String image) {
        String name = image == null ? "" : image.strip().toLowerCase(Locale.ROOT);
        int digest = name.indexOf('@');
        name = digest < 0 ? name : name.substring(0, digest);
        name = name.substring(name.lastIndexOf('/') + 1);
        int tag = name.indexOf(':');
        name = tag < 0 ? name : name.substring(0, tag);
        return switch (name) {
            case "postgres", "postgis", "pgvector", "timescaledb" -> "postgres";
            case "mysql", "mariadb", "percona-server" -> "mysql";
            case "redis", "redis-stack", "redis-stack-server", "valkey" -> "redis";
            default -> "";
        };
    }

    /** The version of an image, then its other names: only their version when the name before it is the same. */
    static String tags(DockerImage image) {
        StringBuilder all = new StringBuilder(image.tag());
        for (String other : image.others()) {
            String name = Box.bare(other);
            all.append(", ").append(name.equals(image.repository()) ? "" : BoxWords.program(name) + " ").append(Box.tag(other));
        }
        return all.toString();
    }

    /** "7 months ago" as Docker writes it, said in the language chosen. */
    static String age(String written) {
        Matcher match = AGE.matcher(written);
        if (!match.find()) {
            String lower = written.toLowerCase(Locale.ROOT);
            return lower.startsWith("about an hour") ? t("{0} h ago", 1) : lower.startsWith("about a minute")
                    || lower.startsWith("less than") ? t("{0} min ago", 1) : written;
        }
        int count = Integer.parseInt(match.group(1));
        return switch (match.group(2)) {
            case "second" -> t("{0} s ago", count);
            case "minute" -> t("{0} min ago", count);
            case "hour" -> t("{0} h ago", count);
            case "day" -> t("{0} d ago", count);
            case "week" -> count == 1 ? t("1 week ago") : t("{0} weeks ago", count);
            case "month" -> count == 1 ? t("1 month ago") : t("{0} months ago", count);
            default -> count == 1 ? t("1 year ago") : t("{0} years ago", count);
        };
    }

    /** How long since a moment Docker wrote, or empty when it wrote none. */
    static String since(String written) {
        try {
            Duration gone = Duration.between(Instant.parse(written), Instant.now());
            return Parts.duration(Math.max(0, gone.toSeconds()));
        } catch (DateTimeParseException e) {
            return "";
        }
    }

    /** Why it is not running, from the code it ended on. */
    static String ending(ContainerInside inside) {
        if (inside.oomKilled()) {
            return t("out of memory");
        }
        return switch (inside.exitCode()) {
            case 0 -> t("ended by itself");
            case 125 -> t("docker could not run it");
            case 126 -> t("program not allowed to run");
            case 127 -> t("program not found");
            case 137 -> t("killed");
            case 139 -> t("it crashed");
            case 143 -> t("told to stop");
            default -> t("ended on code {0}", inside.exitCode());
        };
    }
}
