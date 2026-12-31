package com.kubo.here.windows;

import com.kubo.here.Here;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;
import com.kubo.model.tasks.Kept;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.NotDirectoryException;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What the tasks of Kubo wrote and how they ended. Windows keeps the last end of a task and nothing of what it wrote, and
 * not even that end for one that runs without a window: each run notes both in a file of its own, a line for each thing
 * with its moment.
 */
final class Runs {

    /** As many as the journal of a server is read for. */
    private static final int MOST = 60;
    private static final Pattern FILE = Pattern.compile("(cron-[A-Za-z0-9_-]+)\\.(\\d{10,16})\\.(\\d{1,10})\\.log");
    private static final Pattern STREAM = Pattern.compile("([0-9a-f]{1,16})([0-9a-f]{8})");
    private static final DateTimeFormatter AT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSSxx").withZone(ZoneId.systemDefault());

    /** One run. */
    private record One(Path file, String name, long at, long pid) {

        String stream() {
            return String.format("%x%08x", at, pid);
        }

        /** Each thing it noted: a moment and words. */
        List<String[]> lines() throws IOException {
            List<String[]> all = new ArrayList<>();
            for (String line : new String(Files.readAllBytes(file), StandardCharsets.UTF_8).split("\r?\n")) {
                int tab = line.indexOf('\t');
                if (tab > 0) {
                    all.add(new String[]{line.substring(0, tab), line.substring(tab + 1)});
                }
            }
            return all;
        }

