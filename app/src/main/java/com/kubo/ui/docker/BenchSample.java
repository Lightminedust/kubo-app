package com.kubo.ui.docker;

import com.kubo.docker.Draft;
import com.kubo.docker.Jobs;
import com.kubo.model.docker.Yard;
import java.util.List;
import java.util.Map;

/** The files of invented stacks, for the previews of the workshop. */
public final class BenchSample {

    /** The files of the shop, by their path. */
    public static Map<String, String> files() {
        return Map.of("/srv/shop/compose.yml", SHOP, "/srv/shop/.env", ENV);
    }

    private BenchSample() {
    }

    static Board shop() {
        return Board.of("shop", draft("/srv/shop/compose.yml", SHOP, ENV), YardSample.shop().yard(true), Map.of("cache", "8.12"));
    }

    static Board crowd() {
        StringBuilder text = new StringBuilder(SHOP.substring(0, SHOP.indexOf("networks:\n  front")));
        String[] more = {"mail", "search", "billing", "admin", "stock", "report", "export", "images"};
        for (String one : more) {
            text.append("  ").append(one).append(":\n    image: registry.example.com/shop/").append(one)
                    .append(":1.4\n    restart: unless-stopped\n    networks: [back]\n    environment:\n      DATABASE_URL: postgres://shop:${DB_PASSWORD}@db:5432/")
                    .append(one).append("\n");
        }
        return Board.of("shop", draft("/srv/shop/compose.yml", text + SHOP.substring(SHOP.indexOf("networks:\n  front")), ENV), Yard.EMPTY, Map.of());
    }

    /** One program alone, as most people have. */
    static Board few() {
        return Board.of("notes", draft("/srv/notes/compose.yml", """
                services:
                  notes:
                    image: louislam/uptime-kuma:2.5
                    ports:
                      - "3001:3001"
                    volumes:
                      - ./data:/app/data
                """, null), Yard.EMPTY, Map.of());
    }

    /** Seven programs that are all open on the server, as when one works on them. */
    static Board seven() {
        return Board.of("workbench", draft("/srv/workbench/compose.yml", SEVEN, "TOKEN=8f2c41d07e3b8a65\n"), Yard.EMPTY, Map.of());
    }

    /** Many that have little to do with each other, as on a server at home. */
    static Board home(int many) {
        String[] all = {"proxy|traefik:3.3|443|./proxy", "photos|immich-server:1.124|2283|photos|photos-db", "photos-db|postgres:16.3||photos-data",
                "photos-learning|immich-machine-learning:1.124||models", "files|nextcloud:30.0.4-apache|8080|files|files-db,files-cache",
                "files-db|mariadb:11.4||files-data", "files-cache|redis:7.4-alpine||",
                "films|jellyfin:10.10|8096|/mnt/films,films-config,/mnt/series",
                "home-assistant|home-assistant:2025.1|8123|home-config", "sensors|eclipse-mosquitto:2.0|1883|sensors-config,sensors-data",
                "zigbee|zigbee2mqtt:2.0|8088|zigbee|sensors", "recipes|mealie:2.4|9925|recipes", "notes|memos:0.23|5230|notes",
                "passwords|vaultwarden:1.32|8222|passwords", "papers|paperless-ngx:2.14|8000|papers,./scans|papers-db,papers-queue",
                "papers-db|postgres:16.3||papers-data", "papers-queue|redis:7.4-alpine||", "news|freshrss:1.25|8081|news",
                "watch|uptime-kuma:1.23|3001|watch", "charts|grafana:11.4|3000|charts|numbers", "numbers|prometheus:3.1|9090|numbers|node-exporter",
                "node-exporter|node-exporter:1.8|9100|", "names|pihole:2024.07|53|names", "music|navidrome:0.54|4533|/mnt/music",
                "books|calibre-web:0.6|8083|/mnt/books", "sync|syncthing:1.29|8384|sync", "code|gitea:1.23|3030|code|code-db",
                "code-db|postgres:16.3||code-data", "chat|mattermost:10.3|8065|chat|chat-db", "chat-db|postgres:16.3||chat-data",
                "mail-archive|roundcube:1.6|8025|mail", "tasks|vikunja:0.24|3456|tasks", "links|linkding:1.38|9091|links",
                "budget|actual-server:25.1|5006|budget", "backup|duplicati:2.1|8200|/mnt/backup", "logs|dozzle:8.10|8888|",
                "tunnel|cloudflared:2025.1||", "updates|diun:4.28||", "tools|it-tools:2024.10|8090|", "speed|speedtest:1.0|8765|speed"};
        StringBuilder text = new StringBuilder("services:\n");
        for (int i = 0; i < many; i++) {
            String[] its = all[i].split("\\|", -1);
            text.append("  ").append(its[0]).append(":\n    image: ").append(its[1]).append('\n');
            if (!its[2].isEmpty()) {
                text.append("    ports: [\"").append(its[2]).append(':').append(its[2]).append("\"]\n");
            }
            if (!its[3].isEmpty()) {
                text.append("    volumes:\n");
                for (String one : its[3].split(",")) {
                    text.append("      - ").append(one).append(":/data/").append(one.replaceAll(".*[./]", "")).append('\n');
                }
            }
            if (its.length > 4) {
                text.append("    depends_on: [").append(its[4]).append("]\n    environment:\n");
                for (String one : its[4].split(",")) {
                    text.append("      ").append(one.toUpperCase(java.util.Locale.ROOT).replace('-', '_')).append("_HOST: ").append(one).append('\n');
                }
            }
        }
        return Board.of("home", draft("/srv/home/compose.yml", text.toString(), null), Yard.EMPTY, Map.of());
    }

