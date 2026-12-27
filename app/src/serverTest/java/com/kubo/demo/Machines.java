package com.kubo.demo;

import com.kubo.connection.Road;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The servers of the filmed demonstrations: three throwaway Multipass machines of this computer, made at the first
 * run, started when a film needs them and put back in order before it. Only what is named {@code kubo-demo-…} is ever
 * touched.
 */
final class Machines {

    enum Machine {
        WEB("web", "web-01.example.com", "web-01", "2G", "14G", "10.0.0.10"),
        DB("db", "db-01.example.com", "db-01", "1G", "8G", "10.0.0.20"),
        HOME("home", "home.example.com", "home", "2500M", "20G", "");

        final String key;
        /** What is typed in Kubo to reach it. */
        final String host;
        /** What it calls itself. */
        final String name;
        private final String memory;
        private final String disk;
        final String inside;

        Machine(String key, String host, String name, String memory, String disk, String inside) {
            this.key = key;
            this.host = host;
            this.name = name;
            this.memory = memory;
            this.disk = disk;
            this.inside = inside;
        }

        String vm() {
            return "kubo-demo-" + key;
        }
    }

    /** Where a machine is on its way to a film. */
    enum State { MAKING, STARTING, DRESSING, READY }

    static final String ACCOUNT = "deploy";
    static final String PASSWORD = "demo-only";

    private final Path folder;
    private final Path hosts;
    private final Map<Machine, String> addresses = new java.util.EnumMap<>(Machine.class);
    /** Told where each machine is. */
    volatile BiConsumer<Machine, State> told = (machine, state) -> { };

    /**
     * @param folder where the scripts are
     * @param hosts  the file this program's names are looked up in, so that example names lead to the machines
     */
    Machines(Path folder, Path hosts) {
        this.folder = folder;
        this.hosts = hosts;
    }

    /** Makes sure these machines run and are dressed, all at once, and that their names lead to them. */
    void up(List<Machine> wanted) throws Exception {
        List<CompletableFuture<String>> coming = new ArrayList<>();
        for (Machine machine : wanted) {
            coming.add(CompletableFuture.supplyAsync(() -> up(machine)));
        }
        for (int i = 0; i < wanted.size(); i++) {
            addresses.put(wanted.get(i), coming.get(i).get(40, TimeUnit.MINUTES));
        }
        List<String> lines = new ArrayList<>();
        addresses.forEach((machine, address) -> lines.add(address + " " + machine.host));
        Files.createDirectories(hosts.getParent());
        lines.add("127.0.0.1 localhost");
        Files.write(hosts, lines);
        Map<String, Road> roads = new HashMap<>();
        addresses.forEach((machine, address) -> {
            // Virtual machines of this computer, said to stand where the servers they play do.
            Road road = Road.to(address);
            roads.put(machine.host, machine == Machine.HOME
                    ? new Road(Road.Kind.HOUSE, road.net(), "", road.own(), address)
                    : new Road(Road.Kind.INTERNET, "", "", road.own(), address));
        });
        Road.pretend(roads);
    }

    private String up(Machine machine) {
        String state = state(machine);
        if (state.isEmpty()) {
            Demo.say("making " + machine.vm() + ", a few minutes, once");
            told.accept(machine, State.MAKING);
            must(1200, "multipass", "launch", "26.04", "--name", machine.vm(), "--cpus", "2", "--memory", machine.memory,
                    "--disk", machine.disk, "--cloud-init", folder.resolve("cloud-init.yaml").toString(), "--timeout",
                    "900");
        } else if (!state.equals("Running")) {
            Demo.say("starting " + machine.vm());
            told.accept(machine, State.STARTING);
            must(300, "multipass", "start", machine.vm());
        }
        return address(machine);
    }

    /** Puts a machine to sleep, as one that is not needed at night; what it was doing is kept. */
    void sleep(Machine machine) {
        must(180, "multipass", "suspend", machine.vm());
    }