        /** The program that noted it, when it is still there and no other one that was given its number. */
        ProcessHandle alive() {
            return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).filter(one -> one.info().startInstant().map(born -> born.toEpochMilli() <= at + 1000)
                    .orElse(true)).orElse(null);
        }
    }

    private final Path folder;

    Runs(Path folder) {
        this.folder = folder;
    }

    static Path folder() {
        return Path.of(System.getProperty("user.home"), ".kubo", "runs");
    }

    private List<One> all() throws IOException {
        List<One> all = new ArrayList<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "cron-*.log")) {
            for (Path file : files) {
                Matcher one = FILE.matcher(file.getFileName().toString());
                if (one.matches()) {
                    all.add(new One(file, one.group(1), Long.parseLong(one.group(2)), Long.parseLong(one.group(3))));
                }
            }
        } catch (NoSuchFileException | NotDirectoryException none) {
            return all;
        }
        all.sort(Comparator.comparingLong(One::at).reversed());
        return all;
    }

    /**
     * What {@code kubo-runs} answers: the runs of these names, the newest first, as the journal of a server is asked for
     * them; what one of them wrote; and what starts one or ends it.
     */
    int tell(Call call) throws IOException, InterruptedException {
        List<String> given = call.args();
        String first = given.isEmpty() ? "" : given.get(0);
        return switch (first) {
            case "--start" -> start(call, given.get(1));
            case "--stop" -> stop(call, Windows.whole(given.get(1)));
            case "--lines" -> lines(call, given.get(1), (int) Windows.whole(given.get(2)));
            case "--since" -> since(call, given.get(1), Windows.whole(given.get(2)) * 1000);
            default -> list(call, Set.copyOf(given));
        };
    }

    private int list(Call call, Set<String> names) throws IOException {
        Map<String, Integer> met = new java.util.HashMap<>();
        for (One one : all()) {
            int count = names.contains(one.name()) ? met.merge(one.name(), 1, Integer::sum) : MOST + 1;
            if (count > MOST) {
                continue;
            }
            List<String[]> lines = one.lines();
            String[] last = lines.isEmpty() ? new String[]{"", ""} : lines.get(lines.size() - 1);
            boolean ended = last[1].matches("exit \\d+");
            if (ended) {
                call.line("K\t" + one.name() + "\t" + last[0] + "000\t" + one.stream() + "\t" + last[1]);
                if (count == 1 && !last[1].equals("exit 0")) {
                    String words = lines.size() < 3 ? "" : lines.get(lines.size() - 2)[1];
                    call.line("L\t" + one.name() + "\t" + Bytes.in(words.length() > 300 ? words.substring(0, 300) : words));
                }
            } else if (one.alive() != null) {
                call.line("A\t" + one.pid() + " 1 " + one.pid() + " " + Bytes.in(Here.account()).replace(' ', '_') + " " + Math.max(0, (System.currentTimeMillis() - one.at()) / 1000)
                        + " sh -c '" + Kept.AROUND + "' " + one.name() + " .");
            }
            call.line("K\t" + one.name() + "\t" + one.at() + "000\t" + one.stream() + "\tstart");
        }
        return 0;
    }

    private static void write(Call call, One one, int most) throws IOException {
        List<String[]> lines = one.lines();
        for (String[] line : lines.subList(Math.max(0, lines.size() - most), lines.size())) {
            call.line(AT.format(Instant.ofEpochMilli(Windows.whole(line[0]))) + " " + Bytes.in(Here.name()) + " " + one.name() + "[" + one.pid() + "]: " + Bytes.in(line[1]));
        }
    }

    private int lines(Call call, String stream, int most) throws IOException {
        Matcher its = STREAM.matcher(stream);
        for (One one : its.matches() ? all() : List.<One>of()) {
            if (one.stream().equals(stream)) {
                write(call, one, Math.max(1, most));
                return 0;
            }
        }
        return call.fail("nothing is kept of it any more");
    }

    /** The first one from then on. */
    private int since(Call call, String name, long at) throws IOException {
        List<One> all = all();
        Collections.reverse(all);
        for (One one : all) {
            if (one.name().equals(name) && one.at() >= at) {
                write(call, one, 2000);
                return 0;
            }
        }
        return 0;
    }

    /** Starts the line it is given now, away from Kubo: it goes on when Kubo is closed. */
    private static int start(Call call, String name) throws IOException, InterruptedException {
        List<Jobs.Entry> given;
        try {
            given = Jobs.entries(new String(call.in().readAllBytes(), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException wrong) {
            return call.fail(wrong.getMessage());
        }
        if (given.isEmpty() || !name.matches("cron-[A-Za-z0-9_-]+")) {
            return call.fail("nothing to start");
        }
        Jobs.Entry one = given.get(given.size() - 1);
        long now = System.currentTimeMillis() / 1000;
        // Without the console a task is given: that one ends as soon as nobody writes to it, and takes the command along.
        new ProcessBuilder(shell(script(name, one.bare(), one.sets())).split(" ")).directory(Path.of(System.getProperty("user.home")).toFile())
                .redirectErrorStream(true).redirectInput(new java.io.File("NUL")).redirectOutput(ProcessBuilder.Redirect.DISCARD).start();
        call.line(Long.toString(now));
        return 0;
    }

    /** Ends one with all it started, and notes it: 3 when it is still there. */
    private int stop(Call call, long pid) throws IOException, InterruptedException {
        One one = all().stream().filter(run -> run.pid() == pid && run.alive() != null).findFirst().orElse(null);
        if (one == null) {
            return 0;
        }
        ProcessHandle program = one.alive();
        List<ProcessHandle> with = program == null ? List.of() : program.descendants().toList();
        if (program != null) {
            program.destroyForcibly();
        }
        with.forEach(ProcessHandle::destroyForcibly);
        for (int i = 0; i < 40 && one.alive() != null; i++) {
            Thread.sleep(100);
        }
        if (one.alive() != null) {
            return 3;
        }
        Files.write(one.file(), (System.currentTimeMillis() + "\texit " + Kept.STOPPED + "\r\n").getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        return 0;
    }

    // What runs

    /** What a console without a window is told to run a script. */
    static String hidden(String script) {
        return "--headless " + shell(script);
    }

    private static String shell(String script) {
        return "powershell.exe " + told(script);
    }

    /** What PowerShell is given to run it. */
    static String told(String script) {
        return "-NoProfile -NonInteractive -ExecutionPolicy Bypass -EncodedCommand " + coded(script);
    }

    private static String coded(String script) {
        return Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
    }

    /** A command as PowerShell takes it: the paths Kubo shows as those of Windows, and a name in quotes called. */
    static String asWindows(String command) {
        String said = command.strip().replaceAll("(?<![\\w/:.])/([A-Za-z]:)(?=/)", "$1");
        return said.startsWith("'") || said.startsWith("\"") ? "& " + said : said;
    }

    static String sets(Map<String, String> sets) {
        StringBuilder says = new StringBuilder();
        sets.forEach((key, value) -> {
            if (!Set.of("SHELL", "MAILTO", "CRON_TZ", "PATH", "HOME").contains(key)) {
                says.append("$env:").append(key).append(" = '").append(value.replace("'", "''")).append("'; ");
            }
        });
        return says.toString();
    }

    /**
     * The PowerShell that runs a command and notes it. The command has a PowerShell of its own, so that whatever it does,
     * its end is noted; what fails in it is told by a number, which PowerShell keeps for itself otherwise.
     */
    static String script(String name, String command, Map<String, String> sets) {
        String inside = "$ProgressPreference='SilentlyContinue'\n" + asWindows(command)
                + "\nif (-not $?) { exit $(if ($LASTEXITCODE) { $LASTEXITCODE } else { 1 }) }";
        return "$ProgressPreference='SilentlyContinue'\n"
                + "try { [Console]::OutputEncoding=New-Object Text.UTF8Encoding $false } catch { }\n"
                + sets(sets) + "\n"
                + "$d='" + folder().toString().replace("'", "''") + "'\n"
                + "$null=New-Item -ItemType Directory -Force -Path $d\n"
                + "function now { [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds() }\n"
                + "$f=New-Object IO.StreamWriter ([IO.File]::Open(\"$d\\" + name + ".$(now).$PID.log\",'Create','Write','ReadWrite,Delete')),(New-Object Text.UTF8Encoding $false)\n"
                + "$f.AutoFlush=$true\n"
                + "$f.WriteLine(\"$(now)`tstart\")\n"
                + "& powershell.exe -NoLogo -NoProfile -NonInteractive -ExecutionPolicy Bypass -OutputFormat Text -EncodedCommand " + coded(inside)
                + " 2>&1 | ForEach-Object { foreach ($l in \"$_\" -split \"\\r?\\n\") { if ($l.Trim()) { $f.WriteLine(\"$(now)`t$l\") } } }\n"
                + "$c=[BitConverter]::ToUInt32([BitConverter]::GetBytes([int]$LASTEXITCODE),0)\n"
                + "$f.WriteLine(\"$(now)`texit $c\")\n"
                + "$f.Close()\n"
                + "Get-ChildItem -LiteralPath $d -Filter '" + name + ".*.log' | Sort-Object Name -Descending | Select-Object -Skip " + MOST + " | Remove-Item -Force -ErrorAction SilentlyContinue\n"
                + "exit $LASTEXITCODE";
    }
}
