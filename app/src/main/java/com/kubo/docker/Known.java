package com.kubo.docker;

import com.kubo.model.docker.Box;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * What is known of the programs many people run: where they keep their data, the port they answer on, how to ask whether they are well.
 *
 * @param at    the folder that must not be lost, empty for one that keeps nothing
 * @param check the command that asks, empty when there is none for sure
 * @param base  it holds the data of others, who are the only ones to come in
 */
public record Known(String program, int port, String at, String check, boolean base) {

    private static final List<Known> ALL = List.of(
            new Known("postgres", 5432, "/var/lib/postgresql/data", "pg_isready -U ${POSTGRES_USER:-postgres}", true),
            new Known("postgis", 5432, "/var/lib/postgresql/data", "pg_isready -U ${POSTGRES_USER:-postgres}", true),
            new Known("pgvector", 5432, "/var/lib/postgresql/data", "pg_isready -U ${POSTGRES_USER:-postgres}", true),
            new Known("timescaledb", 5432, "/var/lib/postgresql/data", "pg_isready -U ${POSTGRES_USER:-postgres}", true),
            new Known("mysql", 3306, "/var/lib/mysql", "mysqladmin ping -h 127.0.0.1 --silent", true),
            new Known("mariadb", 3306, "/var/lib/mysql", "healthcheck.sh --connect --innodb_initialized", true),
            new Known("mongo", 27017, "/data/db", "mongosh --quiet --eval 'db.adminCommand(\"ping\").ok'", true),
            new Known("redis", 6379, "/data", "redis-cli ping", true),
            new Known("valkey", 6379, "/data", "valkey-cli ping", true),
            new Known("memcached", 11211, "", "", true),
            new Known("rabbitmq", 5672, "/var/lib/rabbitmq", "rabbitmq-diagnostics -q ping", true),
            new Known("elasticsearch", 9200, "/usr/share/elasticsearch/data", "curl -fs localhost:9200/_cluster/health", true),
            new Known("opensearch", 9200, "/usr/share/opensearch/data", "", true),
            new Known("meilisearch", 7700, "/meili_data", "curl -fs localhost:7700/health", true),
            new Known("clickhouse-server", 8123, "/var/lib/clickhouse", "wget -qO- localhost:8123/ping", true),
            new Known("influxdb", 8086, "/var/lib/influxdb2", "influx ping", true),
            new Known("couchdb", 5984, "/opt/couchdb/data", "curl -fs localhost:5984/_up", true),
            new Known("minio", 9000, "/data", "mc ready local", false),
            new Known("kafka", 9092, "/var/lib/kafka/data", "", true),
            new Known("nats", 4222, "", "", true),
            new Known("grafana", 3000, "/var/lib/grafana", "wget -qO- localhost:3000/api/health", false),
            new Known("prometheus", 9090, "/prometheus", "wget -qO- localhost:9090/-/healthy", false),
            new Known("nginx", 80, "", "", false),
            new Known("httpd", 80, "", "", false),
            new Known("caddy", 80, "/data", "", false),
            new Known("traefik", 80, "", "", false),
            new Known("wordpress", 80, "/var/www/html", "", false),
            new Known("n8n", 5678, "/home/node/.n8n", "", false),
            new Known("uptime-kuma", 3001, "/app/data", "", false),
            new Known("gitea", 3000, "/data", "", false),
            new Known("portainer-ce", 9443, "/data", "", false),
            new Known("vaultwarden", 80, "/data", "", false),
            new Known("adminer", 8080, "", "", false),
            new Known("mailpit", 8025, "/data", "", false));

    private static final Set<String> SECRETS = Set.of("password", "passwd", "secret", "token", "private_key", "api_key", "apikey", "master_key",
            "encryption_key",
            "credentials", "passphrase");
    /** An address with a password in it that is written there, and does not come from a variable. */
    private static final Pattern ADDRESS = Pattern.compile("://[^:/@\\s]*:(?!\\$)[^@/\\s]+@");
    private static final Set<String> WEAK = Set.of("postgres", "password", "passw0rd", "pass", "changeme", "change-me", "change_me", "admin", "root",
            "example",
            "secret", "test", "123456", "12345678", "mysql", "mongo", "redis", "minioadmin", "minio", "guest", "user", "default", "supersecret",
            "mypassword");

    /** What is known of the program of an image, or null. */
    public static Known of(String image) {
        String program = Box.program(image).toLowerCase(Locale.ROOT);
        for (Known one : ALL) {
            if (one.program().equals(program)) {
                String tag = Box.tag(image);
                // From its version 18 on, it keeps its data one folder higher and refuses to start with the older place.
                return one.at().equals("/var/lib/postgresql/data") && major(tag) >= 18
                        ? new Known(program, one.port(), "/var/lib/postgresql", one.check(), true)
                        : one;
            }
        }
        return null;
    }

    static int major(String tag) {
        String figure = tag.replaceFirst("^(\\d{1,4}).*$", "$1");
        return figure.matches("\\d{1,4}") ? Integer.parseInt(figure) : 0;
    }

    /** Whether the name of a variable says that it holds a secret. */
    public static boolean secret(String variable) {
        String name = variable.toLowerCase(Locale.ROOT);
        return !name.endsWith("_file") && SECRETS.stream().anyMatch(name::contains);
    }

    /** The same for one whose value is known: one that only says yes or no to something holds none. */
    public static boolean secret(String variable, String value) {
        return secret(variable) && !value.isEmpty() && !value.toLowerCase(Locale.ROOT).matches("yes|no|true|false|on|off|0|1");
    }

    /** Whether a value is not to be read over somebody's shoulder: a secret, or an address with a password in it. */
    public static boolean hidden(String variable, String value) {
        return secret(variable, value) || ADDRESS.matcher(value).find();
    }

    /** One that is in every example, and the first to be tried. */
    static boolean weak(String value) {
        return WEAK.contains(value.toLowerCase(Locale.ROOT));
    }
}
