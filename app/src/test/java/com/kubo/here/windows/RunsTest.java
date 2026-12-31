package com.kubo.here.windows;

import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.here.sh.Disk;
import com.kubo.here.sh.Io;
import com.kubo.here.sh.Run;
import com.kubo.here.sh.Shell;
import com.kubo.here.sh.Tool;
import com.kubo.here.sh.World;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the tasks of Windows noted, read back. Nothing is started here. */
class RunsTest {

    private static final long AT = 1_800_000_000_000L;
    /** No program has it: they are multiples of four. */
    private static final long NOBODY = 4_000_000_001L;

    @TempDir
    Path folder;
    private final Run run = new Run();

    @AfterEach
    void end() {
        run.stop();
    }

    private String ask(String script) throws Exception {
        Disk disk = new Disk(Disk.Extra.NONE);
        World world = new World() {
            @Override
            public Disk disk() {
                return disk;
            }

            @Override
            public Tool tool(String name) {
                return name.equals("kubo-runs") ? new Runs(folder)::tell : null;
            }

            @Override
            public String program(String name, String path, String where) {
                return null;
            }

            @Override
            public int start(String program, List<String> args, Call call, boolean alone) {
                return 127;
            }

            @Override
            public Map<String, String> environment() {
                return Map.of("PATH", "/bin");
            }
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        run.beside(() -> new Shell(world, run).whole(Bytes.in(script), new Io(new ByteArrayInputStream(new byte[0]), out, out))).get(20, TimeUnit.SECONDS);
        return out.toString(StandardCharsets.UTF_8);
    }

    private void noted(String name, long at, long pid, String... said) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < said.length; i++) {
            text.append(at + i * 1000L).append('\t').append(said[i]).append("\r\n");
        }
        Files.writeString(folder.resolve(name + "." + at + "." + pid + ".log"), text);
    }

    @Test
    void tellsHowEachRunWent() throws Exception {
        noted("cron-shop", AT, NOBODY, "start", "été", "exit 0");
        noted("cron-shop", AT + 60_000, NOBODY, "start", "no such base", "exit 3");
        noted("cron-shop", AT + 120_000, NOBODY, "start", "cut");
        noted("cron-other", AT, NOBODY, "start", "exit 0");
        Files.writeString(folder.resolve("cron-shop.log"), "of somebody else");
        String first = String.format("%x%08x", AT, NOBODY);
        String second = String.format("%x%08x", AT + 60_000, NOBODY);
        String third = String.format("%x%08x", AT + 120_000, NOBODY);
        assertEquals(List.of("K\tcron-shop\t" + (AT + 120_000) + "000\t" + third + "\tstart",
                "K\tcron-shop\t" + (AT + 62_000) + "000\t" + second + "\texit 3", "K\tcron-shop\t" + (AT + 60_000) + "000\t" + second + "\tstart",
                "K\tcron-shop\t" + (AT + 2_000) + "000\t" + first + "\texit 0", "K\tcron-shop\t" + AT + "000\t" + first + "\tstart"),
                ask("kubo-runs cron-shop").lines().toList());
    }

    @Test
    void tellsWhatOneWrote() throws Exception {
        noted("cron-shop", AT, NOBODY, "start", "été", "exit 0");
        noted("cron-shop", AT + 60_000, NOBODY, "start", "again", "exit 0");
        List<String> first = ask("kubo-runs --lines " + String.format("%x%08x", AT, NOBODY) + " 100").lines().toList();
        assertEquals(3, first.size());
        assertTrue(first.get(1).endsWith(" cron-shop[" + NOBODY + "]: été"), first.get(1));
        assertEquals(2, ask("kubo-runs --lines " + String.format("%x%08x", AT, NOBODY) + " 2").lines().count());
        assertTrue(ask("kubo-runs --since cron-shop " + (AT / 1000 + 1)).contains(": again"));
        assertEquals("", ask("kubo-runs --since cron-shop " + (AT / 1000 + 61)));
        assertTrue(ask("kubo-runs --lines ../../x 5").contains("nothing is kept"));
    }

    @Test
    void stopsNothingItDidNotStart() throws Exception {
        noted("cron-shop", AT, NOBODY, "start");
        assertEquals("0", ask("kubo-runs --stop " + ProcessHandle.current().pid() + "; echo $?").strip());
    }

    @Test
    void writesPathsAsWindowsTakesThem() {
        assertEquals("& 'C:/My jobs/save.ps1' -All", Runs.asWindows("'/C:/My jobs/save.ps1' -All"));
        assertEquals("python D:/jobs/x.py /E:/y".replace("/E:", "E:"), Runs.asWindows("python /D:/jobs/x.py /E:/y"));
        assertEquals("curl https://shop.example.com/C:/x", Runs.asWindows("curl https://shop.example.com/C:/x"));
        assertEquals("Get-Date", Runs.asWindows(" Get-Date "));
    }
}
