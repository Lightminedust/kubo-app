package com.kubo.model.docker;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/** One container: what Docker lists of it, with what it takes, and all that is known beside. */
public record Box(DockerContainer container, BoxFacts facts) {

    /** What it needs to be told how to end, and what a signal ends it with. */
    private static final Set<Integer> TOLD = Set.of(0, 130, 137, 143);

    private static final Set<String> DATABASES = Set.of("postgres", "postgis", "pgvector", "timescaledb", "mysql", "mariadb",
            "percona-server", "redis", "redis-stack", "redis-stack-server", "valkey", "mongo", "mongodb", "elasticsearch", "opensearch",
            "memcached", "couchdb", "cassandra", "clickhouse-server", "influxdb", "neo4j", "rabbitmq", "meilisearch", "mssql");

    /** One known only from the list: it went before the rest was read. */
    public static BoxFacts unknown(DockerContainer container) {
        return new BoxFacts(container.id(), container.name(), 0, container.image(), "", "",
                new BoxFacts.Place(container.project(), container.service(), "", List.of(), List.of(), false),
                new BoxFacts.Life(null, null, null, 0, false, "", 0, 0, "", ""), new BoxFacts.Rights(0, 0, false, "", ""), List.of(),
                List.of(), container.ports(), 0, new BoxFacts.Log("", "", "", ""));
    }

    public String id() {
        return container.id();
    }

    public String name() {
        return container.name();
    }

    /** What people call it: its service in its stack, its own name otherwise. */
    public String called() {
        return container.shortName();
    }

    public String stack() {
        return container.project();
    }

    public boolean runs() {
        return container.state().isRunning();
    }

    /** It is there and nothing is wrong with it. */
    public boolean well() {
        return runs() && container.health() != Health.UNHEALTHY;
    }

    /** It ended by itself with an error, or for want of memory, or does nothing but start again. */
    public boolean broken() {
        return switch (container.state()) {
            case RESTARTING, DEAD -> true;
            case EXITED -> facts.life().outOfMemory() || !facts.life().error().isEmpty() || !TOLD.contains(facts.life().exitCode());
            case RUNNING -> container.health() == Health.UNHEALTHY;
            default -> false;
        };
    }

    /** It ended the way it should: somebody stopped it, or it had done what it was for. */
    public boolean asleep() {
        return !runs() && !broken() && container.state() != ContainerState.PAUSED;
    }

    /** What it takes of the memory now, 0 when that is not known. */
    public long memory() {
        return container.stats() == null ? 0 : container.stats().memUsedBytes();
    }

    /** How much of its cores it keeps busy, 1 for a whole one; negative when that is not known. */
    public double cores() {
        return container.stats() == null || Double.isNaN(container.stats().cpuPercent()) ? -1 : container.stats().cpuPercent() / 100;
    }

    /** The last word of the name of its image: "postgres" for docker.io/library/postgres:16.3. */
    public String program() {
        return program(facts.image().isEmpty() ? container.image() : facts.image());
    }

    public static String program(String image) {
        String name = bare(image).toLowerCase(Locale.ROOT);
        return name.substring(name.lastIndexOf('/') + 1);
    }

    /** An image without its tag nor its digest. */
    public static String bare(String image) {
        int digest = image.indexOf('@');
        String name = digest < 0 ? image : image.substring(0, digest);
        int tag = name.lastIndexOf(':');
        return tag > name.lastIndexOf('/') ? name.substring(0, tag) : name;
    }

    /** The tag of an image, "latest" when it has none, empty for one told by its digest alone. */
    public static String tag(String image) {
        int digest = image.indexOf('@');
        String name = digest < 0 ? image : image.substring(0, digest);
        int tag = name.lastIndexOf(':');
        return tag > name.lastIndexOf('/') ? name.substring(tag + 1) : digest < 0 && !image.startsWith("sha256:") ? "latest" : "";
    }

    /** Its version: its tag when that is one, else what the image says it is, else its tag all the same. */
    public String version() {
        String tag = tag(facts.image());
        return tag.matches(".*\\d.*") || facts.version().isEmpty() ? tag : facts.version();
    }

    /** It keeps the data of others. */
    public boolean database() {
        return DATABASES.contains(program());
    }

    /** The ports somebody can reach from outside of Docker, each once. */
    public List<PortMapping> doors() {
        return container.ports().stream().filter(PortMapping::isPublished).toList();
    }

    /** The volumes and folders it may write in, without what is only there to talk to the server. */
    public List<Mount> data() {
        return facts.mounts().stream().filter(mount -> mount.isVolume() || mount.isBind() && !mount.isPlumbing()).toList();
    }
}
