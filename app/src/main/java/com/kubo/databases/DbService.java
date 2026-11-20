package com.kubo.databases;

import com.kubo.command.CommandEntry;
import com.kubo.command.RemoteRunner;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * The databases on a server: finding them, reading one, ending a connection.
 *
 * <p>PostgreSQL and MySQL on the host are read as their own administrator, which takes root: the postgres account
 * for one, the root socket login for the other. Inside Docker, the container's own settings are used, through root
 * when Docker answers to root only. Methods block: call them off the UI thread.
 */
public final class DbService {

    private static final Duration READ = Duration.ofSeconds(30);

    private final RemoteRunner runner;
    private boolean dockerAsRoot;

    public DbService(RemoteRunner runner) {
        this.runner = runner;
    }

    /**
     * What a search found.
     *
     * @param dockerHidden true when Docker would only answer root and root is off: containers may be missing
     */
    public record Found(List<Db.Instance> instances, boolean dockerHidden) {
    }

    public Found find() {
        CommandEntry entry = runner.run(DbCommands.DETECT, READ);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        DbCommands.Found found = DbCommands.parseDetect(entry.output());
        List<Db.Instance> instances = new ArrayList<>();
        if (found.postgresHere()) {
            instances.add(new Db.Instance(Db.Engine.POSTGRES, ""));
        }
        if (found.mysqlHere()) {
            instances.add(new Db.Instance(Db.Engine.MYSQL, ""));
        }
        List<Db.Instance> containers = found.containers();
        boolean hidden = false;
        dockerAsRoot = false;
        if (found.dockerRefused()) {
            if (runner.elevated()) {
                CommandEntry again = runner.asRoot(DbCommands.dockerPs(), READ);
                containers = DbCommands.parseContainers(again.output());
                dockerAsRoot = true;
            } else {
                hidden = true;
            }
        }
        instances.addAll(containers);
        return new Found(List.copyOf(instances), hidden);
    }

    /** True when reading this instance needs root and root is off. */
    public boolean needsRoot(Db.Instance instance) {
        return asRoot(instance) && !runner.elevated();
    }

    public Db.Overview overview(Db.Instance instance) {
        CommandEntry entry = run(instance, null, DbCommands.overview(instance.engine()));
        Db.Overview overview = Db.parseOverview(instance.engine(), entry.output());
        if (overview.version().isEmpty()) {
            String problem = Db.problem(entry.error() + "\n" + entry.output());
            throw new IllegalStateException(problem.isEmpty() ? instance.engine().word() + " did not answer (exit "
                    + entry.exitCode() + ")" : problem);
        }
        return overview;
    }

    public List<Db.Table> tables(Db.Instance instance, String database) {
        CommandEntry entry = run(instance, database, DbCommands.tables(instance.engine(), database));
        return Db.parseTables(instance.engine(), entry.output());
    }

    /** Ends one connection. */
    public CommandEntry end(Db.Instance instance, long id) {
        return run(instance, null, DbCommands.end(instance.engine(), id));
    }

    public CommandEntry verify(com.kubo.privilege.Privilege.Command command) {
        return runner.verify(command);
    }

    private CommandEntry run(Db.Instance instance, String database, String script) {
        boolean root = asRoot(instance);
        if (root && !runner.elevated()) {
            throw new IllegalStateException(instance.docker() ? "docker answers to root only: turn root on"
                    : "reading " + instance.engine().word() + " on the host needs root: turn root on");
        }
        CommandEntry entry = runner.reading(DbCommands.client(instance, database), script, root, READ);
        if (!entry.ran()) {
            throw new IllegalStateException("the server did not answer");
        }
        return entry;
    }

    private boolean asRoot(Db.Instance instance) {
        return instance.docker() ? dockerAsRoot : true;
    }
}
