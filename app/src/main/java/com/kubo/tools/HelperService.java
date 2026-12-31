package com.kubo.tools;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.OnlyReading;
import com.kubo.command.Script;
import com.kubo.connection.ServerConnection;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;
import com.kubo.model.tools.PackageManager;
import com.kubo.packages.PackageService;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootSession;

import java.time.Duration;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static com.kubo.i18n.Words.t;

/**
 * Reads which of the {@link Helper}s a server has and installs those that are asked for, as root and on a click only. Methods block: call
 * them off the UI thread.
 */
public final class HelperService {

    private static final Duration READ = Duration.ofSeconds(40);
    /** Docker brings a hundred megabytes: a slow mirror needs the time. */
    private static final Duration INSTALL = Duration.ofMinutes(12);

    /** What is sent to look: the names first, then the script that looks for them. */
    static final String LOOK = "set -- " + Arrays.stream(Helper.values()).map(Helper::binary).filter(name -> !name.contains(" "))
            .collect(Collectors.joining(" ")) + "\n" + Script.of(HelperService.class, "look.sh");
    private static final String SAID = "command -v of the programs kubo works with, and what they would open";

    private final ServerConnection connection;
    private final CommandService commands;
    private final RootSession root;

    public HelperService(ServerConnection connection, CommandService commands, RootSession root) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.root = root;
    }

    public RootSession root() {
        return root;
    }

    private boolean elevated() {
        return root != null && root.isElevated();
    }

    public HelpersReport read() {
        return HelpersReport.read(OnlyReading.of(() -> {
            CommandEntry raw = elevated() ? asRoot(LOOK, null, READ) : connection.exec(AdminPath.with(LOOK), null, READ);
            CommandEntry entry = keep(raw, SAID, elevated());
            entry.answered();
            return entry.output();
        }));
    }

    /**
     * What installing them would bring and take, before anything is: only apt tells it without doing it.
     *
     * @return empty with another package manager
     */
    public Optional<Forecast> forecast(Collection<Helper> helpers, HelpersReport report) {
        List<String> names = names(helpers, report);
        if (report.manager() != PackageManager.APT || names.isEmpty()) {
            return Optional.empty();
        }
        PackageService apt = new PackageService(connection, commands, elevated() ? root.privilege() : null);
        return Optional.of(apt.forecast(new Job(Job.Kind.INSTALL, names)));
    }

    /** Asks the sources what they offer now: a package that came since is known afterwards. */
    public CommandEntry refresh() {
        String command = "apt-get update";
        return keep(asRoot(command, null, INSTALL), command, true).answered();
    }

    /** Checks a password for root with a harmless command, without recording it. */
    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), Duration.ofSeconds(15));
    }

    /**
     * Installs them together, handing over every line that is printed.
     *
     * @param onLine called on a reader thread
     */
    public CommandEntry install(Collection<Helper> helpers, HelpersReport report, Consumer<String> onLine) {
        if (!elevated()) {
            throw new IllegalStateException(t("needs root"));
        }
        String command = command(helpers, report);
        return keep(asRoot(command, onLine, INSTALL), command, true);
    }

    private CommandEntry asRoot(String command, Consumer<String> onLine, Duration most) {
        Privilege.Command wrapped = root.privilege().asRoot(AdminPath.with(command));
        return onLine == null ? connection.exec(wrapped.command(), wrapped.input(), most)
                : connection.execWatching(wrapped.command(), wrapped.input(), onLine, most);
    }

    /** What is run is kept under its own words: never the ones that carry a password. */
    private CommandEntry keep(CommandEntry raw, String command, boolean root) {
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, root, raw.exitCode(), raw.output(), raw.error(), raw.duration());
        commands.add(entry, Origin.PACKAGES);
        return entry;
    }

    /** What is run to install them. */
    public static String command(Collection<Helper> helpers, HelpersReport report) {
        List<String> names = names(helpers, report);
        if (names.isEmpty()) {
            throw new IllegalArgumentException(t("no package is known for it here"));
        }
        return report.manager().install(String.join(" ", names));
    }

    /** The same as somebody would type it: what stands between them for a server nobody answers is left out. */
    public static String said(Collection<Helper> helpers, HelpersReport report) {
        String names = String.join(" ", names(helpers, report));
        return switch (report.manager()) {
            case APT -> "apt-get install " + names;
            case DNF -> "dnf install " + names;
            case YUM -> "yum install " + names;
            case PACMAN -> "pacman -S " + names;
            case ZYPPER -> "zypper install " + names;
            case APK -> "apk add " + names;
            case NONE -> "";
        };
    }

    /** The packages that bring them. */
    public static List<String> names(Collection<Helper> helpers, HelpersReport report) {
        return helpers.stream().sorted().map(report::packageFor).filter(name -> !name.isEmpty())
                .flatMap(name -> Arrays.stream(name.split(" "))).distinct().toList();
    }
}
