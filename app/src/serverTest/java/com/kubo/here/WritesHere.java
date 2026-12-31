package com.kubo.here;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.model.packages.HomeProgram;
import com.kubo.model.services.Action;
import com.kubo.model.tasks.CronSource;
import com.kubo.model.tasks.Kept;
import com.kubo.model.tasks.Run;
import com.kubo.model.tasks.Task;
import com.kubo.model.tasks.TasksReport;
import com.kubo.network.NetworkService;
import com.kubo.packages.HomeKeeper;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.services.ServiceControl;
import com.kubo.tasks.TaskService;
import com.kubo.tasks.Trace;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * What Kubo changes on the Windows it runs on, looked at with the programs of Windows and put back as it was: a task and
 * a small program without rights, then a rule of the firewall and a service once Windows asked its owner.
 *
 * <p>For somebody who is in front of the computer and agreed: it is not run with the others.
 * Its arguments are where to write, and which parts, with commas: task, program, wall, services.
 */
public final class WritesHere {

    private static final int PORT = 47123;
    private static final String AWAY = "192.0.2.10";
    private static final String PROGRAM = "jqlang.jq";
    /** Runs, stopped by nobody and holds nothing: it follows files that move between disks. */
    private static final String RUNS = "TrkWks";
    /** Stopped, and started by hand. */
    private static final String RESTS = "WalletService";

    private static int passed;
    private static int failed;

    private WritesHere() {
    }

    public static void main(String[] args) throws Exception {
        List<String> parts = List.of((args.length > 1 ? args[1] : "").split(","));
        Path folder = Files.createDirectories(Path.of(args[0]).toAbsolutePath());
        try (HereConnection line = HereConnection.open()) {
            if (parts.contains("task")) {
                task(line, folder);
            }
            if (parts.contains("program")) {
                program(line);
            }
            if (parts.contains("wall") || parts.contains("services")) {
                asked(line, parts);
            }
        }
        System.out.println("  " + passed + " passed, " + failed + " failed");
        System.exit(failed == 0 ? 0 : 1);
    }

    // Without rights

    private static void task(HereConnection line, Path folder) throws Exception {
        Path proof = folder.resolve("proof é.txt");
        TaskService tasks = new TaskService(line, new CommandService(), new Privilege(RootAccess.SYSTEM_ASKS));
        String me = Here.account();
        String left = "";
        String text = "0 3 * * * Set-Content -Encoding utf8 -LiteralPath '" + proof + "' -Value 'done 100\\%'\n";
        try {
            CommandEntry written = tasks.write(new CronSource(CronSource.Kind.USER, me, ""), text, me);
            check("a line is written: " + told(written), written.success());
            String seen = windows("Get-ScheduledTask -TaskPath '\\Kubo\\' | ForEach-Object { $_.TaskName + ' ' + $_.State + ' ' + $_.Triggers[0].StartBoundary }");
            check("Windows has it: " + seen, seen.startsWith("kubo-") && seen.contains("Ready") && seen.endsWith("T03:00:00"));
            TasksReport report = tasks.read();
            Task mine = Task.of(report).stream().filter(one -> one.command().contains("proof")).findFirst().orElse(null);
            check("Kubo reads it back: " + (mine == null ? null : mine.title()), mine != null);
            if (mine != null) {
                Instant since = tasks.start(mine, report);
                check("it runs when told: " + since, wait(20, () -> Files.exists(proof)));
                Thread.sleep(1_500);
                check("and did its work", Files.exists(proof) && Files.readString(proof).replace("\ufeff", "").strip().equals("done 100%"));
                TasksReport after = tasks.look(tasks.read());
                Task again = Task.of(after).stream().filter(one -> one.command().contains("proof")).findFirst().orElseThrow();
                Run last = again.runs().isEmpty() ? null : again.runs().get(again.runs().size() - 1);
                check("how it went is known, as Kubo started it: " + last, last != null && last.result() == Run.Result.OK);
            }
            kept(line, tasks, me, text);
            // Set aside, as the button of the screen does: the line stays, behind a sign.
            String aside = "# " + text;
            CommandEntry held = tasks.write(new CronSource(CronSource.Kind.USER, me, text), aside, me);
            check("set aside, Windows has none left: " + told(held), held.success() && none());
            CommandEntry back = tasks.write(new CronSource(CronSource.Kind.USER, me, aside), text, me);
            check("and it comes back: " + told(back), back.success() && !none());
            CommandEntry gone = tasks.write(new CronSource(CronSource.Kind.USER, me, text), "", me);
            check("taken out, nothing is left: " + told(gone), gone.success() && none());
        } finally {
            left = windows("$s = New-Object -ComObject Schedule.Service; $s.Connect(); try { $s.GetFolder('Kubo').Name } catch { 'none' }");
            windows("Get-ScheduledTask -TaskPath '\\Kubo\\' -ErrorAction SilentlyContinue | Where-Object TaskName -like 'kubo-*' | Unregister-ScheduledTask -Confirm:$false;"
                    + " $s = New-Object -ComObject Schedule.Service; $s.Connect(); try { if ($s.GetFolder('Kubo').GetTasks(1).Count -eq 0) { $s.GetFolder('\\').DeleteFolder('Kubo', 0) } } catch { }");
            Files.deleteIfExists(proof);
        }
        check("its folder went with the last one: " + left, left.equals("none"));
    }

