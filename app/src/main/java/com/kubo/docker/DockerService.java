package com.kubo.docker;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.connection.ssh.Tunnel;
import com.kubo.files.ShellQuote;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Around;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerStats;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.docker.LogDigest;
import com.kubo.model.docker.Pulse;
import com.kubo.model.docker.Stack;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.network.Way;
import com.kubo.privilege.Privilege;
import com.kubo.files.ListingParser;
import com.kubo.tasks.TaskCommands;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Set;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Runs Docker commands over the connection, becoming root through {@link Privilege} when the user is not in the
 * docker group. Every command it runs goes into the session history. Methods block: call them off the UI thread.
 */
public final class DockerService {

    // An action (start/stop/restart/remove) or a stopped container's logs may take a while.
    private static final Duration ACTION_TIMEOUT = Duration.ofSeconds(30);
    // The images of a whole stack, over a home connection.
    private static final Duration STACK_TIMEOUT = Duration.ofMinutes(40);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;
    private boolean needsRoot;
    /** The daemon refused this account at detection: root reaches it once root is turned on, even later. */
    private boolean deniedAsUser;
    /** The detection got no answer: how to reach the daemon is still to be found out. */
    private volatile boolean undecided;
    /** The registries only the server sees, each reached through a door of its own on this computer. */
    private final Map<String, Tunnel> near = new HashMap<>();
    private final Registry registry = new Registry(this::way);

