package com.kubo.ui.files;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Two throwaway Debian servers in Docker: web-01, reached from this computer on a free local port, and db-01, on a
 * network of their own, reached from web-01 only. Both have the account deploy, which may use sudo with its password.
 */
final class TwoServers implements AutoCloseable {

    static final String WEB = "kubo-test-web-01";
    static final String DB = "kubo-test-db-01";
    static final String PASSWORD = "kubo-test-pass";
    private static final String IMAGE = "kubo-server-test";
    private static final String NETWORK = "kubo-test-net";

    private final int port;

    private TwoServers(int port) {
        this.port = port;
    }

    /**
     * Builds the image from {@code dockerDir} when needed, starts both servers afresh and puts deploy's sample files
     * on web-01.
     */
    static TwoServers start(Path dockerDir) throws IOException, InterruptedException {
        String version = run(List.of("docker", "version", "--format", "{{.Server.Version}}"), 30);
        if (version.isBlank() || version.startsWith("docker:")) {
            throw new IllegalStateException("Docker is needed for this test and did not answer: " + version.strip());
        }
        removeAll();
        must(List.of("docker", "build", "-q", "-t", IMAGE, dockerDir.toString()), 900);
        must(List.of("docker", "network", "create", NETWORK), 30);
        int port = freePort();
        must(List.of("docker", "run", "-d", "--name", WEB, "--hostname", "web-01", "--network", NETWORK,
                "-p", "127.0.0.1:" + port + ":22", IMAGE), 60);
        must(List.of("docker", "run", "-d", "--name", DB, "--hostname", "db-01", "--network", NETWORK,
                "--network-alias", "db-01", IMAGE), 60);
        TwoServers servers = new TwoServers(port);
        servers.exec(WEB, "cd /home/deploy"
                + " && echo 'quarterly numbers' > report.txt"
                + " && echo 'move me' > notes.txt"
                + " && mkdir -p site/css"
                + " && echo 'site home' > site/index.html"
                + " && echo 'body { margin: 0 }' > site/css/main.css"
                + " && chown -R deploy:deploy /home/deploy");
        servers.waitForSsh();
        return servers;
    }

    /** The local port web-01's sshd answers on. */
    int port() {
        return port;
    }

    /** Runs a shell command as root inside one of the servers; what it printed, both streams together. */
    String exec(String container, String command) {
        try {
            return run(List.of("docker", "exec", container, "sh", "-c", command), 60);
        } catch (IOException | InterruptedException e) {
            return "docker: " + e;
        }
    }

    /** Takes both servers and their network away, unless they are kept to look at. */
    @Override
    public void close() throws IOException, InterruptedException {
        if (!Boolean.getBoolean("kubo.keepServers")) {
            removeAll();
        }
    }

    private void waitForSsh() throws InterruptedException, IOException {
        long until = System.currentTimeMillis() + 60_000;
        while (System.currentTimeMillis() < until) {
            if (banner().startsWith("SSH-") && exec(DB, "pgrep -x sshd").strip().matches("\\d+")) {
                return;
            }
            Thread.sleep(500);
        }
        throw new IllegalStateException("the test servers did not start their ssh server");
    }

    /** The first line web-01's sshd sends, or empty while nothing answers. */
    private String banner() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2_000);
            socket.setSoTimeout(2_000);
            InputStream in = socket.getInputStream();
            byte[] line = new byte[64];
            int read = in.read(line);
            return read <= 0 ? "" : new String(line, 0, read, StandardCharsets.US_ASCII);
        } catch (IOException notYet) {
            return "";
        }
    }

    private static void removeAll() throws IOException, InterruptedException {
        run(List.of("docker", "rm", "-f", WEB, DB), 60);
        run(List.of("docker", "network", "rm", NETWORK), 30);
    }

    private static int freePort() throws IOException {
        try (ServerSocket socket = new ServerSocket(0, 1, java.net.InetAddress.getLoopbackAddress())) {
            return socket.getLocalPort();
        }
    }

    private static void must(List<String> command, int seconds) throws IOException, InterruptedException {
        List<String> said = new ArrayList<>();
        int exit = run(command, seconds, said);
        if (exit != 0) {
            throw new IllegalStateException(String.join(" ", command) + " failed: " + String.join("", said).strip());
        }
    }

    private static String run(List<String> command, int seconds) throws IOException, InterruptedException {
        List<String> said = new ArrayList<>();
        run(command, seconds, said);
        return String.join("", said);
    }

    private static int run(List<String> command, int seconds, List<String> said)
            throws IOException, InterruptedException {
        // Into a file, so a command that hangs is still stopped when its time is up.
        Path output = Files.createTempFile("kubo-docker", ".txt");
        try {
            Process process;
            try {
                process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(output.toFile()).start();
            } catch (IOException noDocker) {
                said.add("docker: " + noDocker.getMessage());
                return -1;
            }
            boolean over = process.waitFor(seconds, TimeUnit.SECONDS);
            if (!over) {
                process.destroyForcibly().waitFor(10, TimeUnit.SECONDS);
            }
            said.add(Files.readString(output, StandardCharsets.UTF_8) + (over ? "" : " (timed out)"));
            return over ? process.exitValue() : -1;
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
