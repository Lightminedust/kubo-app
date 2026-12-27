package com.kubo.ui.docker;

import java.util.LinkedHashMap;
import java.util.Map;

/** Invented settings of Docker, and invented containers that run with it, for the pictures. */
public final class EngineSample {

    private static final String SET = """
            {
              "log-driver": "json-file",
              "log-opts": {
                "max-size": "10m",
                "max-file": "3"
              },
              "live-restore": true,
              "dns": ["9.9.9.9", "1.1.1.1"],
              "default-address-pools": [
                {"base": "10.20.0.0/16", "size": 24}
              ],
              "storage-driver": "overlay2"
            }
            """;
    private static final String WRONG = """
            {
              "log-drvier": "local",
              "live-restore": "yes",
              "log-opts": {"max-size": "10m", "max-file": 3},
              "registry-mirrors": ["mirror.example.com"],
              "hosts": ["unix:///run/docker.sock", "tcp://0.0.0.0:2375"]
            }
            """;
    private static final String RUNS = """
            26.1.5\tfalse\tinactive
            /blog-web-1\tjson-file\t\t\tunless-stopped
            /blog-db-1\tjson-file\t\t\tunless-stopped
            /shop-web-1\tjson-file\t10m\t3\tunless-stopped
            /shop-api-1\tjson-file\t10m\t3\tunless-stopped
            /shop-api-2\tjson-file\t10m\t3\tunless-stopped
            /shop-worker-1\tjson-file\t\t\talways
            /shop-db-1\tjson-file\t10m\t3\tunless-stopped
            /shop-cache-1\tnone\t\t\tunless-stopped
            /figures-prometheus-1\tjson-file\t\t\tunless-stopped
            /figures-grafana-1\tjson-file\t\t\tunless-stopped
            /figures-node-1\tjournald\t\t\tunless-stopped
            /portainer\tjson-file\t\t\talways
            /kuma\tjson-file\t\t\tno
            @@end
            """;

    private EngineSample() {
    }

    /** Sixty of them, half without a limit. */
    private static String many() {
        StringBuilder all = new StringBuilder("26.1.5\tfalse\tinactive\n");
        for (int i = 0; i < 60; i++) {
            all.append("/shop-part-").append(i).append(i % 2 == 0 ? "-1\tjson-file\t\t\tunless-stopped\n"
                    : "-1\tjson-file\t10m\t3\tunless-stopped\n");
        }
        return all + "@@end\n";
    }

    /** @param which set, wrong, none, or many for the first with sixty containers */
    public static Map<String, String> files(String which) {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("/etc/docker/daemon.json", which.equals("set") || which.equals("many") ? SET : which.equals("wrong") ? WRONG : "");
        all.put("$", which.equals("many") ? many() : RUNS);
        return all;
    }
}
