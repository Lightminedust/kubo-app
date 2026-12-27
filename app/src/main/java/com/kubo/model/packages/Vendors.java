package com.kubo.model.packages;

import static com.kubo.i18n.Words.t;

import java.util.List;
import java.util.Locale;

/**
 * Programs whose authors publish them on their own, when the system has none of them or a former version: where each is had and
 * the key it is signed with. What is said here is checked by the server itself before anything of it is kept.
 */
public final class Vendors {

    /**
     * @param packs what is installed of it, the program itself first
     * @param about what it is
     */
    public record Vendor(String name, List<String> packs, String about, SourceDraft source) {

        public Vendor {
            packs = List.copyOf(packs);
        }

        public String host() {
            return new AptSource("", 1, true, "deb", source.uri(), "", "", "", false).host();
        }

        /** Whether these words are about it. */
        public boolean speaksOf(String words) {
            String wanted = words.strip().toLowerCase(Locale.ROOT);
            return wanted.length() > 1 && (name.toLowerCase(Locale.ROOT).contains(wanted) || packs.stream().anyMatch(pack ->
                    pack.contains(wanted)) || about.toLowerCase(Locale.ROOT).contains(wanted));
        }
    }

    private Vendors() {
    }

    /**
     * Those that have something for this system.
     *
     * @param id   "ubuntu" or "debian": they build for these two
     * @param code "noble"
     */
    public static List<Vendor> of(String id, String code) {
        if (code.isEmpty() || !id.equals("ubuntu") && !id.equals("debian")) {
            return List.of();
        }
        return List.of(
                new Vendor("docker", List.of("docker-ce", "docker-ce-cli", "containerd.io", "docker-buildx-plugin", "docker-compose-plugin"),
                        t("Docker Engine, compose"), new SourceDraft("docker", "https://download.docker.com/linux/" + id, code, "stable", "",
                        "https://download.docker.com/linux/" + id + "/gpg")),
                node(26), node(24),
                new Vendor("postgresql", List.of("postgresql"), t("PostgreSQL, every version that is followed"), new SourceDraft("pgdg",
                        "https://apt.postgresql.org/pub/repos/apt", code + "-pgdg", "main", "",
                        "https://www.postgresql.org/media/keys/ACCC4CF8.asc")),
                new Vendor("mongodb", List.of("mongodb-org"), "MongoDB 8.0", new SourceDraft("mongodb-org-8",
                        "https://repo.mongodb.org/apt/" + id, code + "/mongodb-org/8.0", id.equals("ubuntu") ? "multiverse" : "main", "",
                        "https://pgp.mongodb.com/server-8.0.asc")),
                new Vendor("redis", List.of("redis"), "Redis", new SourceDraft("redis", "https://packages.redis.io/deb", code, "main", "",
                        "https://packages.redis.io/keys/deb")),
                new Vendor("nginx", List.of("nginx"), t("nginx, stable"), new SourceDraft("nginx", "https://nginx.org/packages/" + id, code,
                        "nginx", "", "https://nginx.org/keys/nginx_signing.key")),
                new Vendor("caddy", List.of("caddy"), t("Caddy, web server with its own certificates"), new SourceDraft("caddy",
                        "https://dl.cloudsmith.io/public/caddy/stable/deb/debian", "any-version", "main", "",
                        "https://dl.cloudsmith.io/public/caddy/stable/gpg.key")),
                new Vendor("tailscale", List.of("tailscale"), t("Tailscale, private network"), new SourceDraft("tailscale",
                        "https://pkgs.tailscale.com/stable/" + id, code, "main", "", "https://pkgs.tailscale.com/stable/" + id + "/" + code
                        + ".noarmor.gpg")),
                new Vendor("grafana", List.of("grafana"), "Grafana, Loki, Alloy", new SourceDraft("grafana",
                        "https://apt.grafana.com", "stable", "main", "", "https://apt.grafana.com/gpg.key")),
                new Vendor("cloudflared", List.of("cloudflared"), t("Cloudflare tunnel"), new SourceDraft("cloudflared",
                        "https://pkg.cloudflare.com/cloudflared", "any", "main", "", "https://pkg.cloudflare.com/cloudflare-main.gpg")),
                new Vendor("gh", List.of("gh"), t("GitHub on the command line"), new SourceDraft("github-cli", "https://cli.github.com/packages",
                        "stable", "main", "", "https://cli.github.com/packages/githubcli-archive-keyring.gpg")));
    }

    private static Vendor node(int version) {
        return new Vendor("nodejs " + version, List.of("nodejs"), t("Node.js {0}, with npm", version), new SourceDraft("nodesource",
                "https://deb.nodesource.com/node_" + version + ".x", "nodistro", "main", "",
                "https://deb.nodesource.com/gpgkey/nodesource.gpg.key"));
    }

    /** Whether the server fetches from there already. */
    public static boolean known(Vendor vendor, List<AptSource> sources) {
        return sources.stream().anyMatch(source -> source.enabled() && source.uris().stream()
                .anyMatch(uri -> uri.replaceFirst("/+$", "").equals(vendor.source().uri())));
    }
}
