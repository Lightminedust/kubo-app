package com.kubo.hardware;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;

import java.time.Duration;
import java.util.List;

/**
 * The machine under a server: its heat, its disks and their health. The first reading asks nothing of root; what a
 * disk says of its own health takes it. Methods block: call them off the UI thread.
 */
public final class HardwareService {

    private static final Duration READ = Duration.ofSeconds(30);
    /** Several disks one after the other, some behind slow adapters. */
    private static final Duration ASK = Duration.ofSeconds(60);
    private static final Duration ACT = Duration.ofSeconds(30);

    private final RemoteRunner runner;

    public HardwareService(RemoteRunner runner) {
        this.runner = runner;
    }

    /** True when root is on: the health of the disks can be asked. */
    public boolean elevated() {
        return runner.elevated();
    }

    public Hardware read() {
        return OnlyReading.of(() -> readNow());
    }

    private Hardware readNow() {
        return HardwareParser.parse(said(runner.reading(HardwareCommands.MARK, HardwareCommands.SCRIPT, false, READ)));
    }

    /** The heat and what the disks carry, over what is already known. */
    public Hardware live(Hardware known) {
        return OnlyReading.of(() -> liveNow(known));
    }

    private Hardware liveNow(Hardware known) {
        return known.with(HardwareParser.live(said(runner.reading(HardwareCommands.LIVE_MARK, HardwareCommands.LIVE,
                false, READ))));
    }

    /** Who writes on which mount: every program with root on, this account's and the containers otherwise. */
    public Hardware.Uses uses(Hardware known) {
        return OnlyReading.of(() -> usesNow(known));
    }

    private Hardware.Uses usesNow(Hardware known) {
        return HardwareParser.uses(said(runner.reading(HardwareCommands.USES_MARK, HardwareCommands.USES,
                runner.elevated(), ASK)), known.mounts());
    }

    /**
     * What the disks say of their own health.
     *
     * @throws IllegalStateException when root is not on
     */
    public Smart.Report health(Hardware known) {
        return OnlyReading.of(() -> healthNow(known));
    }

    private Smart.Report healthNow(Hardware known) {
        List<String> disks = known.disks().stream().filter(one -> one.kind() != Hardware.Kind.VIRTUAL)
                .map(Hardware.Disk::name).toList();
        return Smart.parse(said(runner.reading(HardwareCommands.HEALTH_MARK, HardwareCommands.health(disks), true,
                ASK)));
    }

    public CommandEntry test(String disk, String type, boolean whole) {
        return runner.asRoot(HardwareCommands.test(disk, type, whole), ACT);
    }

    public CommandEntry stopTest(String disk, String type) {
        return runner.asRoot(HardwareCommands.stopTest(disk, type), ACT);
    }

    public CommandEntry scrub(Hardware.Pool pool) {
        return runner.asRoot(HardwareCommands.scrub(pool), ACT);
    }

    private static String said(CommandEntry entry) {
        return entry.answered().output();
    }
}
