package com.kubo.bridge;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

import static com.kubo.i18n.Words.t;

/**
 * One server's side of Kubo's WireGuard bridges, over its SSH session: what it has, and each step that makes or takes
 * away a bridge. Everything runs as root. Methods block: call them off the UI thread.
 */
public final class BridgeService {

    public static final String SCRIPT = load();
    /** What the journal shows for each step, so its lines read as Kubo's bridges. */
    public static final String MARK = "sh -s  # kubo bridge";

    private static final Duration READ = Duration.ofSeconds(30);
    private static final Duration INSTALL = Duration.ofMinutes(4);
    private static final Duration STEP = Duration.ofSeconds(40);
    private static final Pattern IFACE = Pattern.compile("wg-kubo\\d{1,3}");
    private static final Pattern HOST = Pattern.compile("[A-Za-z0-9][A-Za-z0-9.:-]{0,252}");

    /** How a bridge answered when tried from one side. */
    public record Check(String ping, Map<Integer, Boolean> open, Map<Integer, Boolean> guarded, long handshake,
                        long now) {

        public Check {
            open = Map.copyOf(open);
            guarded = Map.copyOf(guarded);
        }

        /** True when the other side answered a ping through the bridge. */
        public boolean answers() {
            return !ping.isEmpty() && !ping.equals("none");
        }
    }

    private final RemoteRunner runner;

    public BridgeService(RemoteRunner runner) {
        this.runner = Objects.requireNonNull(runner, "runner");
    }

    /** True when this server's commands can run as root now. */
    public boolean root() {
        return runner.elevated();
    }

    /** What the server has, and its bridges, read as root. */
    public BridgeRead read() {
        return OnlyReading.of(() -> readNow());
    }

    private BridgeRead readNow() {
        CommandEntry entry = run("kubo_wg_read", READ, "read");
        return BridgeRead.parse(entry.output());
    }

    /**
     * What the server has, read as root when root is on, else as the account: then the firewall and the bridges are
     * said to be closed rather than absent.
     */
    public BridgeRead look() {
        return OnlyReading.of(() -> lookNow());
    }

    private BridgeRead lookNow() {
        if (root()) {
            return read();
        }
        CommandEntry entry = runner.reading(MARK + " read", SCRIPT + "\nkubo_wg_read\n", false, READ).answered();
        if (entry.output().lines().noneMatch(line -> line.equals("END"))) {
            throw new IllegalStateException(problem(entry, t("the server did not finish")));
        }
        return BridgeRead.parse(entry.output());
    }

    /** Installs wireguard-tools from the distribution; true when wg and wg-quick are there afterwards. */
    public boolean install() {
        CommandEntry entry = run("kubo_wg_install", INSTALL, "install");
        return entry.output().lines().anyMatch(line -> line.equals("WG\tyes"));
    }

    /** Makes the interface's key pair if it has none, and gives its public half. */
    public String key(String iface) {
        CommandEntry entry = run("kubo_wg_key " + checked(iface), STEP, "keys");
        return entry.output().lines().filter(line -> line.startsWith("PUBLIC\t")).map(line -> {
            String[] f = line.split("\t");
            return f.length > 2 ? f[2].strip() : "";
        }).filter(key -> !key.isEmpty()).findFirst()
                .orElseThrow(() -> new IllegalStateException(t("no public key came back")));
    }

    /** Writes this side's conf and firewall from the plan. */
    public void write(BridgePlan plan, boolean sideA, String peerKey, String made) {
        CommandEntry entry = runner.reading(MARK + " write", SCRIPT + "\n" + plan.writeScript(sideA, peerKey, made),
                true, STEP);
        if (entry.output().lines().noneMatch(line -> line.equals("WRITTEN\t" + plan.iface()))) {
            throw new IllegalStateException(problem(entry, t("the conf could not be written")));
        }
    }