    /** Lines whose runs are kept: one that Windows starts and that goes wrong, one that Kubo starts and stops. */
    private static void kept(HereConnection line, TaskService tasks, String me, String text) throws Exception {
        String wrong = "0 4 * * * " + Kept.wrap("cron-wrong", "Write-Output 'fait é'; cmd /c 'echo no such base 1>&2 & exit 3'") + "\n";
        String slow = "0 5 * * * " + Kept.wrap("cron-slow", "Write-Output 'here'; Start-Sleep 90; Write-Output 'late'") + "\n";
        CommandEntry two = tasks.write(new CronSource(CronSource.Kind.USER, me, text), text + wrong + slow, me);
        check("two more are written: " + told(two), two.success());
        TasksReport report = tasks.read();
        check("their runs can be kept", report.host().keeps());
        windows("Get-ScheduledTask -TaskPath '\\Kubo\\' | Where-Object { $_.Description -like '0 4*' } | Start-ScheduledTask");
        Run[] run = new Run[1];
        check("one that Windows started went wrong, and it is known", wait(30, () -> {
            run[0] = last(tasks, "wrong");
            return run[0] != null && run[0].result() == Run.Result.FAILED;
        }));
        System.out.println("        " + run[0]);
        check("with its number", run[0] != null && run[0].code() == 3);
        Task task = named(tasks, "wrong");
        Trace trace = tasks.written(task, run[0], 100);
        System.out.println("        " + trace);
        check("what it wrote is there, accents and errors too", trace.lines().stream().anyMatch(one -> one.message().equals("fait é"))
                && trace.lines().stream().anyMatch(one -> one.message().contains("no such base")) && trace.code() == 3 && trace.ended());

        Task long_ = named(tasks, "slow");
        Instant since = tasks.start(long_, report);
        check("one that Kubo started runs: " + since, wait(20, () -> !named(tasks, "slow").alive().isEmpty()));
        check("what it writes is heard while it does", wait(20, () -> tasks.outputSince("cron-slow", since).contains("here")));
        System.out.println("        " + tasks.outputSince("cron-slow", since).strip().replace("\n", " | "));
        CommandEntry stopped = tasks.stop(named(tasks, "slow"), false);
        check("it is stopped: " + told(stopped), stopped != null && stopped.success());
        Run end = last(tasks, "slow");
        check("and said to be: " + end, end != null && end.result() == Run.Result.STOPPED && named(tasks, "slow").alive().isEmpty());
        check("nothing of it is left", windows("@(Get-CimInstance Win32_Process -Filter \"Name='powershell.exe'\" | Where-Object { $_.CommandLine -like '*cron-slow*' }).Count").equals("0"));
        CommandEntry less = tasks.write(new CronSource(CronSource.Kind.USER, me, text + wrong + slow), text, me);
        check("the two are taken out: " + told(less), less.success());
    }

    private static Task named(TaskService tasks, String name) {
        return Task.of(tasks.look(tasks.read())).stream().filter(one -> one.journal().equals("cron-" + name)).findFirst().orElseThrow();
    }

    private static Run last(TaskService tasks, String name) {
        List<Run> runs = named(tasks, name).runs();
        return runs.isEmpty() ? null : runs.get(runs.size() - 1);
    }

    private static boolean none() {
        return windows("@(Get-ScheduledTask -TaskPath '\\Kubo\\' -ErrorAction SilentlyContinue).Count").equals("0");
    }

