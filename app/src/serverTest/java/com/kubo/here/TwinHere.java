package com.kubo.here;

import com.kubo.command.CommandEntry;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Tool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * The second Kubo that runs what needs an administrator, started here without asking for any right: what it is sent and what
 * comes back are the same. It changes nothing on this computer.
 */
public final class TwinHere {

    private static int passed;
    private static int failed;

    private TwinHere() {
    }

    public static void main(String[] args) throws Exception {
        AtomicReference<Process> started = new AtomicReference<>();
        Local own = Locals.ofThisSystem();
        Local plain = new Local() {
            @Override
            public Tool tool(String name) {
                return own.tool(name);
            }

            @Override
            public Disk.Extra files() {
                return own.files();
            }

            @Override
            public Map<String, String> environment() {
                return own.environment();
            }

            @Override
            public void rise(List<String> command, char[] password) throws IOException {
                started.set(new ProcessBuilder(command).inheritIO().start());
            }

            @Override
            public void close() {
                own.close();
            }
        };
        try (HereConnection line = HereConnection.open()) {
            check("without it, sudo is refused", !line.exec("sudo -n -- /bin/sh -c 'echo in'").success());
            long at = System.nanoTime();
            String why = Twin.ask(plain, null);
            System.out.println("  started in " + (System.nanoTime() - at) / 1_000_000 + " ms");
            check("it is there: " + why, why == null && Twin.there());
            time(line, "echo hello");
            CommandEntry said = line.exec("sudo -n -- /bin/sh -c 'echo \"é $1\"; echo no >&2; exit 7' kubo 'a b'");
            check("what it says, what it complains about and how it ends: " + said.output() + said.error() + said.exitCode(),
                    said.output().equals("é a b\n") && said.error().equals("no\n") && said.exitCode() == 7);
            byte[] much = new byte[5_000_000];
            Arrays.fill(much, (byte) 'x');
            CommandEntry count = line.exec("sudo -n -- /bin/sh -c 'wc -c'", much, Duration.ofSeconds(20));
            check("five million letters are read: " + count.output().strip(), count.output().strip().equals("5000000"));
            CommandEntry back = line.exec("sudo -n -- /bin/sh -c 'head -c 3000000 /dev/zero | tr \"\\0\" y' | wc -c");
            check("three million come back: " + back.output().strip(), back.output().strip().equals("3000000"));
            CommandEntry kept = line.exec("sudo -n -- /bin/sh -c 'read -r a; echo \"$a\"'", "one\ntwo\n".getBytes(StandardCharsets.UTF_8), Duration.ofSeconds(5));
            check("one line of two is read: " + kept.output().strip(), kept.output().equals("one\n"));
            at = System.nanoTime();
            CommandEntry late = line.exec("sudo -n -- /bin/sh -c 'sleep 30; echo late'", null, Duration.ofSeconds(1));
            check("one that lasts is stopped", !late.success() && (System.nanoTime() - at) < 4_000_000_000L);
            time(line, "echo again");
            time(line, "systemctl is-active EventLog");
            Twin.leave();
            Thread.sleep(700);
            check("it ends once the rights are given back", !started.get().isAlive() && !Twin.there());
            check("and sudo is refused again", !line.exec("sudo -n -- /bin/sh -c 'echo in'").success());
        }
        System.out.println("  " + passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }

    private static void time(HereConnection line, String command) {
        long at = System.nanoTime();
        CommandEntry entry = line.exec("sudo -n -- /bin/sh -c '" + command + "'");
        System.out.println("  " + command + ": " + entry.output().strip() + " in " + (System.nanoTime() - at) / 1_000_000 + " ms");
    }

    private static void check(String what, boolean right) {
        System.out.println((right ? "  ok   " : "  FAIL ") + what);
        if (right) {
            passed++;
        } else {
            failed++;
        }
    }
}