    /** Has it come back, which takes the time a real one takes. */
    void wake(Machine machine) {
        must(300, "multipass", "start", machine.vm());
    }

    /**
     * Puts back what the films change on a machine. The first time, it is dressed whole.
     *
     * @param film the one that comes: some of what a machine has only runs for it
     */
    void dress(Machine machine, Film film) {
        long since = System.currentTimeMillis();
        told.accept(machine, State.DRESSING);
        if (!state(machine).equals("Running")) {
            // Left asleep by a film that was stopped.
            wake(machine);
        }
        List<String> files = new ArrayList<>(List.of(machine.key + ".sh"));
        if (machine == Machine.HOME) {
            files.add("smartctl");
        } else if (machine == Machine.WEB) {
            files.add("pictures.py");
        }
        try {
            for (String file : files) {
                // A checkout on Windows may have given it lines a shell does not read.
                Path clean = Files.createTempDirectory("kubo-demo").resolve(file);
                Files.writeString(clean, Files.readString(folder.resolve(file)).replace("\r\n", "\n"));
                must(60, "multipass", "transfer", clean.toString(), machine.vm() + ":/home/ubuntu/" + file);
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
        String put = machine == Machine.HOME ? "cp /home/ubuntu/smartctl /home/deploy/smartctl; " : "";
        must(1800, "multipass", "exec", machine.vm(), "--", "sudo", "bash", "-c",
                "cloud-init status --wait >/dev/null 2>&1; " + put + "bash /home/ubuntu/" + machine.key + ".sh " + film.key);
        told.accept(machine, State.READY);
        Demo.say(machine.name + " is ready, " + (System.currentTimeMillis() - since) / 1000 + " s");
    }

    /** Runs a line as root on a machine. */
    String root(Machine machine, String command) {
        return run(120, "multipass", "exec", machine.vm(), "--", "sudo", "bash", "-c", command);
    }

    void stop(List<Machine> machines) {
        for (Machine machine : machines) {
            if (state(machine).equals("Running")) {
                run(180, "multipass", "stop", machine.vm());
            }
        }
    }

    private static String state(Machine machine) {
        Matcher found = Pattern.compile("State:\\s+(\\S+)").matcher(run(60, "multipass", "info", machine.vm()));
        return found.find() ? found.group(1) : "";
    }

    private static String address(Machine machine) {
        for (int i = 0; i < 60; i++) {
            Matcher found = Pattern.compile("IPv4:\\s+(\\d+\\.\\d+\\.\\d+\\.\\d+)")
                    .matcher(run(60, "multipass", "info", machine.vm()));
            if (found.find() && !found.group(1).startsWith("172.17.")) {
                return found.group(1);
            }
            try {
                Thread.sleep(1_000);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        throw new IllegalStateException(machine.vm() + " has no address");
    }

    private static void must(int seconds, String... command) {
        StringBuilder said = new StringBuilder();
        int exit = run(seconds, said, command);
        if (exit != 0) {
            throw new IllegalStateException(String.join(" ", command) + "\n" + said.toString().strip());
        }
    }

    private static String run(int seconds, String... command) {
        StringBuilder said = new StringBuilder();
        run(seconds, said, command);
        return said.toString();
    }

    private static int run(int seconds, StringBuilder said, String... command) {
        try {
            Path output = Files.createTempFile("kubo-demo", ".txt");
            try {
                Process process = new ProcessBuilder(command).redirectErrorStream(true)
                        .redirectInput(ProcessBuilder.Redirect.PIPE).redirectOutput(output.toFile()).start();
                process.getOutputStream().close();
                boolean over = process.waitFor(seconds, TimeUnit.SECONDS);
                if (!over) {
                    process.destroyForcibly();
                }
                said.append(Files.readString(output, StandardCharsets.UTF_8));
                return over ? process.exitValue() : -1;
            } finally {
                try {
                    Files.deleteIfExists(output);
                } catch (IOException held) {
                    // Windows lets go of it later.
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Multipass is needed for the demonstrations: " + e.getMessage());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return -1;
        }
    }
}