    private static void program(HereConnection line) {
        HomeKeeper keeper = HomeKeeper.ofThisComputer();
        Duration most = Duration.ofMinutes(3);
        String path = windows("[Environment]::GetEnvironmentVariable('Path','User')");
        HomeProgram one = keeper.found(line.read(keeper.search("jq"), null, most).output()).stream().filter(found -> found.id().equals(PROGRAM)).findFirst().orElse(null);
        check("it is found: " + one, one != null);
        if (one == null || here(line, keeper)) {
            check("it is not there before", false);
            return;
        }
        try {
            StringBuilder heard = new StringBuilder();
            CommandEntry in = line.execWatching(keeper.install(one), null, said -> heard.append(said).append('\n'), most);
            check("it is installed: " + in.exitCode() + " in " + in.duration().toMillis() + " ms, " + heard.toString().lines().filter(said -> !said.isBlank()).count() + " lines heard", in.success());
            System.out.println(heard.toString().lines().filter(said -> !said.isBlank()).map(said -> "        " + said).toList());
            check("Kubo lists it", here(line, keeper));
            String runs = windows("$p = Get-ChildItem \"$env:LOCALAPPDATA\\Microsoft\\WinGet\\Packages\\jqlang*\" -Recurse -Filter jq*.exe | Select-Object -First 1; '{\"a\":7}' | & $p.FullName .a");
            check("it works: " + runs, runs.equals("7"));
        } finally {
            CommandEntry out = line.execWatching(keeper.remove(one), null, said -> { }, most);
            check("it is taken away: " + out.exitCode() + " " + out.output().strip().lines().reduce((before, after) -> after).orElse(""), out.success());
        }
        check("Kubo lists it no more", !here(line, keeper));
        String now = windows("[Environment]::GetEnvironmentVariable('Path','User')");
        if (now.equals(path + ";")) {
            // winget leaves the sign it had put before its own folder.
            windows("$k = Get-Item HKCU:\\Environment; $v = $k.GetValue('Path', '', 'DoNotExpandEnvironmentNames'); Set-ItemProperty HKCU:\\Environment Path $v.Substring(0, $v.Length - 1) -Type $k.GetValueKind('Path')");
            now = windows("[Environment]::GetEnvironmentVariable('Path','User')");
        }
        check("the path of the account is what it was", now.equals(path));
    }

    private static boolean here(HereConnection line, HomeKeeper keeper) {
        return keeper.read(line.read(keeper.list(), null, Duration.ofSeconds(90)).output()).stream().anyMatch(one -> one.id().equals(PROGRAM));
    }

    // Once its owner agreed

    private static void asked(HereConnection line, List<String> parts) throws Exception {
        CommandService commands = new CommandService();
        Privilege privilege = new Privilege(RootAccess.SYSTEM_ASKS);
        NetworkService network = new NetworkService(line, commands, privilege, null);
        ServiceControl services = new ServiceControl(line, commands, privilege);
        String rules = rules();
        check("nothing changes before: " + told(network.block(List.of(), PORT, Protocol.TCP)), !rules().contains("47123"));
        long at = System.nanoTime();
        System.out.println("  ASKING");
        String why = Twin.ask();
        System.out.println("  answered after " + (System.nanoTime() - at) / 1_000_000 + " ms: " + why);
        check("its owner agreed", why == null);
        if (why != null) {
            return;
        }
        try {
            privilege.grant();
            check("it may do everything", line.exec(privilege.asRoot("id -u").command()).output().strip().equals("0"));
            if (parts.contains("wall")) {
                firewall(line, privilege, network);
            }
            if (parts.contains("services")) {
                services(services);
            }
        } finally {
            line.exec(privilege.asRoot("for n in 1 2 3; do ufw --force delete deny " + PORT + "/tcp; ufw --force delete allow from " + AWAY + " to any port " + PORT + " proto tcp; ufw --force delete allow from " + AWAY
                    + " to any port 47124 proto tcp; done").command());
            line.exec(privilege.asRoot("systemctl start " + RUNS + ".service").command());
            line.exec(privilege.asRoot("powershell -NoProfile -Command \"Remove-NetFirewallRule -Name shop-trial -ErrorAction SilentlyContinue; Set-Service " + RESTS + " -StartupType Manual; Get-ScheduledTask -TaskPath '\\Kubo\\' -ErrorAction SilentlyContinue | "
                    + "Where-Object TaskName -like 'close-tcp-4712*' | Unregister-ScheduledTask -Confirm:0\"").command());
            privilege.wipe();
            Thread.sleep(1_000);
        }
        check("the rights are given back", !Twin.there() && !line.exec("sudo -n -- /bin/sh -c 'echo in'").success());
        check("the firewall is what it was", rules().equals(rules));
        check("the services too", windows("(Get-Service " + RUNS + ").Status; (Get-Service " + RUNS + ").StartType; (Get-Service " + RESTS + ").Status; (Get-Service "
                + RESTS + ").StartType").replaceAll("\\s+", " ").equals("Running Automatic Stopped Manual"));
    }

