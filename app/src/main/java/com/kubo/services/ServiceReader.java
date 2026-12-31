package com.kubo.services;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.NoAnswer;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.i18n.Words;
import com.kubo.model.services.BootStory;
import com.kubo.model.services.Change;
import com.kubo.model.services.Fault;
import com.kubo.model.services.ServiceUnit;
import com.kubo.model.services.ServicesReport;
import com.kubo.privilege.Privilege;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Reads the services of a server. Nothing here changes anything, and all of it is read as root when root is on.
 *
 * <p>Methods block: call them off the UI thread.
 */
public final class ServiceReader {

    private static final Duration READ = Duration.ofSeconds(45);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;

    public ServiceReader(ServerConnection connection, CommandService commands) {
        this(connection, commands, null);
    }

    /** @param privilege how root is reached, null to read as the account whatever is on */
    public ServiceReader(ServerConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
    }

    /** Every service, with what each takes, what it is tied to and the ports it answers on. */
    public ServicesReport read() {
        return ServiceReading.report(whole(ServiceReading.READ, "read every service with systemctl show and ss"));
    }

    /** The life of one of them, the settings Kubo gave it and its files; and for one that failed, what would say why. */
    public ServiceReading.Look look(String unit, ServicesReport report) {
        ServiceUnit its = report.unit(unit);
        boolean failed = its != null && (its.failed() || Fault.waits(its, report.facts(unit)));
        return ServiceReading.look(whole(ServiceReading.look(unit, report.facts(unit), failed), "journalctl --unit "
                + unit + ", systemctl cat " + unit), report.host().zone(), its == null ? ServiceUnit.of(unit, "", "", "", "")
                : its);
    }

    /** What was written since each service started, of what it runs on. */
    public Map<String, List<Change>> changes(ServicesReport report) {
        List<String> watched = ServiceSettings.watched(report);
        return watched.isEmpty() ? Map.of() : ServiceReading.changes(whole(ServiceReading.changed(watched),
                "look at when the files of the services were written"));
    }

    /** What the last start of the server waited for, null when systemd does not say. */
    public BootStory boot() {
        return ServiceReading.boot(whole(ServiceReading.BOOT, "systemd-analyze critical-chain"));
    }

    /** What the units wrote to the journal, as the account reads it: where it is closed to it, journalctl says so. */
    public ServiceJournal journal() {
        return new ServiceJournal((script, said, told) -> {
            CommandEntry raw = connection.exec(script, null, READ);
            return noted(raw, said, false, told.apply(raw.output()), raw);
        });
    }

    /** Whether a unit of that name is already on the machine, so a new one never writes over it. */
    public boolean exists(String unit) {
        return OnlyReading.of(() -> run(ServiceCommands.unitExists(unit)).answered().output().contains("YES"));
    }

    private boolean rootOn() {
        return privilege != null && privilege.available() && !privilege.needsPassword();
    }

    /**
     * What one of the scripts printed, down to its last line: half an answer is none.
     *
     * @param said what the journal of commands shows of it
     */
    private String whole(String script, String said) {
        return OnlyReading.of(() -> {
            boolean asRoot = rootOn();
            String sent = AdminPath.with(script);
            CommandEntry raw;
            if (asRoot) {
                Privilege.Command wrapped = privilege.asRoot(sent);
                raw = connection.exec(wrapped.command(), wrapped.input(), READ);
            } else {
                raw = connection.exec(sent, null, READ);
            }
            noted(raw, "# " + said, asRoot, "", raw);
            if (!raw.answered().output().stripTrailing().endsWith("@@end")) {
                throw new NoAnswer(raw.error().isBlank() ? Words.t("the server did not answer")
                        : raw.error().strip().lines().findFirst().orElseThrow());
            }
            return raw.output();
        });
    }

    private CommandEntry run(String command) {
        CommandEntry entry = connection.exec(command, null, READ);
        commands.add(entry, Origin.SERVICES);
        return entry;
    }

    /** @return what is given back to who asked, which is not always what is noted */
    private CommandEntry noted(CommandEntry raw, String command, boolean asRoot, String output, CommandEntry given) {
        commands.add(new CommandEntry(raw.executedAt(), command, asRoot, raw.exitCode(), output, raw.error(), raw.duration()),
                Origin.SERVICES);
        return given;
    }
}
