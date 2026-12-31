package com.kubo.here.windows;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * PowerShell, kept open and asked one thing after another: starting one for each question would cost more than the
 * questions. What it says comes back in one line, whatever the language and the letters of this computer.
 */
final class Power implements AutoCloseable {

    /** What this PowerShell does: reads a script, runs it, says what it gave or why it could not. */
    private static final String LOOP = "$ErrorActionPreference='Stop';$ProgressPreference='SilentlyContinue';$WarningPreference='SilentlyContinue';"
            + "$u=[Text.Encoding]::UTF8;$kuboIn=[Console]::In;$kuboOut=[Console]::Out;"
            + "while($null -ne ($kuboLine=$kuboIn.ReadLine())){"
            + "try{$kuboSaid=@(& ([scriptblock]::Create($u.GetString([Convert]::FromBase64String($kuboLine))))) -join \"`n\";$kuboSign='='}"
            + "catch{$kuboSaid=$_.Exception.Message;$kuboSign='!'};"
            + "$kuboOut.WriteLine($kuboSign+[Convert]::ToBase64String($u.GetBytes([string]$kuboSaid)));$kuboOut.Flush()}";

    private static final int MOST = 4;
    private static final long IDLE = TimeUnit.SECONDS.toNanos(40);
    private static final Map<String, String> SCRIPTS = new HashMap<>();

    /** One PowerShell, asked by one at a time. */
    private static final class Shell {

        private static final String GONE = "";

        private final Process process;
        private final BlockingQueue<String> said = new LinkedBlockingQueue<>();
        private long rested = System.nanoTime();
        /** True once it was given what asks Windows itself, which takes it a moment to make. */
        private boolean native_;

        Shell() throws IOException {
            process = new ProcessBuilder("powershell.exe", "-NoLogo", "-NoProfile", "-NonInteractive", "-Command", LOOP.replace("\"", "\\\""))
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            Thread ear = new Thread(() -> {
                try (BufferedReader from = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.US_ASCII))) {
                    for (String line = from.readLine(); line != null; line = from.readLine()) {
                        if (!line.isEmpty()) {
                            said.add(line);
                        }
                    }
                } catch (IOException ended) {
                    // Told below.
                }
                said.add(GONE);
            }, "kubo-here-power");
            ear.setDaemon(true);
            ear.start();
        }

        String ask(String script, Duration limit) throws IOException, InterruptedException {
            OutputStream to = process.getOutputStream();
            boolean makes = !native_ && script.contains("#native\n");
            String whole = makes ? "Add-Type -TypeDefinition $u.GetString([Convert]::FromBase64String('"
                    + Base64.getEncoder().encodeToString(text("native.cs").getBytes(StandardCharsets.UTF_8)) + "'))\n" + script : script;
            to.write(Base64.getEncoder().encode(whole.getBytes(StandardCharsets.UTF_8)));
            to.write('\n');
            to.flush();
            String line = said.poll(limit.toMillis(), TimeUnit.MILLISECONDS);
            if (line == null) {
                throw new IOException("no answer after " + limit.toSeconds() + " s");
            }
            if (line.equals(GONE)) {
                throw new IOException("PowerShell has ended");
            }
            native_ |= makes;
            String text = new String(Base64.getDecoder().decode(line.substring(1)), StandardCharsets.UTF_8);
            if (line.charAt(0) == '!') {
                throw new Refused(text);
            }
            return text;
        }

        void end() {
            process.destroyForcibly();
        }
    }

    /** What Windows answered instead of doing it. */
    static final class Refused extends IOException {
        Refused(String why) {
            super(why);
        }
    }

    private final Deque<Shell> idle = new ArrayDeque<>();
    private int open;
    private boolean closed;

    /** What a script of Kubo's gives, {@code name} being its file. */
    String read(String name, String... given) throws IOException, InterruptedException {
        return ask(script(name, given), Duration.ofSeconds(40));
    }

    /** The same, for what waits for somebody. */
    String ask(String name, Duration limit, String... given) throws IOException, InterruptedException {
        return ask(script(name, given), limit);
    }

    /** The lines of the same. */
    List<String> lines(String name, String... given) throws IOException, InterruptedException {
        return read(name, given).lines().toList();
    }

    /** A script of Kubo's with {@code $given} holding what it is about, whatever is written in it. */
    private static String script(String name, String... given) throws IOException {
        StringBuilder all = new StringBuilder("$given=@(");
        for (int i = 0; i < given.length; i++) {
            all.append(i == 0 ? "" : ",").append('\'').append(given[i].replaceAll("['\u2018\u2019\u201a\u201b]", "$0$0"))
                    .append('\'');
        }
        return all.append(")\n").append(text(name)).toString();
    }

    private static String text(String name) throws IOException {
        synchronized (SCRIPTS) {
            String known = SCRIPTS.get(name);
            if (known == null) {
                try (InputStream in = Power.class.getResourceAsStream("/com/kubo/here/windows/" + name + (name.contains(".") ? "" : ".ps1"))) {
                    if (in == null) {
                        throw new IOException("no script " + name);
                    }
                    known = new String(in.readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n");
                }
                SCRIPTS.put(name, known);
            }
            return known;
        }
    }

    String ask(String script, Duration limit) throws IOException, InterruptedException {
        Shell shell = take();
        boolean whole = false;
        try {
            String said = shell.ask(script, limit);
            whole = true;
            return said;
        } catch (Refused refused) {
            whole = true;
            throw refused;
        } finally {
            give(shell, whole);
        }
    }

    private synchronized Shell take() throws IOException, InterruptedException {
        while (true) {
            if (closed) {
                throw new IOException("closed");
            }
            while (!idle.isEmpty()) {
                Shell shell = idle.pop();
                if (shell.process.isAlive()) {
                    return shell;
                }
                open--;
            }
            if (open < MOST) {
                open++;
                try {
                    return new Shell();
                } catch (IOException none) {
                    open--;
                    throw none;
                }
            }
            wait();
        }
    }

    private synchronized void give(Shell shell, boolean whole) {
        if (whole && !closed) {
            shell.rested = System.nanoTime();
            idle.push(shell);
            // One stays; the others leave once they have had nothing to do for a while.
            while (idle.size() > 1 && System.nanoTime() - idle.peekLast().rested > IDLE) {
                idle.pollLast().end();
                open--;
            }
        } else {
            shell.end();
            open--;
        }
        notifyAll();
    }

    @Override
    public synchronized void close() {
        closed = true;
        idle.forEach(Shell::end);
        idle.clear();
        notifyAll();
    }
}
