package com.kubo.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.command.OnlyReading;
import com.kubo.command.RemoteRunner;

import java.time.Duration;
import java.util.function.Consumer;

/**
 * The databases on a server: finding them, reading one, and what is done to it.
 *
 * <p>PostgreSQL and MySQL on the host are read as their own administrator, which takes root: the postgres account
 * for one, the root socket login for the other. Inside Docker, the container's own settings are used, through root
 * when Docker answers to root only. Methods block: call them off the UI thread.
 */
public final class DbService {

    private static final Duration READ = Duration.ofSeconds(30);

    /** Cleaning a large table, making a statistics extension, restarting: what takes its time. */
    private static final Duration ACT = Duration.ofMinutes(10);

    private final RemoteRunner runner;

    public DbService(RemoteRunner runner) {
        this.runner = runner;
    }

    /** True when reading this instance needs root and root is off. */
    public boolean needsRoot(Db.Instance instance) {
        return asRoot(instance) && !runner.elevated();
    }

    public Db.Overview overview(Db.Instance instance) {
        return OnlyReading.of(() -> overviewNow(instance));
    }

    private Db.Overview overviewNow(Db.Instance instance) {
        CommandEntry entry = run(DbCommands.client(instance, null, false), DbCommands.overview(instance.engine()),
                asRoot(instance), READ);
        Db.Overview overview = Db.parseOverview(instance.engine(), entry.output());
        if (overview.version().isEmpty()) {
            String problem = Db.problem(entry.error() + "\n" + entry.output());
            throw new IllegalStateException(problem.isEmpty() ? t("{0} did not answer", instance.label()) : problem);
        }
        return overview;
    }

    /**
     * Turns on the measures of queries, restarting the server when it only reads that setting as it starts.
     *
     * @param step told what is being done, off the UI thread
     */
    public void measureQueries(Db.Instance instance, Db.Overview overview, Consumer<String> step) {
        if (overview.statistics() == Db.Statistics.RESTART) {
            step.accept(t("writing the setting"));
            if (instance.engine() == Db.Engine.POSTGRES) {
                act(instance, null, DbCommands.preload(overview.preloaded()));
            } else if (instance.docker()) {
                throw new IllegalStateException(t("a setting written in a container is lost when it is made again"));
            } else {
                expect(run(DbCommands.MYSQL_STATISTICS, null, true, READ));
            }
            step.accept(t("restarting"));
            expect(run(DbCommands.restart(instance), null, asRoot(instance), ACT));
            step.accept(t("waiting for it to answer"));
            awaken(instance);
        }
        if (instance.engine() == Db.Engine.POSTGRES) {
            act(instance, null, DbCommands.EXTENSION);
        }
    }

    /** Waits for a server that was just restarted. */
    private void awaken(Db.Instance instance) {
        for (int i = 0; i < 30; i++) {
            try {
                overview(instance);
                return;
            } catch (IllegalStateException notYet) {
                try {
                    Thread.sleep(1_000);
                } catch (InterruptedException stopped) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("cancelled");
                }
            }
        }
        throw new IllegalStateException(t("{0} did not answer", instance.label()));
    }

    private void act(Db.Instance instance, String database, String script) {
        expect(run(DbCommands.client(instance, database, true), script, asRoot(instance), ACT));
    }

    private static void expect(CommandEntry entry) {
        if (!entry.success()) {
            throw new IllegalStateException(said(entry));
        }
    }

    /** Why it did not work, in the engine's own words when it gave any. */
    private static String said(CommandEntry entry) {
        String problem = Db.problem(entry.error() + "\n" + entry.output());
        if (!problem.isEmpty()) {
            return problem;
        }
        String last = entry.error().strip().lines().reduce((first, second) -> second).orElse("");
        return last.isEmpty() ? t("refused (exit {0})", entry.exitCode()) : last;
    }

    private CommandEntry run(String command, String script, boolean root, Duration timeout) {
        if (root && !runner.elevated()) {
            throw new IllegalStateException(t("this needs root"));
        }
        return (script != null ? runner.reading(command, script, root, timeout)
                : root ? runner.asRoot(command, timeout) : runner.run(command, timeout)).answered();
    }

    boolean asRoot(Db.Instance instance) {
        return !instance.docker() || runner.elevated();
    }
}