    private static void firewall(HereConnection line, Privilege privilege, NetworkService network) {
        String shown = "(New-Object -ComObject HNetCfg.FwPolicy2).Rules | Where-Object { $_.LocalPorts -like '4712*' } | ForEach-Object { \"$($_.Name)|$($_.Action)|$($_.Protocol)|$($_.LocalPorts)|$($_.RemoteAddresses)|$($_.Grouping)|$($_.Enabled)\" }";
        CommandEntry shut = network.block(List.of(), PORT, Protocol.TCP);
        String seen = windows(shown);
        check("a port is refused: " + told(shut) + " / " + seen, shut.success() && seen.equals("Kubo deny tcp 47123|0|6|47123|*|Kubo|True"));
        drop(network, "deny", shown);

        CommandEntry one = network.allowFrom(AWAY, PORT, Protocol.TCP);
        seen = windows(shown);
        check("one address may come: " + told(one) + " / " + seen, one.success() && seen.contains("|1|6|47123|" + AWAY));
        drop(network, "allow", shown);

        late(line, privilege, network, shown);

        // One that somebody else wrote, made here for this.
        line.exec(privilege.asRoot("powershell -NoProfile -Command \"New-NetFirewallRule -Name shop-trial -DisplayName 'Shop trial' -Direction Inbound -Action Block -Protocol TCP -LocalPort 47124 | Out-Null\"").command());
        check("one of somebody else is there: " + windows(shown), windows(shown).startsWith("Shop trial|0|6|47124"));
        Firewall wall = read(network);
        Firewall.RuleGroup its = wall.grouped().stream().filter(group -> group.rule().ports().contains(47124)).findFirst().orElse(null);
        check("Kubo shows it", its != null);
        if (its != null) {
            CommandEntry off = network.deleteRules(its);
            check("it is switched off and kept: " + told(off) + " / " + windows(shown), windows(shown).endsWith("|False"));
        }
        line.exec(privilege.asRoot("powershell -NoProfile -Command \"Remove-NetFirewallRule -Name shop-trial\"").command());
        check("nothing is left of it: " + windows(shown), windows(shown).isEmpty());
    }

    /** What is opened for a time: Windows closes it, and Kubo is not asked. */
    private static void late(HereConnection line, Privilege privilege, NetworkService network, String shown) {
        String closers = "Get-ScheduledTask -TaskPath '\\Kubo\\' -ErrorAction SilentlyContinue | Where-Object TaskName -like 'close-*' | ForEach-Object { \"$($_.TaskName)|$($_.Principal.UserId)|$($_.Triggers[0].StartBoundary)\" }";
        Instant hour = Instant.now().plusSeconds(3600).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        CommandEntry late = network.open(List.of(AWAY), PORT, Protocol.TCP, hour);
        String seen = windows(closers);
        check("for an hour: " + told(late) + " / " + seen, late.success() && !late.output().contains("@@no-timer") && windows(shown).contains("47123")
                && seen.startsWith("close-tcp-47123-from-192-0-2-10|") && hour.equals(java.time.OffsetDateTime.parse(seen.substring(seen.lastIndexOf('|') + 1)).toInstant()));
        TaskService tasks = new TaskService(line, new CommandService(), new Privilege(RootAccess.SYSTEM_ASKS));
        Task its = Task.of(tasks.read()).stream().filter(one -> one.title().contains("47123") || one.journal().contains("47123")).findFirst().orElse(null);
        check("the tasks of Kubo say when: " + (its == null ? null : its.title() + " " + its.next()), its != null && hour.equals(its.next()));
        drop(network, "for an hour", shown);
        check("closed before, nothing is left to do: " + windows(closers), windows(closers).isEmpty());

        network.open(List.of(AWAY), PORT, Protocol.TCP, hour);
        CommandEntry good = network.allowFrom(AWAY, PORT, Protocol.TCP);
        check("for good after all: " + told(good) + " / " + windows(shown), windows(shown).lines().count() == 1 && windows(closers).isEmpty());
        drop(network, "for good", shown);

        // One in a moment, and one whose hour went by while the computer was off.
        Instant soon = Instant.now().plusSeconds(12);
        long before = Instant.now().getEpochSecond() - 280;
        String rule = "from " + AWAY + " to any port 47124 proto tcp";
        CommandEntry two = network.open(List.of(AWAY), PORT, Protocol.TCP, soon);
        CommandEntry missed = line.exec(privilege.asRoot("ufw allow " + rule + " comment 'kubo until " + before + "' && systemd-run --quiet --collect --unit kubo-close-47124-x-" + before
                + " --on-active=1s /bin/sh -c : " + before).command());
        check("two that end: " + told(two) + " / " + told(missed) + " / " + windows(shown).replace("\n", " ; "), windows(shown).lines().count() == 2);
        System.out.println("        " + windows(closers).replace("\n", " ; "));
        check("Windows closes the first", wait(80, () -> !windows(shown).contains("47123")));
        System.out.println("        " + Duration.between(soon, Instant.now()).toMillis() + " ms after its hour");
        check("and the one that was missed", wait(80, () -> windows(shown).isEmpty()));
        check("and leaves nothing: " + windows(closers), wait(10, () -> windows("$s = New-Object -ComObject Schedule.Service; $s.Connect(); try { $s.GetFolder('Kubo').Name } catch { 'none' }").equals("none")));
    }