    public DockerService(ServerConnection connection, CommandService commands, Privilege privilege) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = Objects.requireNonNull(privilege, "privilege");
    }

    /**
     * Finds out whether Docker is installed and reachable. When the user cannot reach the daemon but can act as
     * root, it checks again as root and, if that works, remembers to run every later command as root.
     */
    public DockerStatus detect() {
        return OnlyReading.of(() -> detectNow());
    }

    private DockerStatus detectNow() {
        CommandEntry asked = run(DockerCommands.STATUS);
        undecided = !asked.ran();
        if (undecided) {
            return new DockerStatus(DockerStatus.Availability.NO_ANSWER, "", false);
        }
        DockerStatus asUser = DockerCommands.parseStatus(asked.output(), false);
        deniedAsUser = asUser.availability() == DockerStatus.Availability.NO_PERMISSION;
        if (asUser.availability() != DockerStatus.Availability.NO_PERMISSION || !privilege.available()
                || privilege.needsPassword()) {
            needsRoot = false;
            return asUser;
        }
        CommandEntry rooted = runAsRoot(DockerCommands.STATUS);
        undecided = !rooted.ran();
        if (undecided) {
            return new DockerStatus(DockerStatus.Availability.NO_ANSWER, "", false);
        }
        DockerStatus asRoot = DockerCommands.parseStatus(rooted.output(), true);
        needsRoot = asRoot.usable();
        // Root knows better why there is nothing to see, unless it does not find docker where the account does.
        return asRoot.availability() == DockerStatus.Availability.ABSENT ? asUser : asRoot;
    }

    public boolean needsRoot() {
        return needsRoot || rootNowReaches();
    }

    /**
     * True when the daemon refused this account and nothing reaches it yet: root is not on. Whatever lists
     * containers then says so, rather than showing a server with none.
     */
    public boolean hiddenWithoutRoot() {
        return deniedAsUser && !needsRoot();
    }

    /**
     * True when the daemon refused this account and root has been turned on since. Detection runs once, when a
     * window opens; root is often turned on after that, and the containers must appear then, not at the next
     * window.
     */
    private boolean rootNowReaches() {
        return deniedAsUser && privilege.available() && !privilege.needsPassword();
    }

    /** Every container, without live figures: measuring them takes Docker two seconds. */
    public List<DockerContainer> list() {
        return OnlyReading.of(() -> listNow());
    }

    private List<DockerContainer> listNow() {
        return DockerCommands.parseList(docker(DockerCommands.LIST).answered().output());
    }

    /**
     * Every container, with live figures added for the running ones.
     */
    public List<DockerContainer> containers() {
        return OnlyReading.of(() -> containersNow());
    }

    private List<DockerContainer> containersNow() {
        List<DockerContainer> containers = list();
        Map<String, ContainerStats> stats = DockerCommands.parseStats(docker(DockerCommands.STATS).output());
        return containers.stream().map(container -> {
            ContainerStats figures = stats.get(container.id());
            if (figures == null) {
                figures = stats.get(container.shortId());
            }
            return figures == null ? container : container.withStats(figures);
        }).toList();
    }

    /** The containers Compose started from a folder, without their live figures. */
    public List<DockerContainer> containersIn(String folder) {
        return OnlyReading.of(() -> containersInNow(folder));
    }

    private List<DockerContainer> containersInNow(String folder) {
        return DockerCommands.parseList(docker(DockerCommands.listIn(folder)).answered().output());
    }

    // Stacks

    /**
     * One stack whole: its file, its services, and how far they are from what the file asks for.
     *
     * @param known where its file is, for a stack that may have no container left to say it; or null
     */
    public Stack stack(String name, Stack known) {
        return OnlyReading.of(() -> stackNow(name, known));
    }

    private Stack stackNow(String name, Stack known) {
        return ComposeCommands.parse(name, docker(ComposeCommands.read(name, known), ACTION_TIMEOUT).answered().output());
    }

    /**
     * The stacks with a file on this server and no container.
     *
     * @param started the folders of the ones that have containers
     * @param near    a folder to look beside as well, or empty
     */
    public List<Stack> asleepStacks(Set<String> started, String near) {
        return OnlyReading.of(() -> asleepStacksNow(started, near));
    }

    private List<Stack> asleepStacksNow(Set<String> started, String near) {
        List<String> around = new ArrayList<>(started);
        if (!near.isEmpty()) {
            around.add(near);
        }
        return ComposeCommands.parseAsleep(docker(ComposeCommands.asleep(around)).answered().output(), started);
    }

    /** The folder each stack that has containers was started from, with the name of the stack. */
    public Map<String, String> stackFolders() {
        return OnlyReading.of(() -> stackFoldersNow());
    }

    private Map<String, String> stackFoldersNow() {
        Map<String, String> folders = new LinkedHashMap<>();
        docker(DockerCommands.STACK_FOLDERS).answered().output().lines().forEach(line -> {
            int bar = line.lastIndexOf('|');
            if (line.startsWith("/") && bar > 0) {
                folders.put(line.substring(0, bar).strip(), line.substring(bar + 1).strip());
            }
        });
        return folders;
    }

    /** The names that reach a container through a proxy. */
    public List<Way> ways() {
        return OnlyReading.of(() -> waysNow());
    }

    private List<Way> waysNow() {
        return WayCommands.parse(docker(WayCommands.READ, ACTION_TIMEOUT).answered().output());
    }

    /**
     * Asks something of a whole stack.
     *
     * @param onLine what Compose prints, as it prints it; called off the UI thread
     */
    public CommandEntry order(Stack stack, ComposeCommands.Order order, Consumer<String> onLine) {
        return watch(ComposeCommands.order(stack, order), onLine);
    }

    /** Puts a stack back on the images it had. */
    public CommandEntry goBack(Stack stack, Map<String, String> before, Consumer<String> onLine) {
        return watch(ComposeCommands.goBack(stack, before), onLine);
    }

    /** The last lines of every container of a stack, by the id of each with the name of its service. */
    public CommandEntry stackLogs(Map<String, String> services, int lines) {
        return OnlyReading.of(() -> stackLogsNow(services, lines));
    }

    private CommandEntry stackLogsNow(Map<String, String> services, int lines) {
        return docker(ComposeCommands.logs(services, lines), ACTION_TIMEOUT);
    }

    /** A folder of the server itself, read as Docker is. */
    public DirectoryListing listOnServer(String path) {
        return OnlyReading.of(() -> listOnServerNow(path));
    }

    private DirectoryListing listOnServerNow(String path) {
        CommandEntry entry = docker(ListingParser.command(path), ACTION_TIMEOUT);
        return entry.ran() ? ListingParser.parse(path, entry.output(), entry.error())
                : DirectoryListing.unread(path, entry.error());
    }

    /** The beginning of a file of the server itself, or what is in the way: see {@link TaskCommands#peek}. */
    public String peekOnServer(String path) {
        return OnlyReading.of(() -> peekOnServerNow(path));
    }

    private String peekOnServerNow(String path) {
        CommandEntry entry = docker(TaskCommands.peek(path), ACTION_TIMEOUT);
        return entry.ran() ? entry.output() : "!" + entry.error().strip();
    }

    /** Starts, stops or restarts containers by their ids, where no Compose is there to do it by name. */
    public CommandEntry each(String verb, List<String> ids) {
        return docker(DockerCommands.each(verb, ids), Duration.ofMinutes(2));
    }

    public ContainerDetails inspect(String id) {
        return OnlyReading.of(() -> inspectNow(id));
    }

    private ContainerDetails inspectNow(String id) {
        return DockerCommands.parseInspect(docker(DockerCommands.inspect(id)).answered().output());
    }

    /**
     * Images on disk, largest first.
     */
    public List<DockerImage> images() {
        return OnlyReading.of(() -> imagesNow());
    }

    private List<DockerImage> imagesNow() {
        List<DockerImage> images = new ArrayList<>(DockerCommands.parseImages(docker(DockerCommands.IMAGES).answered()
                .output()));
        images.sort((a, b) -> Long.compare(b.sizeBytes(), a.sizeBytes()));
        return images;
    }

    /**
     * What Docker keeps on the disk. A Docker too old to say it all, or too slow, still lists its images.
     */
    public DockerDisk disk() {
        return OnlyReading.of(() -> diskNow());
    }

    private DockerDisk diskNow() {
        DockerDisk disk = DockerCommands.parseDisk(docker(DockerCommands.DISK, Duration.ofSeconds(60)).output());
        return disk != null ? disk : new DockerDisk(DockerCommands.once(images()), List.of(), -1, 0, false);
    }

    public CommandEntry pruneCache() {
        return docker(DockerCommands.PRUNE_CACHE, Duration.ofMinutes(2));
    }

    /** What the volumes are called, those of anybody. */
    public List<String> volumeNames() {
        return OnlyReading.of(() -> docker("docker volume ls -q").answered().output().lines().map(String::strip).filter(one -> !one.isEmpty())
                .toList());
    }

    /** Only when nothing is in it. */
    public void removeEmptyFolder(String path) {
        untold("rmdir -- " + ShellQuote.quote(path), true, ACTION_TIMEOUT);
    }

    public CommandEntry removeVolume(String name) {
        return docker(DockerCommands.removeVolume(name), ACTION_TIMEOUT);
    }

    public CommandEntry connect(String network, String container) {
        return docker(DockerCommands.connect(network, container), ACTION_TIMEOUT);
    }

    public CommandEntry disconnect(String network, String container) {
        return docker(DockerCommands.disconnect(network, container), ACTION_TIMEOUT);
    }

    public CommandEntry createNetwork(String name, boolean internal) {
        return docker(DockerCommands.createNetwork(name, internal), ACTION_TIMEOUT);
    }

    public CommandEntry removeNetwork(String name) {
        return docker(DockerCommands.removeNetwork(name), ACTION_TIMEOUT);
    }

    public CommandEntry restartPolicy(String id, boolean comesBack) {
        return docker(DockerCommands.restartPolicy(id, comesBack), ACTION_TIMEOUT);
    }

    /**
     * The networks with their addresses, and on each the containers that run on it and the stopped ones that would
     * be on it. Falls back on the plain listing when they could not be inspected.
     */
    public List<DockerNetwork> networkDetails() {
        return OnlyReading.of(() -> networkDetailsNow());
    }

    private List<DockerNetwork> networkDetailsNow() {
        List<DockerNetwork> detailed = DockerCommands.parseNetworkDetails(docker(DockerCommands.NETWORK_DETAILS)
                .answered().output());
        if (detailed.isEmpty()) {
            return networks();
        }
        Map<String, List<String>> membership = DockerCommands.parseNetworkMembership(
                docker(DockerCommands.LIST).answered().output());
        return detailed.stream().map(network -> {
            List<String> members = new ArrayList<>(network.containers());
            membership.forEach((container, nets) -> {
                if (nets.contains(network.name()) && !members.contains(container)) {
                    members.add(container);
                }
            });
            members.sort(null);
            return network.withContainers(members);
        }).toList();
    }

    /** How each network is made, for whoever knows already which containers are on it. */
    public List<DockerNetwork> networksMade() {
        return OnlyReading.of(() -> {
            List<DockerNetwork> made = DockerCommands.parseNetworkDetails(docker(DockerCommands.NETWORK_DETAILS)
                    .answered().output());
            return made.isEmpty() ? DockerCommands.parseNetworks(docker(DockerCommands.NETWORKS).answered().output()) : made;
        });
    }

    /**
     * Networks, with the containers attached to each read from the running containers.
     */
    public List<DockerNetwork> networks() {
        return OnlyReading.of(() -> networksNow());
    }

    private List<DockerNetwork> networksNow() {
        List<DockerNetwork> networks = DockerCommands.parseNetworks(docker(DockerCommands.NETWORKS).answered().output());
        Map<String, List<String>> membership = DockerCommands.parseNetworkMembership(docker(DockerCommands.LIST).answered()
                .output());
        return networks.stream().map(network -> {
            List<String> members = new ArrayList<>();
            membership.forEach((container, nets) -> {
                if (nets.contains(network.name())) {
                    members.add(container);
                }
            });
            return network.withContainers(members);
        }).toList();
    }

    public CommandEntry unpause(String id) {
        return docker(DockerCommands.unpause(id), ACTION_TIMEOUT);
    }

    /** Removes these stopped containers; one that started meanwhile stays. */
    public CommandEntry removeStopped(List<String> ids) {
        return docker(DockerCommands.removeStopped(ids), Duration.ofMinutes(2));
    }

    /** Removes these images; one that is used stays. */
    public CommandEntry removeImages(List<String> references) {
        return docker(DockerCommands.removeImages(references), Duration.ofMinutes(2));
    }

    /**
     * Starts a new container. Docker pulls the image first if it is not present, so this may take a while.
     */
    public CommandEntry run(String image, String name, List<String> ports) {
        return docker(DockerCommands.run(image, name, ports), Duration.ofMinutes(5));
    }

    public CommandEntry logs(String id, int lines) {
        return OnlyReading.of(() -> logsNow(id, lines));
    }

    private CommandEntry logsNow(String id, int lines) {
        return docker(DockerCommands.logs(id, lines), ACTION_TIMEOUT);
    }

    public CommandEntry start(String id) {
        return docker(DockerCommands.start(id), ACTION_TIMEOUT);
    }

    public CommandEntry stop(String id) {
        return docker(DockerCommands.stop(id), ACTION_TIMEOUT);
    }

    public CommandEntry restart(String id) {
        return docker(DockerCommands.restart(id), ACTION_TIMEOUT);
    }

    public CommandEntry remove(String id) {
        return docker(DockerCommands.remove(id), ACTION_TIMEOUT);
    }

    /**
     * Runs one command inside a container, as typed by the user.
     */
    /** A command somebody typed to run inside a container: logged as typed. */
    public CommandEntry exec(String id, String command) {
        String line = DockerCommands.exec(id, command);
        return needsRoot() ? runAsRoot(line, ACTION_TIMEOUT, true) : run(line, ACTION_TIMEOUT, true);
    }

    /**
     * Lists one folder inside a container, read-only.
     */
    public ContainerFiles.Listing browse(String id, String path) {
        return OnlyReading.of(() -> browseNow(id, path));
    }

    private ContainerFiles.Listing browseNow(String id, String path) {
        CommandEntry entry = docker(ContainerFiles.list(id, path), ACTION_TIMEOUT);
        if (!entry.success() && entry.output().isBlank()) {
            return ContainerFiles.Listing.failed(entry.error().isBlank()
                    ? "Docker refused to look inside this container." : entry.error().strip());
        }
        return ContainerFiles.parse(path, entry.output());
    }

    /**
     * Reads one text file inside a container, capped. One round trip: the text, or why there is none.
     */
    public ContainerFiles.FileRead readInContainer(String id, String path) {
        return OnlyReading.of(() -> readInContainerNow(id, path));
    }

    private ContainerFiles.FileRead readInContainerNow(String id, String path) {
        CommandEntry entry = docker(ContainerFiles.read(id, path), ACTION_TIMEOUT);
        String problem = ContainerFiles.problemIn(entry.output());
        if (problem.isEmpty() && !entry.success() && entry.output().isBlank()) {
            problem = entry.error().isBlank() ? "Docker refused to read this file." : entry.error().strip();
        }
        return new ContainerFiles.FileRead(ContainerFiles.readFile(entry.output()), problem);
    }

    /**
     * Runs an already-formed sudo check to see if the password is right, without recording it in the history.
     */
    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), Duration.ofSeconds(15));
    }

    // Everything at once

    /** Root can be used now, whether Docker asks for it or not. */
    private boolean rooted() {
        return privilege.available() && !privilege.needsPassword();
    }

    /** For what tells more to root: as root when it is on, as this account otherwise. */
    private CommandEntry best(String command, Duration timeout) {
        if (undecided) {
            detectNow();
        }
        return rooted() ? runAsRoot(command, timeout) : run(command, timeout);
    }

    /**
     * One look at all the containers: how each one is, what it takes, whom it talks to.
     *
     * @param known what the facts of the look before are known by, empty the first time
     * @throws DockerRefused when Docker itself says that it gives nothing
     */
    public Pulse look(String known) {
        return OnlyReading.of(() -> lookNow(known));
    }

    private Pulse lookNow(String known) {
        CommandEntry entry = best(PulseCommands.read(known), ACTION_TIMEOUT).answered();
        if (!entry.success()) {
            throw new DockerRefused(entry.error().strip().lines().findFirst().orElse(Words.t("code {0}", entry.exitCode())));
        }
        Pulse pulse = PulseCommands.parse(entry.output());
        boolean runs = pulse.containers().stream().anyMatch(container -> container.state().isRunning());
        if (!runs || !pulse.work().isEmpty()) {
            return pulse;
        }
        // Docker lives somewhere this account sees nothing of, in a machine of its own: only Docker can measure them.
        Map<String, ContainerStats> stats = DockerCommands.parseStats(docker(DockerCommands.STATS).output());
        return new Pulse(pulse.containers().stream().map(container ->
                stats.containsKey(container.id()) ? container.withStats(stats.get(container.id()))
                : stats.containsKey(container.shortId()) ? container.withStats(stats.get(container.shortId())) : container).toList(), pulse.key(),
                pulse.facts(), pulse.machine(), pulse.work(), pulse.sockets());
    }

    /** What is around the containers: the firewall, the disk, how big the logs are, what Docker remembers of the last hours. */
    public Around around() {
        return OnlyReading.of(() -> AroundCommands.parse(best(AdminPath.with(AroundCommands.READ), ACTION_TIMEOUT).answered().output()));
    }

    /** The last thing each of these said, by its id. */
    public Map<String, String> lastWords(Collection<String> ids) {
        return ids.isEmpty() ? Map.of() : OnlyReading.of(() -> LogCommands.parseWords(docker(LogCommands.words(ids), ACTION_TIMEOUT).output()));
    }

    /** What the log of a container comes down to over a day. */
    public LogDigest digest(String id) {
        return OnlyReading.of(() -> LogCommands.parse(docker(LogCommands.digest(id), Duration.ofSeconds(40)).answered().output()));
    }

    /** What these containers wrote between two moments, each line after the name it is told by. */
    public CommandEntry logsBetween(Map<String, String> names, java.time.Instant from, java.time.Instant to, int most) {
        return OnlyReading.of(() -> docker(LogCommands.between(names, from, to, most), ACTION_TIMEOUT));
    }

    /** Pours all that these containers wrote into a file of this computer. */
    public CommandEntry saveLog(Map<String, String> names, OutputStream sink, LongConsumer received, BooleanSupplier cancelled) {
        boolean root = rooted() && needsRoot();
        String command = LogCommands.whole(names);
        Privilege.Command sent = root ? privilege.asRoot(command) : new Privilege.Command(command, null);
        return noted(connection.execInto(sent.command(), sent.input(), sink, received, cancelled, STACK_TIMEOUT), command, root, true);
    }

    /** Empties the log of a container, for root only. */
    public CommandEntry emptyLog(String path) {
        return runAsRoot(LogCommands.empty(path), ACTION_TIMEOUT);
    }

    /**
     * Changes what a container may take while it runs.
     *
     * @param memory in bytes, 0 to leave it as it is
     * @param cores  0 to leave them as they are
     * @param policy what Docker does when it ends, empty to leave it as it is
     */
    public CommandEntry limits(String id, long memory, double cores, String policy) {
        return docker(DockerCommands.limits(id, memory, cores, policy), ACTION_TIMEOUT);
    }

    // Versions

    /** Where a registry of the server's answers on this computer. */
    private synchronized String way(String place) throws IOException {
        Tunnel tunnel = near.get(place);
        if (tunnel == null || !tunnel.open()) {
            int colon = place.lastIndexOf(':');
            String host = colon < 0 ? place : place.substring(0, colon);
            int port = colon < 0 ? 443 : Integer.parseInt(place.substring(colon + 1));
            tunnel = connection.openTunnel(host.equals("localhost") ? "127.0.0.1" : host, port, 0);
            near.put(place, tunnel);
        }
        return tunnel.local();
    }

    /** The images as the server has them, by their id. */
    public Map<String, Versions.Local> locals(Collection<String> ids) {
        return ids.isEmpty() ? Map.of() : OnlyReading.of(() -> Versions.parse(docker(Versions.read(ids), ACTION_TIMEOUT).answered().output()));
    }

    /**
     * Asks where each image comes from which versions there are, several at a time. This computer asks, not the server.
     *
     * @param images  by the name each is asked for, as the server has it
     * @param onFound told on another thread, as each one answers
     */
    public void versions(Map<String, Versions.Local> images, Consumer<Versions.Found> onFound) {
        ExecutorService asking = Executors.newFixedThreadPool(Math.max(1, Math.min(6, images.size())), task -> {
            Thread thread = new Thread(task, "kubo-versions");
            thread.setDaemon(true);
            return thread;
        });
        images.forEach((image, local) -> asking.execute(() -> onFound.accept(Versions.look(registry, image, local))));
        asking.shutdown();
        try {
            if (!asking.awaitTermination(4, TimeUnit.MINUTES)) {
                asking.shutdownNow();
            }
        } catch (InterruptedException stopped) {
            asking.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /** All the versions of an image that are newer, the newest first. */
    public List<String> newer(String image) throws IOException {
        ImageName name = ImageName.of(image);
        return name == null || name.tag().isEmpty() ? List.of() : Tags.newer(name.tag(), registry.tags(name));
    }

    /** What the registries say of an image, the ones of this server included. */
    public Shelf shelf() {
        return new Shelf(registry);
    }

    /** What there is to fetch of an image for this server. */
    public Versions.Load load(String image, Versions.Local local) throws IOException {
        ImageName name = ImageName.of(image);
        if (name == null || name.tag().isEmpty()) {
            throw new IOException(image);
        }
        return Versions.load(registry.look(name, local.os(), local.arch()), local);
    }

    /** Closes what was opened to reach the registries of the server. */
    public synchronized void close() {
        near.values().forEach(connection::closeTunnel);
        near.clear();
    }

    // Jobs

    /**
     * How a container was made, to make it again with something changed. The journal does not keep what comes back: it holds passwords.
     *
     * @param id      its number or its name
     * @param imageId the image it is made from, empty when that is to be asked too
     */
    public Recipe recipe(String id, String imageId) {
        return OnlyReading.of(() -> {
            CommandEntry container = untold("docker inspect " + ShellQuote.quote(id), false, ACTION_TIMEOUT).answered();
            String from = imageId.isEmpty() ? Recipe.from(container.output()) : imageId;
            CommandEntry image = from.isEmpty() ? null : untold("docker image inspect " + ShellQuote.quote(from), false, ACTION_TIMEOUT);
            return Recipe.of(container.output(), image == null || !image.success() ? "" : image.output());
        });
    }

    /** What a file of the server says, whole; null when it cannot be read. */
    public String text(String path) {
        return OnlyReading.of(() -> {
            CommandEntry entry = untold("head -c 2000000 -- " + ShellQuote.quote(path), true, ACTION_TIMEOUT).answered();
            return entry.success() ? entry.output() : null;
        });
    }

    /** Whether a file is there, read or not. */
    public boolean there(String path) {
        return OnlyReading.of(() -> untold("[ -e " + ShellQuote.quote(path) + " ]", true, ACTION_TIMEOUT).answered().success());
    }

    /** Runs a command whose answer is nobody's log: the journal keeps that it ran, and how it ended. */
    private CommandEntry untold(String command, boolean asRoot, Duration timeout) {
        if (undecided) {
            detectNow();
        }
        boolean root = rooted() && (asRoot || needsRoot());
        Privilege.Command sent = root ? privilege.asRoot(command) : new Privilege.Command(command, null);
        return noted(connection.exec(sent.command(), sent.input(), timeout), command, root, true);
    }

    private CommandEntry noted(CommandEntry raw, String command, boolean root, boolean quiet) {
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, root, raw.exitCode(), raw.output(), raw.error(), raw.duration());
        commands.add(quiet ? new CommandEntry(raw.executedAt(), command, root, raw.exitCode(), "", raw.error(), raw.duration()) : entry,
                Origin.DOCKER);
        return entry;
    }

    /**
     * Has the server do a job of several steps by itself, and tells what it says until it ends. The job goes on when the line is cut.
     *
     * @param plain the orders it comes down to, for the journal
     */
    public CommandEntry job(String script, String plain, Consumer<Jobs.Told> onTold) {
        return follow(Jobs.START, script.getBytes(StandardCharsets.UTF_8), plain, onTold);
    }

    /** Takes up again a job whose line was cut. */
    public CommandEntry jobAgain(String folder, String plain, Consumer<Jobs.Told> onTold) {
        return follow(Jobs.again(folder), null, plain, onTold);
    }

    /** The end of a job was heard. */
    public void jobOver(String folder) {
        String command = Jobs.over(folder);
        Privilege.Command sent = rooted() ? privilege.asRoot(command) : new Privilege.Command(command, null);
        connection.exec(sent.command(), sent.input(), ACTION_TIMEOUT);
    }

    private CommandEntry follow(String command, byte[] script, String plain, Consumer<Jobs.Told> onTold) {
        boolean root = rooted();
        String sent = AdminPath.with(command);
        byte[] input = script;
        if (root) {
            Privilege.Command wrapped = script == null ? privilege.asRoot(sent) : privilege.asRootReadingInput(sent);
            sent = wrapped.command();
            input = joined(wrapped.input(), script);
        }
        return noted(connection.execWatching(sent, input, line -> {
            Jobs.Told told = Jobs.told(line);
            if (told != null) {
                onTold.accept(told);
            }
        }, STACK_TIMEOUT), plain, root, false);
    }

    private static byte[] joined(byte[] first, byte[] second) {
        if (first == null || second == null) {
            return first == null ? second : first;
        }
        byte[] both = java.util.Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    /** Pours what a volume or a folder holds into a file of this computer. */
    public CommandEntry pour(String from, List<String> paused, String was, OutputStream sink, LongConsumer received, BooleanSupplier cancelled) {
        boolean root = rooted();
        String command = AdminPath.with(Jobs.pour(from, paused, was));
        Privilege.Command sent = root ? privilege.asRoot(command) : new Privilege.Command(command, null);
        return noted(connection.execInto(sent.command(), sent.input(), sink, received, cancelled, STACK_TIMEOUT), "tar -czf - " + from, root, true);
    }

    /** Sends a file of this computer into a new volume. */
    public CommandEntry receive(String volume, Map<String, String> labels, InputStream file, LongConsumer sentSoFar, BooleanSupplier cancelled) {
        boolean root = rooted();
        String command = AdminPath.with(Jobs.receive(volume, labels));
        Privilege.Command sent = root ? privilege.asRootReadingInput(command) : new Privilege.Command(command, null);
        InputStream input = sent.input() == null ? file
                : new java.io.SequenceInputStream(new java.io.ByteArrayInputStream(sent.input()), file);
        return noted(connection.exec(sent.command(), input, sentSoFar, cancelled, STACK_TIMEOUT), "tar -xzf - (" + volume + ")", root, true);
    }

    /** The volumes that are copies made by Kubo. */
    public List<Volumes.Kept> copies() {
        return OnlyReading.of(() -> Volumes.parse(docker(Volumes.READ).answered().output()));
    }

    // Running commands

    private CommandEntry docker(String command) {
        return docker(command, null);
    }

    private CommandEntry docker(String command, Duration timeout) {
        if (undecided) {
            // Asked when the window opened and never answered: whether this account may talk to Docker is still to
            // be known, and guessing it would show a server without containers for as long as the window is open.
            detectNow();
        }
        return needsRoot() ? runAsRoot(command, timeout) : run(command, timeout);
    }

    /** The same, its lines handed over as they come: an image can take minutes to arrive. */
    private CommandEntry watch(String command, Consumer<String> onLine) {
        boolean rooted = needsRoot() && privilege.available() && !privilege.needsPassword();
        Privilege.Command sent = rooted ? privilege.asRoot(command) : null;
        CommandEntry raw = rooted ? connection.execWatching(sent.command(), sent.input(), onLine, STACK_TIMEOUT)
                : connection.execWatching(command, null, onLine, STACK_TIMEOUT);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, rooted, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, Origin.DOCKER);
        return entry;
    }

    private CommandEntry run(String command) {
        return run(command, null);
    }

    private CommandEntry run(String command, Duration timeout) {
        return run(command, timeout, false);
    }

    private CommandEntry run(String command, Duration timeout, boolean typed) {
        CommandEntry entry = timeout == null ? connection.exec(command) : connection.exec(command, null, timeout);
        commands.add(entry, Origin.DOCKER, typed);
        return entry;
    }

    private CommandEntry runAsRoot(String command) {
        return runAsRoot(command, null);
    }

    private CommandEntry runAsRoot(String command, Duration timeout) {
        return runAsRoot(command, timeout, false);
    }

    private CommandEntry runAsRoot(String command, Duration timeout, boolean typed) {
        // Root may be possible without being on yet. Running as the connected user then fails with docker's own
        // permission message, which is something the screen can show; asking Privilege for a wrapper it cannot
        // build would throw and kill the read.
        if (privilege == null || !privilege.available() || privilege.needsPassword()) {
            return run(command, timeout, typed);
        }
        Privilege.Command rooted = privilege.asRoot(command);
        Duration limit = timeout == null ? Duration.ofSeconds(15) : timeout;
        CommandEntry raw = connection.exec(rooted.command(), rooted.input(), limit);
        // The history shows the plain docker command and that it ran as root, never the sudo wrapper or password.
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, Origin.DOCKER, typed);
        return entry;
    }
}
