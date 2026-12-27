package com.kubo.ui.files;

import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.RemoteRunner;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.machines.Vm;
import com.kubo.machines.VmCommands;
import com.kubo.machines.VmService;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.function.Predicate;

/**
 * Real machines under libvirt on a server where only root may ask it: read, how busy they are, their addresses and
 * disks, started, paused, shut down, forced off, started with the host or not, and their states kept, gone back to
 * and let go of.
 *
 * <p>Run with {@code gradlew machinesTest}, which needs Docker. The lab is started by {@link VmLab}.
 */
public final class MachinesOnServer {

    private static final Vm.Platform LIBVIRT = Vm.Platform.LIBVIRT;
    private static VmService service;

    private MachinesOnServer() {
    }

    public static void main(String[] args) throws Exception {
        ScreenDriver.reportInto(Path.of(args[0]));
        VmLab lab = new VmLab(Path.of(args[1]));
        try {
            lab.up();
            try (SshConnection connection = SshConnection.open(new SshTarget("deploy", "127.0.0.1", VmLab.PORT),
                    new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), hostKey -> true)) {
                CommandService commands = new CommandService();
                RootSession root = new RootSession(RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
                RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.MACHINES);
                service = new VmService(runner);
                check("libvirt is found, and only it", service.detect().equals(List.of(LIBVIRT)));
                step("without root", MachinesOnServer::refused);
                root.privilege().setPassword(DataLab.PASSWORD.toCharArray());
                service.forgetRoot();
                step("read", () -> read(runner, Path.of(args[0])));
                step("one machine", MachinesOnServer::detail);
                step("paused and off", MachinesOnServer::verbs);
                step("a name that is a number", MachinesOnServer::numbered);
                step("with its host", MachinesOnServer::boot);
                step("kept states", MachinesOnServer::kept);
                step("shut down", MachinesOnServer::shutDown);
            }
        } catch (Throwable why) {
            broke(why);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                lab.down();
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.exit(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    private static void step(String name, Runnable part) {
        note("== " + name);
        try {
            part.run();
        } catch (RuntimeException why) {
            broke(why);
        }
    }

    private static void refused() {
        String said = "";
        try {
            service.read(LIBVIRT);
        } catch (IllegalStateException why) {
            said = why.getMessage();
        }
        check("the account alone is refused: " + said, !said.isEmpty());
        check("root is what is missing", service.needsRoot(LIBVIRT));
    }

    private static void read(RemoteRunner runner, Path report) {
        Vm.Inventory first = service.read(LIBVIRT);
        try {
            Files.writeString(report.resolve("libvirt.txt"), runner.asRoot(VmCommands.libvirt(),
                    Duration.ofSeconds(30)).output());
        } catch (java.io.IOException unwritten) {
            broke(unwritten);
        }
        check("nothing is missing once root is on", !service.needsRoot(LIBVIRT));
        Vm.Host host = first.hosts().get(0);
        note(host.toString());
        check("the host is read", host.name().equals("kvm-01") && host.cpus() > 0 && host.maxMemory() > 0
                && host.memory() > 0 && host.memory() < host.maxMemory());
        first.machines().forEach(one -> note(one.toString()));
        check("six machines", first.machines().size() == 6);
        check("three run", first.machines().stream().filter(one -> one.state() == Vm.State.RUNNING).count() == 3);
        check("a name with a space", named(first, "old shop").state() == Vm.State.STOPPED);
        check("what each was given", named(first, "database").maxMemory() == 512L << 20
                && named(first, "database").cpus() == 2 && named(first, "database").maxDisk() == 8L << 30);
        check("one that is not asked says nothing of its memory", named(first, "ci-runner").memory() < 0);
        Vm.Inventory measured = until("web-front says what it uses", all -> named(all, "web-front").memory() > 0);
        Vm.Machine web = named(measured, "web-front");
        check("less than it was given: " + (web.memory() >> 20) + " MB of " + (web.maxMemory() >> 20),
                web.memory() < web.maxMemory());
        check("how busy it is, from two readings: " + web.cpu(), web.cpu() >= 0 && web.cpu() <= 1);
        check("asked to say it", ok(service.measure(named(measured, "ci-runner"))));
        until("ci-runner says it too", all -> named(all, "ci-runner").memory() > 0);
    }

    private static void detail() {
        Vm.Machine web = named(service.read(LIBVIRT), "web-front");
        Vm.Detail known = service.detail(LIBVIRT, web);
        for (int i = 0; i < 60 && known.addresses().isEmpty(); i++) {
            pause(2_000);
            known = service.detail(LIBVIRT, web);
        }
        note(known.toString());
        check("its address", known.addresses().stream().anyMatch(one -> one.startsWith("192.168.122.")));
        check("its disk", known.disks().size() == 1 && known.disks().get(0).source().endsWith("web-front.qcow2"));
        check("it does not start with its host", Boolean.FALSE.equals(known.starts()));
        check("database does", Boolean.TRUE.equals(service.detail(LIBVIRT, named(service.read(LIBVIRT), "database"))
                .starts()));
    }

    private static void verbs() {
        check("ci-runner paused", ok(act("ci-runner", VmCommands.Verb.PAUSE)));
        until("it is", all -> named(all, "ci-runner").state() == Vm.State.PAUSED);
        check("resumed", ok(act("ci-runner", VmCommands.Verb.RESUME)));
        until("it runs", all -> named(all, "ci-runner").state() == Vm.State.RUNNING);
        check("old shop started", ok(act("old shop", VmCommands.Verb.START)));
        until("old shop runs", all -> named(all, "old shop").state() == Vm.State.RUNNING);
        CommandEntry again = act("old shop", VmCommands.Verb.START);
        check("a refusal is told: " + said(again), !ok(again) && said(again).contains("already"));
        check("forced off", ok(act("old shop", VmCommands.Verb.STOP)));
        until("it is off", all -> named(all, "old shop").state() == Vm.State.STOPPED);
    }

    /** virsh takes a number for the rank of a machine that runs: another one than the machine of that name. */
    private static void numbered() {
        String rank = VmLab.virsh("domid ci-runner").strip();
        note("ci-runner is number " + rank);
        Vm.Machine three = named(service.read(LIBVIRT), "3");
        check("the machine called 3 is asked by its uuid: " + three.id(), three.id().length() == 36);
        check("started", ok(service.act(LIBVIRT, three, VmCommands.Verb.START)));
        until("it runs", all -> named(all, "3").state() == Vm.State.RUNNING);
        check("forced off", ok(service.act(LIBVIRT, three, VmCommands.Verb.STOP)));
        Vm.Inventory after = until("it is off", all -> named(all, "3").state() == Vm.State.STOPPED);
        check("ci-runner still runs", named(after, "ci-runner").state() == Vm.State.RUNNING);
    }

    private static void boot() {
        Vm.Machine shop = named(service.read(LIBVIRT), "old shop");
        check("starts with its host", ok(service.boot(LIBVIRT, shop, true))
                && Boolean.TRUE.equals(service.detail(LIBVIRT, shop).starts()));
        check("no longer", ok(service.boot(LIBVIRT, shop, false))
                && Boolean.FALSE.equals(service.detail(LIBVIRT, shop).starts()));
    }

    private static void kept() {
        Vm.Machine web = named(service.read(LIBVIRT), "web-front");
        for (Vm.Snapshot old : service.detail(LIBVIRT, web).snapshots()) {
            service.forget(LIBVIRT, web, old.name());
        }
        check("kept as it runs", ok(service.keep(LIBVIRT, web, "before-upgrade")));
        pause(1_100);
        check("kept again", ok(service.keep(LIBVIRT, web, "after")));
        List<Vm.Snapshot> all = service.detail(LIBVIRT, web).snapshots();
        check("both are listed, the newest first: " + all, all.size() == 2 && all.get(0).name().equals("after")
                && all.get(1).at() != null);
        CommandEntry twice = service.keep(LIBVIRT, web, "after");
        check("the same name twice is refused: " + said(twice), !ok(twice));
        check("forced off", ok(act("web-front", VmCommands.Verb.STOP)));
        until("it is off", now -> named(now, "web-front").state() == Vm.State.STOPPED);
        check("gone back to", ok(service.back(LIBVIRT, web, "before-upgrade")));
        until("it runs as it did", now -> named(now, "web-front").state() == Vm.State.RUNNING);
        check("let go of", ok(service.forget(LIBVIRT, web, "after")));
        check("one is left", service.detail(LIBVIRT, web).snapshots().size() == 1);
        service.forget(LIBVIRT, web, "before-upgrade");
    }

    private static void shutDown() {
        CommandEntry asked = act("web-front", VmCommands.Verb.SHUTDOWN);
        check("asked to shut down: " + said(asked), ok(asked));
        until("it shut itself down", all -> named(all, "web-front").state() == Vm.State.STOPPED);
        check("started again", ok(act("web-front", VmCommands.Verb.START)));
        until("it runs", all -> named(all, "web-front").state() == Vm.State.RUNNING);
        check("a reboot is taken", ok(act("web-front", VmCommands.Verb.REBOOT)));
    }

    private static CommandEntry act(String name, VmCommands.Verb verb) {
        return service.act(LIBVIRT, named(service.read(LIBVIRT), name), verb);
    }

    private static Vm.Machine named(Vm.Inventory all, String name) {
        return all.machines().stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow(() ->
                new IllegalStateException("no " + name + " in " + all.machines()));
    }

    private static Vm.Inventory until(String what, Predicate<Vm.Inventory> wanted) {
        Vm.Inventory last = service.read(LIBVIRT);
        for (int i = 0; i < 60 && !wanted.test(last); i++) {
            pause(1_200);
            last = service.read(LIBVIRT);
        }
        check(what, wanted.test(last));
        return last;
    }

    private static boolean ok(CommandEntry entry) {
        return entry.ran() && entry.exitCode() == 0;
    }

    private static String said(CommandEntry entry) {
        String problem = Vm.problem(entry.output() + "\n" + entry.error());
        return problem.isEmpty() ? entry.output().strip() : problem;
    }

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
    }
}
