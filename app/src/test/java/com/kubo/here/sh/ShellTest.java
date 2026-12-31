package com.kubo.here.sh;

import com.kubo.here.tool.Tools;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The shell of this computer against what the one of an Ubuntu said of the same scripts, each in a folder of its own. */
class ShellTest {

    private record Said(int status, String out, String err) {
    }

    @TempDir
    Path home;
    private final Run run = new Run();

    @AfterEach
    void end() {
        run.stop();
    }

    private Said say(Path where, String script, String given) throws Exception {
        Disk disk = new Disk(Disk.Extra.NONE);
        World world = new World() {
            @Override
            public Disk disk() {
                return disk;
            }

            @Override
            public Tool tool(String name) {
                return Tools.of(name);
            }

            @Override
            public String program(String name, String path, String folder) {
                return null;
            }

            @Override
            public int start(String program, List<String> args, Call call, boolean alone) {
                return 127;
            }

            @Override
            public Map<String, String> environment() {
                return Map.of("HOME", Disk.named(where), "PATH", "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin");
            }
        };
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int status = run.beside(() -> new Shell(world, run).whole(Bytes.in(script),
                new Io(new ByteArrayInputStream(given.getBytes(StandardCharsets.UTF_8)), out, err))).get(20, TimeUnit.SECONDS);
        return new Said(status, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    /** Each part of the file: a name, how the script ended, the script, and what it said. */
    @TestFactory
    Stream<DynamicTest> asOnUbuntu() throws IOException {
        String all;
        try (InputStream file = ShellTest.class.getResourceAsStream("scripts.txt")) {
            all = new String(file.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
        }
        return Stream.of(("\n" + all).split("\n#### ")).skip(1).map(part -> {
            String[] title = part.substring(0, part.indexOf('\n')).split(" ");
            String[] body = part.substring(part.indexOf('\n') + 1).split("(?m)^----$\n?", 2);
            boolean cut = body[1].endsWith("\n%%") || body[1].endsWith("\n%%\n");
            String said = cut ? body[1].replaceFirst("\n%%\n?$", "") : body[1].isEmpty() || body[1].endsWith("\n") ? body[1] : body[1] + "\n";
            return DynamicTest.dynamicTest(title[0], () -> {
                Path own = Files.createDirectory(home.resolve(title[0]));
                Said now = say(own, body[0], "");
                assertEquals(said, now.out(), now.err());
                assertEquals(Integer.parseInt(title[1]), now.status());
            });
        });
    }

    @Test
    void readsWhatItIsGiven() throws Exception {
        assertEquals("2\n", say(home, "grep -c .", "x\ny\n").out());
        Files.writeString(home.resolve("été.txt"), "café\n");
        assertEquals("été.txt café\n", say(home, "for f in *.txt; do echo \"$f $(cat \"$f\")\"; done", "").out());
    }

    @Test
    void saysWhatItHasNot() throws Exception {
        Said said = say(home, "nothing-of-the-kind --now", "");
        assertEquals(127, said.status());
        assertTrue(said.err().contains("nothing-of-the-kind"), said.err());
    }
}
