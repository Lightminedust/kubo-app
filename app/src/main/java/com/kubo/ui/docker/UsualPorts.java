package com.kubo.ui.docker;

import java.util.Locale;
import java.util.Map;

/**
 * The port an image is known to answer on. Only images known by name: a tool that goes with Redis is not Redis, and
 * what is not known is left empty rather than guessed.
 */
final class UsualPorts {

    private static final Map<String, Integer> PORTS = Map.ofEntries(
            Map.entry("nginx", 80), Map.entry("nginx-unprivileged", 8080), Map.entry("httpd", 80),
            Map.entry("caddy", 80), Map.entry("traefik", 80), Map.entry("haproxy", 80), Map.entry("wordpress", 80),
            Map.entry("nextcloud", 80), Map.entry("phpmyadmin", 80), Map.entry("adminer", 8080),
            Map.entry("redis", 6379), Map.entry("redis-stack", 6379), Map.entry("redis-stack-server", 6379),
            Map.entry("valkey", 6379), Map.entry("memcached", 11211),
            Map.entry("postgres", 5432), Map.entry("postgis", 5432), Map.entry("pgvector", 5432),
            Map.entry("timescaledb", 5432), Map.entry("mysql", 3306), Map.entry("mariadb", 3306),
            Map.entry("mongo", 27017), Map.entry("mongodb-community-server", 27017), Map.entry("mongo-express", 8081),
            Map.entry("influxdb", 8086), Map.entry("elasticsearch", 9200), Map.entry("opensearch", 9200),
            Map.entry("kibana", 5601), Map.entry("meilisearch", 7700), Map.entry("rabbitmq", 5672),
            Map.entry("nats", 4222), Map.entry("eclipse-mosquitto", 1883), Map.entry("grafana", 3000),
            Map.entry("prometheus", 9090), Map.entry("uptime-kuma", 3001), Map.entry("ghost", 2368),
            Map.entry("gitea", 3000), Map.entry("n8n", 5678), Map.entry("jenkins", 8080), Map.entry("tomcat", 8080),
            Map.entry("keycloak", 8080), Map.entry("registry", 5000), Map.entry("minio", 9000),
            Map.entry("portainer-ce", 9443), Map.entry("ollama", 11434), Map.entry("vaultwarden", 80));

    private UsualPorts() {
    }

    /** @return 0 when it is not known */
    static int of(String image) {
        String name = image == null ? "" : image.strip().toLowerCase(Locale.ROOT);
        int digest = name.indexOf('@');
        name = digest < 0 ? name : name.substring(0, digest);
        name = name.substring(name.lastIndexOf('/') + 1);
        int tag = name.indexOf(':');
        return PORTS.getOrDefault(tag < 0 ? name : name.substring(0, tag), 0);
    }
}
