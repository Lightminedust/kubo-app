package com.kubo.here.windows;

import com.kubo.here.Kept;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Disk;
import com.kubo.here.system.Clock;
import com.kubo.here.system.Unit;
import com.kubo.here.system.Units;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** The services of this Windows, asked about and told what to do as systemd is. */
final class Services extends Units {

    /** What Windows leaves in the place of an exit code when nobody started the service since it is on. */
    private static final int NEVER_STARTED = 1077;

    /**
     * @param unit   what a script calls it, such as {@code Spooler.service}
     * @param status 1 stopped, 2 starting, 3 stopping, 4 running, 7 paused
     * @param start  2 with Windows, 3 when something asks for it, 4 never
     * @param as     the account it runs as, as Windows writes it
     * @param again  how many times it is started again by itself when it falls
     * @param called true when something that happens starts it, a device plugged in or a network found
     */
    record Service(String unit, String name, String display, int status, int start, boolean late, String as, int again, List<String> needs,
                   int type, String path, long pid, int exit, boolean called) {

        /** The account in one word. */
        String account() {
            String bare = as.substring(as.lastIndexOf('\\') + 1).replaceAll("\\s+", "_");
            return bare.isEmpty() || bare.equalsIgnoreCase("LocalSystem") ? "SYSTEM" : Bytes.in(bare);
        }

        boolean failed() {
            return status == 1 && start == 2 && exit != 0 && exit != NEVER_STARTED;
        }

        String active() {
            return switch (status) {
                case 4, 5, 6, 7 -> "active";
                case 2 -> "activating";
                case 3 -> "deactivating";
                default -> failed() ? "failed" : "inactive";
            };
        }

        String sub() {
            return switch (status) {
                case 4 -> "running";
                case 5, 6, 7 -> "paused";
                case 2 -> "start";
                case 3 -> "stop";
                default -> failed() ? "failed" : "dead";
            };
        }

        /** Whether it starts with this computer. */
        String enabled() {
            return switch (start) {
                case 0, 1, 2 -> status == 1 && called && exit == NEVER_STARTED ? "indirect" : "enabled";
                case 4 -> "masked";
                // Most of those of Windows are started by what needs them: they need nobody to come back.
                default -> status == 1 && !called ? "disabled" : "static";
            };
        }

        /** True when it did what it had to and left, as many do that start with Windows. */
        boolean done() {
            return status == 1 && start == 2 && exit == 0;
        }
    }

    private final Windows windows;
    private final Kept<Map<String, Service>> all;
    private final Kept<List<String>> settings;

    Services(Windows windows) {
        super(windows);
        this.windows = windows;
        this.all = new Kept<>(Duration.ofMillis(1500), this::read);
        this.settings = new Kept<>(Duration.ofSeconds(30), () -> windows.power().lines("services"));
    }

    void forget() {
        settings.forget();
        all.forget();
    }

    private Map<String, Service> read() throws IOException, InterruptedException {
        Map<String, String[]> written = new HashMap<>();
        for (String line : settings.get()) {
            String[] part = line.split("\t", -1);
            if (part.length >= 9) {
                written.put(part[0].toLowerCase(Locale.ROOT), part);
            }
        }
        Map<String, Service> units = new LinkedHashMap<>();
        for (String line : windows.power().lines("states")) {
            String[] now = line.split("\t", -1);
            String[] part = now.length < 6 ? null : written.get(now[0].toLowerCase(Locale.ROOT));
            // One with 0x40 and without 0x80 is only the model of those that each account gets.
            if (part == null || (Windows.whole(now[5]) & 0xc0) == 0x40) {
                continue;
            }
            List<String> needs = new ArrayList<>();
            for (String one : part[5].split(" ")) {
                // What starts with a plus is a group of them.
                if (!one.isBlank() && !one.startsWith("+")) {
                    needs.add(called(one));
                }
            }
            Service service = new Service(called(now[0]), now[0], Bytes.in(now[1]), (int) Windows.whole(now[2]), (int) Windows.whole(part[1]), part[2].equals("1"), part[3],
                    (int) Windows.whole(part[4]), needs, (int) Windows.whole(now[5]), part[7].strip(), Windows.whole(now[3]), (int) Windows.whole(now[4]), part[8].equals("1"));
            units.put(service.unit().toLowerCase(Locale.ROOT), service);
        }
        return units;
    }