    private static Firewall read(NetworkService network) {
        network.forget();
        NetworkMap map = network.read();
        return map.firewall();
    }

    private static void drop(NetworkService network, String what, String shown) {
        Firewall.RuleGroup its = read(network).grouped().stream().filter(group -> group.rule().ports().contains(PORT)).findFirst().orElse(null);
        check("Kubo shows it (" + what + "): " + (its == null ? null : its.rule()), its != null);
        if (its != null) {
            CommandEntry gone = network.deleteRules(its);
            check("it is taken out: " + told(gone), gone.success() && windows(shown).isEmpty());
        }
    }

    private static void services(ServiceControl services) {
        String asked = "(Get-Service " + RUNS + ").Status";
        check("one runs before", windows(asked).equals("Running"));
        CommandEntry stop = services.run(Action.STOP, RUNS + ".service");
        check("it is stopped: " + told(stop), stop.success() && windows(asked).equals("Stopped"));
        CommandEntry start = services.run(Action.START, RUNS + ".service");
        check("it is started: " + told(start), start.success() && windows(asked).equals("Running"));
        String before = windows("(Get-CimInstance Win32_Service -Filter \"Name='" + RUNS + "'\").ProcessId");
        CommandEntry again = services.run(Action.RESTART, RUNS + ".service");
        check("it is started again: " + told(again), again.success() && windows(asked).equals("Running"));
        System.out.println("        " + before + " then " + windows("(Get-CimInstance Win32_Service -Filter \"Name='" + RUNS + "'\").ProcessId"));

        String how = "(Get-Service " + RESTS + ").StartType";
        String was = windows(how);
        check("another is started by hand: " + was, was.equals("Manual"));
        CommandEntry on = services.run(Action.ENABLE, RESTS + ".service");
        check("at each start from now on: " + told(on), on.success() && windows(how).equals("Automatic"));
        CommandEntry off = services.run(Action.DISABLE, RESTS + ".service");
        check("and by hand again: " + told(off), off.success() && windows(how).equals("Manual"));
        CommandEntry no = services.run(Action.START, "nothing-of-the-kind.service");
        check("one there is not is told: " + told(no), !no.success() && !no.error().isBlank());
    }

    // Around

    /** Everything of the firewall, in one word that changes with it. */
    private static String rules() {
        return windows("$a = (New-Object -ComObject HNetCfg.FwPolicy2).Rules | ForEach-Object { \"$($_.Name)|$($_.Action)|$($_.Protocol)|$($_.LocalPorts)|$($_.RemoteAddresses)|$($_.Enabled)|$($_.Direction)\" } | Sort-Object; "
                + "$a.Count; $a | Where-Object { $_ -like '*4712*' }; ($a -join ';').GetHashCode()");
    }

    private static String told(CommandEntry entry) {
        return entry == null ? "nothing" : entry.exitCode() + " " + (entry.output().strip() + " " + entry.error().strip()).strip().replace("\n", " / ");
    }

    private static boolean wait(int seconds, BooleanSupplier what) {
        for (int i = 0; i < seconds * 5 && !what.getAsBoolean(); i++) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return what.getAsBoolean();
    }

    private static void sleep(int seconds) {
        wait(seconds, () -> false);
    }

    /** What Windows itself says, asked without Kubo. */
    private static String windows(String script) {
        try {
            Process program = new ProcessBuilder("powershell.exe", "-NoProfile", "-NonInteractive", "-EncodedCommand", java.util.Base64.getEncoder().encodeToString(
                    ("$ProgressPreference='SilentlyContinue'; [Console]::OutputEncoding=[Text.Encoding]::UTF8; " + script).getBytes(StandardCharsets.UTF_16LE)))
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            program.getOutputStream().close();
            String said = new String(program.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            program.waitFor();
            return said.replace("\r", "").strip();
        } catch (java.io.IOException | InterruptedException odd) {
            throw new IllegalStateException(odd);
        }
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
