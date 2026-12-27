package com.kubo.ui.files;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

/**
 * A throwaway server with databases of every kind Kubo reads and a two node k3s beside it, all on this computer's
 * Docker: "kubo-data", reached over SSH, has PostgreSQL and MariaDB installed on it, kubectl, and the machine's
 * docker socket, through which it sees the containers of the lab. What already runs is kept and used.
 */
public final class DataLab {

    public static final int PORT = 2322;
    public static final String PASSWORD = "kubo-test-pass";
    public static final String SERVER = "kubo-data";
    private static final String IMAGE = "kubo-data-test";
    public static final String NETWORK = "kubo-data-net";
    private static final String K3S = "rancher/k3s:v1.31.5-k3s1";
    private static final List<String> CONTAINERS = List.of(SERVER, "shop-db", "wordpress-db", "shop-cache",
            "kubo-k3s-a", "kubo-k3s-b");

    private final Path folder;

    /** @param folder the one with the Dockerfile and the seeds */
    public DataLab(Path folder) {
        this.folder = folder;
    }

    /** The server and its Redis, without the databases that take minutes to be ready. */
    public void cache() throws Exception {
        String version = run(30, "docker", "version", "--format", "{{.Server.Version}}");
        if (version.isBlank()) {
            throw new IllegalStateException("Docker is needed for this test and did not answer");
        }
        if (run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
        run(30, "docker", "network", "create", NETWORK);
        // SYS_PTRACE lets root name the program behind each port, as it can on a real server.
        container(SERVER, "--hostname", "data-01", "--cap-add", "SYS_PTRACE", "-p", "127.0.0.1:" + PORT + ":22",
                "-v", "//var/run/docker.sock:/var/run/docker.sock", IMAGE);
        container("shop-cache", "redis:7-alpine");
        waitFor("sshd", 60, DataLab::answers);
    }

    public void up() throws Exception {
        cache();
        container("shop-db", "-e", "POSTGRES_USER=shop", "-e", "POSTGRES_DB=shop", "-e",
                "POSTGRES_PASSWORD=lab-only", "postgres:17-alpine");
        container("wordpress-db", "-e", "MYSQL_ROOT_PASSWORD=lab-only", "-e", "MYSQL_DATABASE=wordpress",
                "mysql:8.4");
        String shop = Files.readString(folder.resolve("seed/shop.sql"));
        String wordpress = Files.readString(folder.resolve("seed/wordpress.sql"));
        CompletableFuture.allOf(
                CompletableFuture.runAsync(() -> hostPostgres(shop)),
                CompletableFuture.runAsync(() -> hostMaria(wordpress)),
                CompletableFuture.runAsync(() -> containerPostgres(shop)),
                CompletableFuture.runAsync(() -> containerMysql(wordpress))).get(4, TimeUnit.MINUTES);
        again();
    }

    /** Puts back what an earlier run cleaned or dropped: dead rows, an index nobody reads. */
    private static void again() {
        String shop = "create index if not exists orders_status_idx on orders (status, created_at); "
                + "update carts set touched_at = now()";
        run(60, "docker", "exec", "shop-db", "psql", "-U", "shop", "-d", "shop", "-c", shop);
        // Single quotes: double ones inside an argument do not survive the way from Windows to Docker.
        inside("runuser -u postgres -- psql -d shop -c '" + shop + "'");
        String index = "create index status_idx on wp_posts (status)";
        run(60, "docker", "exec", "-e", "MYSQL_PWD=lab-only", "wordpress-db", "mysql", "-uroot", "wordpress", "-e",
                index);
        inside("mariadb wordpress -e '" + index + "'");
    }

    /** A query an application sends, not Kubo: on the server itself, or in its container when it has one. */
    static void query(boolean postgres, String container, String sql) {
        if (container.isEmpty()) {
            inside((postgres ? "runuser -u postgres -- psql -d shop -c '" : "mariadb wordpress -e '") + sql + "'");
        } else if (postgres) {
            run(60, "docker", "exec", container, "psql", "-U", "shop", "-d", "shop", "-c", sql);
        } else {
            run(60, "docker", "exec", "-e", "MYSQL_PWD=lab-only", container, "mysql", "-uroot", "wordpress", "-e", sql);
        }
    }

    /** The two nodes of a small cluster, and a kubectl on the server that reaches it, for root only. */
    public void cluster() throws Exception {
        if (run(30, "docker", "ps", "-q", "--filter", "name=^" + SERVER + "$").isBlank()) {
            up();
        }
        container("kubo-k3s-a", "--hostname", "node-a", "--privileged", "--tmpfs", "/run", "--tmpfs", "/var/run", "-e",
                "K3S_TOKEN=kubo-lab", "-e", "K3S_KUBECONFIG_MODE=644", K3S, "server", "--tls-san", "kubo-k3s-a",
                "--disable", "traefik");
        container("kubo-k3s-b", "--hostname", "node-b", "--privileged", "--tmpfs", "/run", "--tmpfs", "/var/run", "-e",
                "K3S_TOKEN=kubo-lab", "-e", "K3S_URL=https://kubo-k3s-a:6443", K3S);
        waitFor("both nodes", 180, () -> run(30, "docker", "exec", "kubo-k3s-a", "kubectl", "get", "nodes",
                "--no-headers").lines().filter(line -> line.contains(" Ready")).count() == 2);
        String config = run(30, "docker", "exec", "kubo-k3s-a", "cat", "/etc/rancher/k3s/k3s.yaml")
                .replace("127.0.0.1", "kubo-k3s-a");
        feed(config, "docker", "exec", "-i", SERVER, "sh", "-c",
                "mkdir -p /root/.kube && cat > /root/.kube/config && chmod 600 /root/.kube/config");
        feed(Files.readString(folder.resolve("seed/cluster.yaml")), "docker", "exec", "-i", SERVER, "kubectl", "apply",
                "-f", "-");
        waitFor("the pods of the shop", 180, () -> run(30, "docker", "exec", SERVER, "kubectl", "-n", "shop", "get",
                "deployment", "shop-api", "-o", "jsonpath={.status.readyReplicas}").strip().equals("3"));
    }

    public void down() throws Exception {
        List<String> remove = new ArrayList<>(List.of("docker", "rm", "-f", "-v"));
        remove.addAll(CONTAINERS);
        run(120, remove.toArray(String[]::new));
        run(30, "docker", "network", "rm", NETWORK);
    }

    public static void container(String name, String... rest) throws Exception {
        String state = run(30, "docker", "ps", "-a", "--filter", "name=^" + name + "$", "--format", "{{.State}}")
                .strip();
        if (state.equals("running")) {
            return;
        }
        if (!state.isEmpty()) {
            must(60, "docker", "start", name);
            return;
        }
        List<String> command = new ArrayList<>(List.of("docker", "run", "-d", "--name", name, "--network", NETWORK));
        command.addAll(List.of(rest));
        must(900, command.toArray(String[]::new));
    }

    private static void hostPostgres(String seed) {
        String psql = "runuser -u postgres -- psql -X -q -v ON_ERROR_STOP=1 -d ";
        waitFor("postgres on the server", 60, () -> inside("runuser -u postgres -- pg_isready").contains("accepting"));
        if (!inside("runuser -u postgres -- psql -lqt").contains("shop")) {
            inside("runuser -u postgres -- createdb shop");
            feed(seed, "docker", "exec", "-i", SERVER, "sh", "-c", psql + "shop");
        }
    }

    private static void hostMaria(String seed) {
        waitFor("mariadb on the server", 60, () -> inside("mariadb-admin ping").contains("alive"));
        if (!inside("mariadb -N -e 'show databases'").contains("wordpress")) {
            feed(seed, "docker", "exec", "-i", SERVER, "mariadb");
        }
    }

    private static void containerPostgres(String seed) {
        waitFor("shop-db", 60, () -> run(30, "docker", "exec", "shop-db", "psql", "-U", "shop", "-d", "shop", "-Atc",
                "select 1").strip().equals("1"));
        if (!run(30, "docker", "exec", "shop-db", "psql", "-U", "shop", "-d", "shop", "-Atc", "\\dt")
                .contains("orders")) {
            feed(seed, "docker", "exec", "-i", "shop-db", "psql", "-X", "-q", "-v", "ON_ERROR_STOP=1", "-U", "shop",
                    "-d", "shop");
        }
    }

    private static void containerMysql(String seed) {
        String[] tables = {"docker", "exec", "-e", "MYSQL_PWD=lab-only", "wordpress-db", "mysql", "-h127.0.0.1",
                "-uroot", "-N", "-e", "select 'up'; show tables from wordpress"};
        waitFor("wordpress-db", 120, () -> run(30, tables).contains("up"));
        if (!run(30, tables).contains("wp_posts")) {
            feed(seed, "docker", "exec", "-i", "-e", "MYSQL_PWD=lab-only", "wordpress-db", "mysql", "-uroot");
        }
    }

    public static String inside(String command) {
        return run(60, "docker", "exec", SERVER, "sh", "-c", command);
    }

    private static boolean answers() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", PORT), 2_000);
            socket.setSoTimeout(2_000);
            return new String(socket.getInputStream().readNBytes(4), StandardCharsets.US_ASCII).equals("SSH-");
        } catch (IOException notYet) {
            return false;
        }
    }

    public static void waitFor(String what, int seconds, BooleanSupplier ready) {
        long until = System.currentTimeMillis() + seconds * 1_000L;
        while (System.currentTimeMillis() < until) {
            if (ready.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(700);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException(what + " did not come up");
    }

    /** Starts a docker command that goes on by itself, such as a client holding a lock. */
    public static Process start(String... command) {
        try {
            return new ProcessBuilder(command).redirectErrorStream(true)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void feed(String input, String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            CompletableFuture<String> said = CompletableFuture.supplyAsync(() -> read(process));
            try (var in = process.getOutputStream()) {
                in.write(input.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
            }
            if (!process.waitFor(180, TimeUnit.SECONDS) || process.exitValue() != 0) {
                process.destroyForcibly();
                throw new IllegalStateException(command[command.length - 1] + ": " + said.join());
            }
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }

    public static void must(int seconds, String... command) throws Exception {
        Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
        String said = read(process);
        if (!process.waitFor(seconds, TimeUnit.SECONDS) || process.exitValue() != 0) {
            throw new IllegalStateException(String.join(" ", command) + ": " + said);
        }
    }

    public static String run(int seconds, String... command) {
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String said = read(process);
            process.waitFor(seconds, TimeUnit.SECONDS);
            return said;
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "";
        }
    }

    private static String read(Process process) {
        try {
            return new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return e.toString();
        }
    }
}