    private static String called(String name) {
        return Bytes.in(name.replace(' ', '_')) + ".service";
    }

    Map<Long, List<Service>> byProcess() throws IOException, InterruptedException {
        Map<Long, List<Service>> held = new HashMap<>();
        for (Service service : all.get().values()) {
            if (service.pid() > 0) {
                held.computeIfAbsent(service.pid(), key -> new ArrayList<>()).add(service);
            }
        }
        return held;
    }

    Collection<Service> all() throws IOException, InterruptedException {
        return all.get().values();
    }

    Service named(String unit) throws IOException, InterruptedException {
        String whole = unit.endsWith(".service") ? unit : unit + ".service";
        return all.get().get(whole.toLowerCase(Locale.ROOT));
    }

    /** A program as Windows writes it, as a path of a Linux. */
    static String file(String program) {
        String path = open(program.strip());
        return Bytes.in(path.matches("(?i)[a-z]:[\\\\/].*") ? Disk.named(Path.of(path)) : path.replace('\\', '/'));
    }

    /** With the names written between percent signs as what they stand for. */
    private static String open(String path) {
        return Pattern.compile("%([^%]+)%").matcher(path).replaceAll(found -> {
            String held = System.getenv(found.group(1));
            return java.util.regex.Matcher.quoteReplacement(held == null ? found.group() : held);
        });
    }

    // As units

    @Override
    protected Collection<Unit> units() throws IOException, InterruptedException {
        List<Unit> units = new ArrayList<>();
        Map<Long, List<Service>> held = byProcess();
        for (Service one : all.get().values()) {
            units.add(unit(one, held));
        }
        return units;
    }

    @Override
    protected Unit unit(String name) throws IOException, InterruptedException {
        Service one = named(name);
        return one == null ? null : unit(one, byProcess());
    }

    private static Unit unit(Service one, Map<Long, List<Service>> held) {
        String path = one.path();
        String program = path.startsWith("\"") ? path.substring(1, Math.max(1, path.indexOf('"', 1))) : path.split("(?i)(?<=\\.exe)\\s", 2)[0];
        return new Unit(one.unit(), one.display(), one.active(), one.sub(), one.enabled(), one.start() == 2, one.done(), one.again() > 0 ? "on-failure" : "no",
                one.failed(), one.failed() ? one.exit() : 0, one.pid(), one.pid() > 0 && held.getOrDefault(one.pid(), List.of()).size() == 1,
                program.isEmpty() ? "" : Bytes.in(Disk.named(open(program))), Bytes.in(path), one.account(), one.needs());
    }

    @Override
    protected List<Clock> clocks() throws IOException, InterruptedException {
        return windows.jobs().timers().stream().map(Jobs::clock).toList();
    }

    @Override
    protected Clock clock(String unit) throws IOException, InterruptedException {
        Jobs.Job job = windows.jobs().of(unit);
        return job == null ? null : Jobs.clock(job);
    }

    @Override
    protected String act(String verb, String unit, boolean now) throws IOException, InterruptedException {
        Jobs.Job job = windows.jobs().of(unit);
        try {
            if (job != null) {
                return windows.jobs().act(verb, job, unit.endsWith(".timer"), now) ? "" : "not something Windows does with a task";
            }
            windows.power().read("service-do", named(unit).name(), verb, now ? "now" : "");
            return "";
        } catch (Power.Refused refused) {
            return Windows.oneLine(refused.getMessage());
        } finally {
            windows.changed();
        }
    }

    @Override
    protected String leave(boolean again) throws IOException, InterruptedException {
        return Windows.native_("shutdown.exe", again ? "/r" : "/s", "/t", "5");
    }
}