    /**
     * Opens the firewall to the other side and brings the interface up, now and at every boot.
     *
     * @param peerAddress where the other side's packets come from
     * @param peerTunnel  the other side's address inside the bridge, the only one let in on the offered ports
     */
    public void up(String iface, String peerAddress, int listen, List<Integer> offers, String peerTunnel) {
        String command = "kubo_wg_up " + checked(iface) + " " + host(peerAddress) + " " + listen + " "
                + (offers.isEmpty() ? "''" : BridgePlan.ports(offers)) + " " + host(peerTunnel);
        CommandEntry entry = run(command, STEP, "up");
        if (entry.output().lines().noneMatch(line -> line.equals("UP\t" + iface))) {
            throw new IllegalStateException(problem(entry, t("the interface did not come up")));
        }
    }

    /**
     * Tries the bridge from this side.
     *
     * @param open the ports the other side offers, which should answer
     * @param shut ports it does not offer, which should not
     */
    public Check check(String iface, String peerTunnel, List<Integer> open, List<Integer> shut) {
        String command = "kubo_wg_check " + checked(iface) + " " + host(peerTunnel) + " "
                + (open.isEmpty() ? "''" : BridgePlan.ports(open)) + " "
                + (shut.isEmpty() ? "''" : BridgePlan.ports(shut));
        CommandEntry entry = run(command, Duration.ofSeconds(60), "check");
        String ping = "";
        Map<Integer, Boolean> ports = new LinkedHashMap<>();
        Map<Integer, Boolean> guarded = new LinkedHashMap<>();
        long handshake = 0;
        long now = 0;
        for (String line : entry.output().split("\n")) {
            String[] f = line.split("\t", -1);
            switch (f[0]) {
                case "PING" -> ping = BridgeRead.field(f, 1);
                case "PORT" -> ports.put((int) BridgeRead.number(f, 1), "open".equals(BridgeRead.field(f, 2)));
                case "GUARDED" -> guarded.put((int) BridgeRead.number(f, 1), "open".equals(BridgeRead.field(f, 2)));
                case "HANDSHAKE" -> handshake = Math.max(handshake, BridgeRead.number(f, 3));
                case "NOW" -> now = BridgeRead.number(f, 1);
                default -> {
                    // Other records are not part of a check.
                }
            }
        }
        return new Check(ping, ports, guarded, handshake, now);
    }

    /** Takes this side of the bridge away; true when nothing of it is left. */
    public boolean remove(String iface) {
        CommandEntry entry = run("kubo_wg_remove " + checked(iface), STEP, "remove");
        return entry.output().lines().anyMatch(line -> line.equals("GONE\t" + iface));
    }

    private CommandEntry run(String call, Duration timeout, String step) {
        CommandEntry entry = runner.reading(MARK + " " + step, SCRIPT + "\n" + call + "\n", true, timeout).answered();
        if (entry.output().lines().noneMatch(line -> line.equals("END"))) {
            throw new IllegalStateException(problem(entry, t("the server did not finish")));
        }
        return entry;
    }

    static String checked(String iface) {
        if (iface == null || !IFACE.matcher(iface).matches()) {
            throw new IllegalArgumentException("not a Kubo bridge: " + iface);
        }
        return iface;
    }

    static String host(String host) {
        if (host == null || !HOST.matcher(host).matches()) {
            throw new IllegalArgumentException("not a host: " + host);
        }
        return host;
    }

    private static String problem(CommandEntry entry, String fallback) {
        String error = entry.error() == null ? "" : entry.error().strip();
        return error.isEmpty() ? fallback : error.lines().reduce((a, b) -> b).orElse(fallback);
    }

    private static String load() {
        try (InputStream in = BridgeService.class.getResourceAsStream("bridge.sh")) {
            if (in == null) {
                throw new IllegalStateException("bridge.sh is missing from Kubo");
            }
            // A script written on Windows must still run in bash: no carriage return reaches the server.
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r", "");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