    static Draft draft(String path, String text, String env) {
        String folder = path.substring(0, path.lastIndexOf('/'));
        return new Draft(List.of(new Jobs.Text(path, text)), new Jobs.Text(folder + "/.env", env));
    }

    private static final String ENV = """
            DB_PASSWORD=8f2c41d07e3b8a65
            SESSION_SECRET=c4d1f0e29b7a83c6
            MAIL_FROM=shop@example.com
            PUBLIC_URL=https://shop.example.com
            """;

    private static final String SEVEN = """
            services:
              site:
                build: ./site
                command: sh -c "npm ci && npm run dev -- --host 0.0.0.0 --port 5173"
                ports: ["5173:5173"]
                volumes:
                  - ./site:/app
                  - site_node_modules:/app/node_modules
                depends_on: [gateway]
              gateway:
                build: .
                ports: ["4000:4000"]
                volumes:
                  - ./gateway:/app
                  - gateway_node_modules:/app/node_modules
                environment:
                  MONGO_URL: mongodb://mongo:27017/work
                  REDIS_URL: redis://redis:6379
                  BACKEND_URL: http://backend:8080
                depends_on: [mongo, redis, minio]
              mongo:
                image: mongo:7
                healthcheck:
                  test: ["CMD-SHELL", "mongosh --quiet --eval 'db.adminCommand({ping: 1}).ok' | grep 1"]
                  interval: 10s
                ports: ["27017:27017"]
                volumes: ["mongo_data:/data/db"]
              redis:
                image: redis:7-alpine
                ports: ["6379:6379"]
                volumes: ["redis_data:/data"]
              minio:
                image: minio/minio:latest
                command: server /data --console-address ":9001"
                ports: ["9000:9000", "9001:9001"]
                volumes: ["minio_data:/data"]
              backend:
                build: ./backend
                ports: ["8080:8080"]
                volumes: ["./backend:/app"]
                environment:
                  MONGO_URL: mongodb://mongo:27017/work
                  REDIS_URL: redis://redis:6379
              mongo-administration:
                image: mongo-express:1.0.2-20-alpine3.19
                ports: ["127.0.0.1:8081:8081"]
                environment:
                  ME_CONFIG_MONGODB_URL: mongodb://mongo:27017
            volumes:
              site_node_modules:
              gateway_node_modules:
              mongo_data:
              redis_data:
              minio_data:
            """;

    static final String SHOP = """
            services:
              web:
                image: nginx:1.27
                restart: unless-stopped
                ports:
                  - "443:443"
                  - "80:80"
                volumes:
                  - ./site:/usr/share/nginx/html
                  - ./nginx.conf:/etc/nginx/conf.d/default.conf:ro
                environment:
                  API_URL: http://api:3000
                networks: [front]
              api:
                image: registry.example.com/shop/api:1.4
                restart: unless-stopped
                ports:
                  - "127.0.0.1:3000:3000"
                environment:
                  DATABASE_URL: postgres://shop:${DB_PASSWORD}@db:5432/shop
                  REDIS_URL: redis://cache:6379
                  SESSION_SECRET: ${SESSION_SECRET}
                  MAIL_FROM: ${MAIL_FROM}
                  STRIPE_KEY: ${STRIPE_KEY}
                volumes:
                  - uploads:/data/uploads
                networks: [front, back]
                depends_on:
                  db:
                    condition: service_healthy
                mem_limit: 1900m
              worker:
                image: registry.example.com/shop/worker:1.4
                restart: unless-stopped
                environment:
                  REDIS_URL: redis://cache:6379
                networks: [front]
              db:
                image: postgres:16.3
                restart: unless-stopped
                environment:
                  POSTGRES_USER: shop
                  POSTGRES_PASSWORD: ${DB_PASSWORD}
                volumes:
                  - pg-data:/var/lib/postgresql/data
                networks: [back]
                mem_limit: 1900m
                healthcheck:
                  test: ["CMD-SHELL", "pg_isready -U shop"]
                  interval: 10s
              cache:
                image: redis:7.4
                restart: unless-stopped
                networks: [back]
            networks:
              front:
              back:
                internal: true
            volumes:
              uploads:
              pg-data:
            """;
}
