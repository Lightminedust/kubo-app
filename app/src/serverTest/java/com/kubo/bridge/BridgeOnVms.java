package com.kubo.bridge;

import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;

import java.util.List;

/**
 * A WireGuard bridge made, tried and taken away between two real servers, without the screens: the steps Kubo runs,
 * each checked on both servers. Needs two Linux servers that reach each other and an account with sudo without a
 * password on each.
 *
 * <p>Arguments: user@hostA user@hostB password [keep]. With "keep", the bridge stays for the screens to show.
 */
public final class BridgeOnVms {

    private static int failures;

    private BridgeOnVms() {
    }

    public static void main(String[] args) throws Exception {
        SshConnection a = open(args[0], args[2]);
        SshConnection b = open(args[1], args[2]);
        boolean keep = args.length > 3 && args[3].equals("keep");
        BridgeService serviceA = service(a);
        BridgeService serviceB = service(b);
        String nameA = a.target().host();
        String nameB = b.target().host();

        // Whatever an earlier run left is taken away first.
        for (Bridge old : serviceA.read().bridges()) {
            serviceA.remove(old.iface());
        }
        for (Bridge old : serviceB.read().bridges()) {
            serviceB.remove(old.iface());
        }

        BridgeMaker.Side sideA = new BridgeMaker.Side("test1", serviceA, nameA, List.of());
        BridgeMaker.Side sideB = new BridgeMaker.Side("test2", serviceB, nameB, List.of(5432));
        BridgeMaker.Made made = BridgeMaker.make(sideA, sideB, (step, side, ok, detail) ->
                System.out.println((ok ? "[  OK  ] " : "[FAILED] ") + step + " " + side + " " + detail));
        String iface = made.plan().iface();
        check("ping through the bridge", made.fromA().answers() && made.fromB().answers());
        check("5432 of test2 opens through the bridge", Boolean.TRUE.equals(made.fromA().open().get(5432)));
        check("22 of test2 stays shut through the bridge", Boolean.FALSE.equals(made.fromA().guarded().get(22)));
        check("22 of test1 stays shut through the bridge", Boolean.FALSE.equals(made.fromB().guarded().get(22)));

        BridgeRead readA = serviceA.read();
        BridgeRead readB = serviceB.read();
        Bridge onA = readA.bridge(iface);
        Bridge onB = readB.bridge(iface);
        check("test1 knows the bridge", onA != null && onA.peer().equals("test2"));
        check("test2 knows the bridge", onB != null && onB.peer().equals("test1"));
        check("live on test1", onA != null && onA.state(readA.now()) == Bridge.State.LIVE);
        check("live on test2", onB != null && onB.state(readB.now()) == Bridge.State.LIVE);
        check("enabled at boot", onA != null && onA.survivesReboot() && onB != null && onB.survivesReboot());
        check("test2 offers 5432", onB != null && onB.offers().equals(List.of(5432)));
        check("test1 reaches 5432 of test2", onA != null && onA.peerOffers().equals(List.of(5432)));
        check("firewall files there", onA != null && onA.guarded() && onB != null && onB.guarded());
        check("ufw: test1 lets test2's udp in", onA != null && onA.ufwRules().size() == 1
                && onA.ufwRules().get(0).contains("51820/udp") && onA.ufwRules().get(0).contains("10.97.0.96"));
        check("ufw: test2 lets test1's udp in, and 5432 from test1's tunnel address only", onB != null
                && onB.ufwRules().size() == 2 && onB.ufwRules().stream().anyMatch(rule -> rule.contains("5432/tcp")
                && rule.contains("10.200.0.1")));
        check("public keys match", onA != null && onB != null && onA.peerKey().equals(onB.publicKey())
                && onB.peerKey().equals(onA.publicKey()));
        String conf = run(a, "sudo cat /etc/wireguard/" + iface + ".conf");
        check("no private key in the conf", !conf.contains("PrivateKey"));
        check("key file only root reads", run(a, "sudo stat -c %a /etc/wireguard/" + iface + ".key").strip()
                .equals("600"));
        System.out.println(conf);
        System.out.println(run(b, "sudo nft list table inet kubo_wg_" + iface.replace('-', '_')));
        System.out.println(run(b, "sudo ufw status | grep kubo"));

        if (!keep) {
            boolean gone = BridgeMaker.remove(iface, List.of(sideA, sideB), (step, side, ok, detail) ->
                    System.out.println((ok ? "[  OK  ] " : "[FAILED] ") + step + " " + side + " " + detail));
            check("taken away on both", gone);
            check("no interface left", run(a, "ls /sys/class/net").lines().noneMatch(iface::equals)
                    && run(b, "ls /sys/class/net").lines().noneMatch(iface::equals));
            check("no file left", run(a, "sudo ls /etc/wireguard").isBlank() && run(b, "sudo ls /etc/wireguard")
                    .isBlank());
            check("no ufw rule left", !run(a, "sudo ufw status").contains("kubo")
                    && !run(b, "sudo ufw status").contains("kubo"));
            check("no nft table left", !run(a, "sudo nft list tables").contains("kubo")
                    && !run(b, "sudo nft list tables").contains("kubo"));
            check("unit not enabled", !run(a, "systemctl is-enabled wg-quick@" + iface + " 2>&1").contains("enabled"));
        }
        System.out.println(failures == 0 ? "ALL GOOD" : "FAILED: " + failures);
        a.close();
        b.close();
        Runtime.getRuntime().halt(failures == 0 ? 0 : 1);
    }

    private static SshConnection open(String userAtHost, String password) throws Exception {
        String[] parts = userAtHost.split("@", 2);
        return SshConnection.open(new SshTarget(parts[0], parts[1], 22),
                new SshCredentials.Password(password.toCharArray()), hostKey -> true);
    }

    private static BridgeService service(SshConnection connection) {
        return new BridgeService(new RemoteRunner(connection, new CommandService(),
                new RootSession(RootAccess.SUDO_NOPASSWD), CommandService.Origin.MONITOR));
    }

    private static String run(SshConnection connection, String command) {
        try {
            return connection.exec(command).output();
        } catch (Exception e) {
            return "";
        }
    }

    private static void check(String what, boolean ok) {
        System.out.println((ok ? "OK      " : "FAILED  ") + what);
        if (!ok) {
            failures++;
        }
    }
}
