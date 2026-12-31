package com.kubo.network;

import com.kubo.command.AdminPath;
import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.command.CommandService.Origin;
import com.kubo.command.NoAnswer;
import com.kubo.command.OnlyReading;
import com.kubo.connection.ServerConnection;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.PortMapping;
import com.kubo.model.network.Certificate;
import com.kubo.model.network.Connection;
import com.kubo.model.network.Counter;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Identity;
import com.kubo.model.network.Jail;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Link;
import com.kubo.model.network.Naming;
import com.kubo.model.network.Resolvers;
import com.kubo.model.network.Route;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.PmApp;
import com.kubo.model.network.Risk;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.SiteDraft;
import com.kubo.model.network.Vhost;
import com.kubo.model.network.Voice;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.privilege.Privilege;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Reads the whole network path in one pass and cross-references it: UFW at the edge, the Nginx server blocks behind
 * it, the ports they forward to, and the PM2 applications, containers and daemons holding those ports.
 *
 * <p>UFW and Nginx normally answer only to root, so those two reads go through {@link Privilege} when the account
 * is not already root. Methods block: call them off the UI thread.
 */
public final class NetworkService {

    private static final Duration TIMEOUT = Duration.ofSeconds(20);
    private static final Duration ACTION_TIMEOUT = Duration.ofSeconds(45);

    private final ServerConnection connection;
    private final CommandService commands;
    private final Privilege privilege;
    private final DockerService docker;

    /** Held by whoever reads: what is kept from one reading to the next is for one at a time. */
    private final Object turn = new Object();
    /** Whether what is kept is to be asked again. Whoever reads next throws it away, never somebody else under a reading. */
    private volatile boolean stale;
    /** The last map, and when it was there. */
    private NetworkMap last;
    private Instant lastAt;

    /** The previous byte counters and when they were read. A rate needs two readings; this is the first one. */
    private Map<String, Counter> previousCounters = Map.of();
    private Instant countersReadAt;

    // What this server has, as opposed to what it is doing. Which firewall tool is installed, whether nginx is
    // there and what it serves, whether fail2ban is there: none of that changes in twelve seconds, and asking
    // every twelve seconds cost several sudo calls a cycle. Worse, when one of those was refused, the same
    // refusal came back in the log every twelve seconds and never a different answer.
    // These are null until the first look, and forget() puts them back to null. A refusal is kept too: it is an
    // answer, and repeating the question does not change it.
    private List<Firewall.Kind> firewallTools;
    /** Whether the firewall at work is firewalld, which is told of zones and not of numbers. */
    private boolean zoned;
    private Firewall firewallRefusal;
    private List<com.kubo.model.network.WebServer> webServers;
    private List<Vhost> nginxSites;
    private List<com.kubo.model.network.Upstream> nginxUpstreams;
    private String nginxProblem = "";
    private Boolean fail2banInstalled;
    private List<com.kubo.model.docker.DockerNetwork> dockerNets;
    /** The networks a container was on when they were read: another one means there is something new to read. */
    private final java.util.Set<String> netsSeen = new java.util.HashSet<>();
    private com.kubo.model.network.Edge edge;
    /** The address this session came from never changes. */
    private String client;
    /** The port of the server it came in by, null until it is asked. */
    private Integer door;
    /** The ports somebody of the internet was seen on. One visitor is enough, whenever it was. */
    private final java.util.Set<Integer> cameFromOutside = new java.util.TreeSet<>();
    /** Whether the last read went through sudo, so a change of root state can throw the rest away by itself. */
    private Boolean rootLastRead;
    /** Who talks to whom, seen since the last {@link #forget}. */
    private final TalkBook talks = new TalkBook();
    /** How they talk, for those somebody looks at. */
    private final VoiceBook voices = new VoiceBook();
    /** The application found behind each port PM2 holds: it is seen there only while somebody is on the line. */
    private final Map<Integer, String> behindPm2 = new HashMap<>();

    public NetworkService(ServerConnection connection, CommandService commands, Privilege privilege,
                          DockerService docker) {
        this.connection = Objects.requireNonNull(connection, "connection");
        this.commands = Objects.requireNonNull(commands, "commands");
        this.privilege = privilege;
        this.docker = docker;
    }

    /**
     * Throws away everything read once and kept, so the next read asks the server again.
     *
     * <p>Called on a re-read and after anything Kubo changes on the server. It is also done here, without being
     * asked, when root is turned on or off: that is the one thing that turns "only root may read this" into an
     * answer.
     */
    public void forget() {
        stale = true;
    }

    /** Reads with what is kept, one at a time. */
    private <T> T kept(Supplier<T> reading) {
        synchronized (turn) {
            if (stale) {
                stale = false;
                clear();
            }
            return OnlyReading.of(reading);
        }
    }

    private void clear() {
        last = null;
        firewallTools = null;
        firewallRefusal = null;
        webServers = null;
        nginxSites = null;
        nginxUpstreams = null;
        nginxProblem = "";
        fail2banInstalled = null;
        dockerNets = null;
        netsSeen.clear();
        edge = null;
        ways = null;
        talks.forget();
        behindPm2.clear();
    }

    /**
     * The names people type to reach what runs here, kept until {@link #forget}: they are written in files and on
     * containers, and change when somebody changes them.
     */
    private List<com.kubo.model.network.Way> readWays(List<DockerContainer> containers) {
        if (ways == null) {
            boolean proxy = webServersNow().stream().anyMatch(one -> one.running()
                    && one.kind() != com.kubo.model.network.WebServer.Kind.NGINX);
            try {
                ways = docker == null || docker.hiddenWithoutRoot() || containers.isEmpty() && !proxy ? List.of()
                        : docker.ways();
            } catch (NoAnswer unsaid) {
                return List.of();
            } catch (RuntimeException unread) {
                ways = List.of();
            }
        }
        return ways;
    }

    private List<com.kubo.model.network.Way> ways;

    /**
     * True when reading the firewall and the web configuration needs a sudo password Kubo does not have yet.
     */
    public boolean needsPassword() {
        return privilege != null && privilege.needsPassword();
    }

    /**
     * Checks a sudo password with a harmless command, without recording it.
     */
    public CommandEntry verify(Privilege.Command command) {
        return connection.exec(command.command(), command.input(), TIMEOUT);
    }

    /**
     * Reads every source and returns the correlated map. Sources that are absent or unreadable leave a note rather
     * than failing the whole read.
     *
     * @throws NoAnswer when the server did not say what listens on it, or what it serves
     */
    public NetworkMap read() {
        return kept(() -> {
            NetworkMap map = readNow();
            last = map;
            lastAt = Instant.now();
            return map;
        });
    }

    /** The last map when it is no older than that, or is being read; a new one else. Two screens that open together ask the server once. */
    public NetworkMap recent(Duration within) {
        return kept(() -> last != null && rootLastRead == usesSudo() && lastAt.plus(within).isAfter(Instant.now()) ? last : read());
    }

    private NetworkMap readNow() {
        boolean root = usesSudo();
        if (rootLastRead != null && rootLastRead != root) {
            clear();
        }
        rootLastRead = root;
        List<String> notes = new ArrayList<>();
        // One command for everything the machine reports. The connection runs commands one at a time, so six
        // reads meant six waits and anything asked for meanwhile queued behind them. Through sudo, because
        // ss only names a process it is allowed to read: without that every row said "not named without root",
        // including with root mode on.
        String machine = runAsRoot(LinkCommands.MACHINE, TIMEOUT).answered().output();
        List<ListeningSocket> sockets =
                NetworkCommands.parseSockets(LinkCommands.section(machine, "sockets"));
        if (sockets.stream().noneMatch(socket -> socket.hasPid() || !socket.unit().isEmpty())) {
            notes.add("No process could be named for the listening ports. Naming another user's process needs root.");
        }

        CommandEntry apps = run(NetworkCommands.PM2);
        List<PmApp> pm2 = NetworkCommands.parsePm2(apps.output());
        if (!apps.ran()) {
            notes.add("PM2 did not answer, so its applications are not named here.");
        }

        Firewall firewall = readFirewall(notes);
        firewall = closeExpired(firewall, notes);
        List<Vhost> vhosts = readNginx(notes);

        List<DockerContainer> containers = docker == null ? List.<DockerContainer>of() : safeContainers(notes);
        if (docker != null && docker.hiddenWithoutRoot()) {
            notes.add("Docker refuses this account, so its containers are not named here. Turn on root to see "
                    + "them, or add this account to the docker group.");
        }

        Identity identity = readIdentity(machine);
        TalkCommands.Read talk = readConnections(sockets, notes);
        List<Connection> connections = talk.connections();
        Kin kin = new Kin(talk.parents(), pm2);
        List<Jail> jails = readJails(notes);
        com.kubo.model.network.Edge edge = readEdge(identity, connections, jails, sockets, notes);
        List<Endpoint> endpoints = correlate(sockets, socket -> appOf(socket, kin, pm2, connections), containers,
                vhosts, upstreamsNow(), firewall).stream().map(edge::judge).toList();
        List<Risk> risks = risksOf(endpoints);

        Map<String, Counter.Rate> rates = readRates(machine);
        if (connections.isEmpty() && !sockets.isEmpty()) {
            notes.add("No open connection read.");
        }

        // Certificates are not read here. They change once every few months, and this runs every twelve
        // seconds. The edge card asks for them when it opens.
        // Which of them run is read every time, so a container stopped since is not drawn plugged in.
        java.util.Set<String> running = docker == null || docker.hiddenWithoutRoot() ? null
                : containers.stream().filter(container -> container.state().isRunning())
                        .map(DockerContainer::name).collect(java.util.stream.Collectors.toSet());
        Map<String, List<PortMapping>> ports = new java.util.LinkedHashMap<>();
        if (running != null) {
            containers.stream().filter(container -> container.state().isRunning())
                    .forEach(container -> ports.put(container.name(), container.ports()));
        }
        Naming naming = Naming.of(identity, dockerNetworks(containers), running, ports).calling(containers);
        List<com.kubo.model.network.Way> names = readWays(containers);
        return new NetworkMap(firewall, vhosts, endpoints, pm2, risks, notes, identity, rates, jails, List.of(), naming,
                edge, names, talks.read(talk, endpoints, naming, kin, pm2, TalkBook.routes(vhosts, upstreamsNow()), names,
                        Instant.now()));
    }

    /** The application of PM2 that answers on a socket, or null when it is something else. */
    private PmApp appOf(ListeningSocket socket, Kin kin, List<PmApp> apps, List<Connection> connections) {
        if (!Kin.heldByPm2(socket)) {
            return socket.hasPid() ? kin.app(socket.pid()).orElse(null) : null;
        }
        PmApp app = kin.behind(socket.port(), connections).orElse(null);
        if (app == null) {
            String known = behindPm2.get(socket.port());
            return apps.stream().filter(one -> one.name().equals(known)).findFirst().orElse(null);
        }
        behindPm2.put(socket.port(), app.name());
        return app;
    }

    /**
     * What is in front of the server, read once and kept until {@link #forget}. Who came through it is looked at
     * every time: a router says nothing of the ports it lets in, a visitor does.
     */
    private com.kubo.model.network.Edge readEdge(Identity identity, List<Connection> connections, List<Jail> jails,
                                                 List<ListeningSocket> sockets, List<String> notes) {
        com.kubo.model.network.Edge edge = this.edge;
        if (edge == null) {
            CommandEntry front = runAsRoot(EdgeCommands.READ, TIMEOUT);
            // Nobody came to this computer by a session: only its own addresses tell.
            edge = EdgeCommands.parse(front.output(), identity, connection.here() ? "127.0.0.1" : cameFrom());
            if (front.ran()) {
                this.edge = edge;
            } else {
                notes.add("Tunnels and private networks not read: " + firstLine(front.error()));
            }
        }
        if (!edge.behind()) {
            return edge;
        }
        connections.stream().filter(Connection::fromTheInternet)
                .filter(one -> !com.kubo.model.network.Edge.near(identity, one.remoteAddress()))
                .forEach(one -> cameFromOutside.add(one.localPort()));
        // An address of the internet banned for trying to sign in did come as far as sshd.
        boolean tried = jails.stream().filter(jail -> jail.name().startsWith("sshd")).flatMap(jail ->
                jail.banned().stream()).anyMatch(address -> com.kubo.model.server.ListeningPort.exposureOf(address)
                == com.kubo.model.server.ListeningPort.Exposure.PUBLIC
                && !com.kubo.model.network.Edge.near(identity, address));
        if (tried) {
            sockets.stream().filter(socket -> socket.processName().equals("sshd"))
                    .forEach(socket -> cameFromOutside.add(socket.port()));
        }
        return edge.with(cameFromOutside);
    }

    /**
     * Where the server sits on the network. None of this needs root.
     *
     * <p>Each reading is asked for as JSON and read from the plain output when that comes back empty, which is
     * what an iproute2 older than 2018 gives.
     */
    private Identity readIdentity(String machine) {
        List<Link> links = LinkCommands.parseLinksJson(LinkCommands.section(machine, "links"));
        if (links.isEmpty()) {
            // Only an iproute2 older than 2018 lands here, and only then does it cost a second round trip.
            links = LinkCommands.parseLinksText(run(LinkCommands.LINKS_TEXT).answered().output());
        }
        List<Route> routes = LinkCommands.parseRoutesJson(LinkCommands.section(machine, "routes"));
        if (routes.isEmpty()) {
            routes = LinkCommands.parseRoutesText(run(LinkCommands.ROUTES_TEXT).answered().output());
        }
        Resolvers resolvers = LinkCommands.parseResolvers(LinkCommands.resolverSections(machine));
        // The address the operator typed to get here. It is the one address known to work from outside, and it
        // costs nothing: no third party is asked, which is the whole point.
        String reachedAt = connection.target() == null ? "" : connection.target().host();
        return new Identity(links, routes, resolvers, reachedAt);
    }

    /**
     * What is connected right now, on the server and in its containers. The ports this server listens on decide which
     * end called.
     */
    private TalkCommands.Read readConnections(List<ListeningSocket> sockets, List<String> notes) {
        java.util.Set<Integer> listening = new LinkedHashSet<>();
        for (ListeningSocket socket : sockets) {
            listening.add(socket.port());
        }
        // Root, because only root can name the process holding a connection.
        //
        // This used to read as root, find nothing, and read again as the connected user, because on a real
        // server root came back empty while the ordinary user saw everything. That was never a sudo problem:
        // the parser counted columns, and root filling in the process field moved the column it counted to.
        // With that fixed, an empty answer here means an idle server, and asking a second time would be one
        // more command every twelve seconds for a question already answered.
        CommandEntry elevated = runAsRoot(TalkCommands.READ, TIMEOUT);
        TalkCommands.Read read = TalkCommands.parse(elevated.output(), listening);
        if (read.connections().isEmpty() && !elevated.success()) {
            String said = elevated.error();
            notes.add("The open connections could not be read."
                    + (said.isBlank() ? "" : " The server said: " + firstLine(said)));
        }
        return read;
    }

    /**
     * How they talk now, and in the last minute as far as it was listened to. Meant to be asked again and again, from
     * one thread, while somebody looks: it is one short command, without root, whatever is asked for.
     *
     * @return what was heard, without those that have too many connections to be listened to, or that are out of reach:
     *         a container Docker says nothing of; null when the server did not answer
     */
    public Map<Voice.Between, Voice> listen(java.util.Collection<Voice.Between> wanted) {
        return OnlyReading.of(() -> listenNow(wanted));
    }

    private Map<Voice.Between, Voice> listenNow(java.util.Collection<Voice.Between> wanted) {
        TalkBook.Ears ears = talks.ears();
        java.util.Set<Integer> ports = ears == null ? java.util.Set.of() : ears.ports(wanted);
        java.util.Set<Integer> boxes = ears == null ? java.util.Set.of() : ears.boxes(wanted);
        if (ports.isEmpty() && boxes.isEmpty()) {
            return Map.of();
        }
        CommandEntry entry = connection.exec(VoiceCommands.listen(ports, boxes), null, TIMEOUT);
        commands.add(entry, CommandService.Origin.MONITOR);
        VoiceCommands.Heard heard = VoiceCommands.parse(entry.output());
        if (heard.open().isEmpty() && heard.crowd().isEmpty() && !entry.error().isBlank() || !entry.success()) {
            return null;
        }
        return voices.hear(heard, ports, wanted, ears, heard.at() >= 0 ? heard.at() : System.nanoTime() / 1e9);
    }

    /** True when acting as root means going through sudo rather than already being root. */
    private boolean usesSudo() {
        return privilege != null && privilege.available() && !privilege.needsPassword();
    }

    private static String firstLine(String text) {
        return text == null ? "" : text.strip().lines().findFirst().orElse("");
    }

    /**
     * Bytes per second per interface, from this reading and the one before it.
     *
     * <p>Empty on the first read of a session, and after any reading where a counter went backwards. Showing
     * nothing is right there: a made-up first value would be a number the reader has no way to check.
     */
    private Map<String, Counter.Rate> readRates(String machine) {
        Instant now = Instant.now();
        Map<String, Counter> current = new HashMap<>();
        for (Counter counter : TrafficCommands.parseCounters(LinkCommands.section(machine, "counters"))) {
            current.put(counter.device(), counter);
        }
        Map<String, Counter.Rate> rates = new HashMap<>();
        if (countersReadAt != null) {
            Duration elapsed = Duration.between(countersReadAt, now);
            for (Counter counter : current.values()) {
                Counter.Rate rate = counter.since(previousCounters.get(counter.device()), elapsed);
                if (rate != Counter.Rate.NONE) {
                    rates.put(counter.device(), rate);
                }
            }
        }
        previousCounters = Map.copyOf(current);
        countersReadAt = now;
        return rates;
    }

    /**
     * The fail2ban jails. Its socket is root-owned on every install Kubo has seen, so this goes through sudo.
     */
    /**
     * Every address this server has shut out, with when and how often.
     *
     * <p>Two sources, folded together. fail2ban's own database knows the dates and the counts, and needs root.
     * The firewall's deny rules are already read for the map, and are the ones that stay until somebody takes
     * them away.
     *
     * @param notes told why the history could not be read, when that is the case
     */
    public List<com.kubo.model.network.BlockedAddress> blocked(List<String> notes) {
        return kept(() -> blockedNow(notes));
    }

    private List<com.kubo.model.network.BlockedAddress> blockedNow(List<String> notes) {
        Firewall wall = readFirewall(notes);
        List<com.kubo.model.network.BlockedAddress> found = new java.util.ArrayList<>();

        // What fail2ban says is banned at this moment, which it answers without any database at all. This is
        // the floor: a machine with no sqlite3 still shows who is shut out, it just cannot say since when or
        // how often. Reporting nothing here because the history was unreadable was the worse of the two
        // wrong answers, because the screen looked like a server nobody was attacking.
        for (Jail jail : readJails(notes)) {
            for (String address : jail.banned()) {
                found.add(new com.kubo.model.network.BlockedAddress(address, jail.name(),
                        com.kubo.model.network.BlockedAddress.Source.FAIL2BAN, null, null, 1, 0, true));
            }
        }

        CommandEntry history = runAsRoot(GuardCommands.HISTORY, TIMEOUT);
        String output = history.output();
        String problem = history.ran() ? GuardCommands.historyProblem(output)
                : "Ban history not read: " + firstLine(history.error());
        if (!problem.isEmpty() && notes != null) {
            notes.add(problem);
        }
        // The dates and the counts, when the database can be read. Merging folds these onto the rows above.
        found.addAll(GuardCommands.parseHistory(output));
        // What the firewall is holding out on its own. These have no date and no count: a rule does not
        // remember when it was written, and saying so is better than inventing one.
        for (String from : refused(wall)) {
            found.add(new com.kubo.model.network.BlockedAddress(from, "",
                    com.kubo.model.network.BlockedAddress.Source.FIREWALL, null, null, 1, 0, true));
        }
        if (found.isEmpty()) {
            // Nobody to show because the server did not answer is not a server that blocks nobody.
            history.answered();
        }
        return List.copyOf(found);
    }

    /** The addresses a rule keeps out. A network of the server that does not come to one port is nobody who was shut out. */
    static List<String> refused(Firewall wall) {
        return wall.rules().stream().filter(rule -> rule.comesIn() && !rule.action().letsThrough() && rule.from() != null)
                .filter(rule -> rule.place().zone().isEmpty() || rule.place().outside())
                .filter(rule -> rule.source().matches("[0-9A-Fa-f.:]{3,45}(/\\d{1,3})?"))
                .filter(rule -> rule.ports().isEmpty() || !rule.source().contains("/")
                        || com.kubo.model.server.ListeningPort.exposureOf(rule.source().replaceFirst("/.*", ""))
                        != com.kubo.model.server.ListeningPort.Exposure.INTERNAL)
                .map(com.kubo.model.network.FirewallRule::source).toList();
    }

    private List<Jail> readJails(List<String> notes) {
        // A server without fail2ban is asked once, not every cycle: what is banned changes, what is installed
        // does not.
        if (Boolean.FALSE.equals(fail2banInstalled)) {
            return List.of();
        }
        CommandEntry watched = runAsRoot(GuardCommands.WATCH, TIMEOUT);
        if (!watched.ran()) {
            notes.add("fail2ban did not answer: " + firstLine(watched.error()));
            return List.of();
        }
        String output = watched.output();
        fail2banInstalled = GuardCommands.installed(output);
        if (!fail2banInstalled) {
            return List.of();
        }
        List<Jail> jails = GuardCommands.parseJails(output);
        if (jails.isEmpty()) {
            notes.add("fail2ban is installed but its status could not be read. Reading it needs root.");
        }
        return jails;
    }

    /**
     * The certificates Nginx points at, read once each however many server blocks share them.
     */
    public List<Certificate> certificates(List<Vhost> vhosts) {
        return OnlyReading.of(() -> certificatesNow(vhosts));
    }

    private List<Certificate> certificatesNow(List<Vhost> vhosts) {
        java.util.Set<String> files = new LinkedHashSet<>();
        for (Vhost vhost : vhosts) {
            if (!vhost.certificate().isBlank()) {
                files.add(vhost.certificate());
            }
        }
        if (files.isEmpty()) {
            return List.of();
        }
        // Private keys are root-only and so, on many installs, is the directory the certificate sits in.
        return GuardCommands.parseCertificates(
                runAsRoot(GuardCommands.certificates(List.copyOf(files)), TIMEOUT).answered().output());
    }

    /**
     * The networks of Docker with who is on each: they give a bridge the name somebody wrote in a compose file, and
     * say what is closed.
     *
     * <p>How they are made is read once, since none of it moves after, and again as soon as a container is on one that
     * was not there. Who is on them comes with the containers.
     */
    private List<com.kubo.model.docker.DockerNetwork> dockerNetworks(List<DockerContainer> containers) {
        if (docker == null) {
            return List.of();
        }
        List<String> on = containers.stream().flatMap(container -> container.networks().stream()).distinct().toList();
        if (dockerNets == null || !netsSeen.containsAll(on)) {
            try {
                dockerNets = docker.networksMade();
                netsSeen.addAll(on);
            } catch (NoAnswer unsaid) {
                // Asked again next time; what was read before still holds.
            } catch (RuntimeException e) {
                dockerNets = List.of();
                netsSeen.addAll(on);
            }
        }
        return dockerNets == null ? List.of() : dockerNets.stream().map(network -> network.withContainers(containers.stream()
                .filter(container -> container.networks().contains(network.name())).map(DockerContainer::name).toList())).toList();
    }

    /**
     * Docker is a nice-to-have here: when it is absent or refuses, the map is built without container identities.
     */
    private List<DockerContainer> safeContainers(List<String> notes) {
        try {
            return docker.list();
        } catch (NoAnswer unsaid) {
            notes.add("Docker did not answer, so its containers are not named here.");
            return List.of();
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    /**
     * Reads whichever firewall this server runs. UFW first because it is the one Kubo can also change, then
     * firewalld, then the raw tables. The first tool that gives a usable answer wins; a tool that is present but
     * unreadable stops the search, since falling through to a lower-level view of the same rules would only produce
     * a second unreliable answer.
     */
    /**
     * Deletes the rules Kubo opened for a time whose time is up, when systemd's timer has not: after a reboot, or
     * on a server without systemd-run. Only as root, and only Kubo's own rules, known by their comment.
     */
    private Firewall closeExpired(Firewall firewall, List<String> notes) {
        List<com.kubo.model.network.FirewallRule> expired = firewall.expired(java.time.Instant.now());
        if (expired.isEmpty() || firewall.kind() != Firewall.Kind.UFW && firewall.kind() != Firewall.Kind.WINDOWS) {
            return firewall;
        }
        if (!usesSudo()) {
            notes.add(expired.size() + (expired.size() == 1 ? " timed rule" : " timed rules") + " to close: needs root.");
            return firewall;
        }
        CommandEntry deleted = runAsRoot(NetworkCommands.ufwDeleteRules(expired.stream()
                .map(com.kubo.model.network.FirewallRule::index).toList()), ACTION_TIMEOUT);
        if (!deleted.success()) {
            notes.add("A rule opened for a time could not be closed: " + firstLine(deleted.error()));
            return firewall;
        }
        return readFirewall(notes);
    }

    private Firewall readFirewall(List<String> notes) {
        try {
            return firewallNow(notes);
        } catch (NoAnswer unsaid) {
            // Not kept either: the look is made again next time.
            notes.add(Firewall.unchecked().problem());
            return Firewall.unchecked();
        }
    }

    private Firewall firewallNow(List<String> notes) {
        // Asked as root. On plenty of servers /usr/sbin/nft and /usr/sbin/iptables are executable by root
        // only, and command -v answers nothing for anybody else. Looking as the connected user and concluding
        // "no firewall" from that is how this screen came to tell a protected server it was wide open.
        // Root said no last time. Asking again on every cycle put the same refusal in the log every twelve
        // seconds and never produced a different answer; turning root on throws this away by itself.
        if (firewallRefusal != null) {
            notes.add(firewallRefusal.problem());
            return firewallRefusal;
        }
        if (firewallTools == null) {
            CommandEntry found = runAsRoot(FirewallCommands.DETECT, TIMEOUT);
            if (!found.success()) {
                // The look itself failed. That is not the same as finding nothing, and it must not read as it.
                // Not kept: unlike a refusal, this one is worth asking again.
                notes.add(Firewall.unchecked().problem());
                return Firewall.unchecked();
            }
            firewallTools = FirewallCommands.parseTools(found.output());
        }
        // Which tool is installed was found once. What it is enforcing is read on every cycle: those are rules
        // somebody can change, including from this screen.
        List<Firewall.Kind> tools = firewallTools;
        if (tools.isEmpty()) {
            notes.add(Firewall.absent().problem());
            return Firewall.absent();
        }
        Firewall firewall = Firewall.absent();
        Firewall off = null;
        for (Firewall.Kind kind : tools) {
            firewall = switch (kind) {
                case UFW, WINDOWS, MAC -> FirewallCommands.parseUfw(runAsRoot(FirewallCommands.UFW, TIMEOUT).answered().output());
                case FIREWALLD ->
                        FirewallCommands.parseFirewalld(runAsRoot(FirewallCommands.FIREWALLD, TIMEOUT).answered().output());
                case NFTABLES ->
                        FirewallCommands.parseNftables(runAsRoot(FirewallCommands.NFTABLES, TIMEOUT).answered().output());
                case IPTABLES ->
                        FirewallCommands.parseIptables(runAsRoot(FirewallCommands.IPTABLES, TIMEOUT).answered().output());
                case NONE -> Firewall.absent();
            };
            // A tool that is enforcing, or that cannot be read, is the answer: there is no point asking iptables
            // what UFW already told us, and no point pretending a lower layer is clearer.
            if (firewall.state() != Firewall.State.INACTIVE) {
                break;
            }
            off = off == null && firewall.canBeSwitched() ? firewall : off;
        }
        if (off != null && firewall.state() == Firewall.State.INACTIVE) {
            // Nothing is at work: the one that can be switched on again is the one to name, not what lies under it.
            firewall = off;
        }
        zoned = firewall.kind() == Firewall.Kind.FIREWALLD;
        if (firewall.state() == Firewall.State.UNREADABLE) {
            firewall = withoutRoot(firewall);
        }
        if (firewall.state() == Firewall.State.UNREADABLE || firewall.state() == Firewall.State.UNRECOGNISED) {
            firewallRefusal = firewall;
        }
        String problem = firewall.problem();
        if (!problem.isEmpty()) {
            notes.add(problem);
        }
        return firewall;
    }

    /**
     * The rules needed root and did not get it. Their content cannot be had any other way, but whether the firewall
     * is switched on can be, and that is most of what someone wants to know: "running, rules need root" is a far
     * more useful answer than "unknown", and "switched off" is the one that actually needs acting on.
     */
    private Firewall withoutRoot(Firewall firewall) {
        FirewallCommands.Liveness liveness =
                FirewallCommands.parseLiveness(run(FirewallCommands.liveness(firewall.kind())).answered().output());
        return switch (liveness) {
            case RUNNING -> Firewall.of(firewall.kind(), Firewall.State.UNRECOGNISED);
            case STOPPED -> Firewall.of(firewall.kind(), Firewall.State.INACTIVE);
            case UNKNOWN -> firewall;
        };
    }

    /**
     * Which web servers are on this machine, read once and kept.
     *
     * <p>Cheap, needs no root, and runs before anything else on the screen, because every other answer about
     * the web depends on knowing whether there is an Nginx here at all.
     */
    public List<com.kubo.model.network.WebServer> webServers() {
        return kept(() -> webServersNow());
    }

    private List<com.kubo.model.network.WebServer> webServersNow() {
        if (webServers == null) {
            webServers = com.kubo.model.network.WebServer.parse(
                    run(NetworkCommands.WEB_SERVERS).answered().output());
        }
        return webServers;
    }

    /**
     * The domains this server serves, read once and kept.
     *
     * <p>{@code nginx -T} prints every configuration file on the server and needs root to do it, so it is the
     * longest read on this screen. It is also a configuration: it changes when somebody edits it, not on its own.
     * Kubo asks once, keeps the answer, and asks again when the operator re-reads or changes something, which is
     * what {@link #forget()} is for.
     */
    private List<Vhost> readNginx(List<String> notes) {
        if (nginxSites == null) {
            lookForNginx();
        }
        if (!nginxProblem.isEmpty()) {
            notes.add(nginxProblem);
        }
        return nginxSites;
    }

    private void lookForNginx() {
        nginxProblem = "";
        nginxUpstreams = List.of();
        if (!com.kubo.model.network.WebServer.hasNginx(webServersNow())) {
            // Not an empty answer: whatever else is serving this machine is named, so the screen can say which
            // rather than leave somebody to read "no Nginx" as "no web server".
            nginxProblem = com.kubo.model.network.WebServer.noteFor(webServersNow());
            nginxSites = List.of();
            return;
        }
        CommandEntry entry = runAsRoot(NetworkCommands.NGINX, TIMEOUT).answered();
        nginxUpstreams = NetworkCommands.parseUpstreams(entry.output());
        List<Vhost> vhosts = NetworkCommands.parseNginx(entry.output());
        if (vhosts.isEmpty()) {
            // `nginx -T` needs root, but the configuration files themselves are usually world-readable, so the
            // server blocks can often be had anyway. This is only a fallback: it misses whatever an include pulls
            // in from somewhere unusual, which is exactly what -T exists to resolve.
            String files = run(NetworkCommands.NGINX_FILES, TIMEOUT).answered().output();
            vhosts = NetworkCommands.parseNginx(files);
            nginxUpstreams = NetworkCommands.parseUpstreams(files);
        }
        if (vhosts.isEmpty() && !entry.success()) {
            nginxProblem = usesSudo() ? "Nginx configuration not read." : "Nginx configuration needs ROOT.";
        }
        nginxSites = vhosts;
    }

    /**
     * The heart of the screen: gives every socket an identity and the domains that reach it.
     */
    public static List<Endpoint> correlate(List<ListeningSocket> sockets, List<PmApp> pm2,
                                           List<DockerContainer> containers, List<Vhost> vhosts,
                                           Firewall firewall) {
        Kin kin = new Kin(Map.of(), pm2);
        return correlate(sockets, socket -> (Kin.heldByPm2(socket) ? kin.behind(socket.port(), List.of())
                : kin.app(socket.pid())).orElse(null), containers, vhosts, List.of(), firewall);
    }

    /**
     * @param appOf the application of PM2 that answers on a socket, or null
     * @param pools the names nginx has for several servers, which its sites can send to
     */
    private static List<Endpoint> correlate(List<ListeningSocket> sockets, Function<ListeningSocket, PmApp> appOf,
                                            List<DockerContainer> containers, List<Vhost> vhosts,
                                            List<com.kubo.model.network.Upstream> pools, Firewall firewall) {
        // A container's process is not visible to ss on the host, so containers are matched on their published port.
        Map<Integer, DockerContainer> byPublishedPort = new HashMap<>();
        for (DockerContainer container : containers) {
            for (PortMapping mapping : container.publishedPorts()) {
                byPublishedPort.putIfAbsent(mapping.hostPort(), container);
            }
        }

        List<Endpoint> endpoints = new ArrayList<>();
        for (ListeningSocket socket : sockets) {
            ServiceOwner owner = ownerOf(socket, appOf.apply(socket), byPublishedPort);
            List<Vhost> servedBy = vhosts.stream().filter(site -> TalkBook.serves(site, socket.port(), pools))
                    .toList();
            endpoints.add(new Endpoint(socket, owner, servedBy, Endpoint.reachOf(socket, owner, firewall)));
        }
        endpoints.sort(Comparator.comparingInt(Endpoint::port)
                .thenComparing(endpoint -> endpoint.socket().bindAddress()));
        return List.copyOf(endpoints);
    }

    /** What the ports are worth worrying about, worst first; a port held in IPv4 and in IPv6 is one worry. */
    public static List<Risk> risksOf(List<Endpoint> endpoints) {
        Map<String, Risk> risks = new java.util.LinkedHashMap<>();
        endpoints.stream().map(Risk::of).flatMap(java.util.Optional::stream)
                .forEach(risk -> risks.putIfAbsent(risk.level() + "|" + risk.port() + "|" + risk.title(), risk));
        return risks.values().stream().sorted(Comparator.comparing(Risk::level).thenComparingInt(Risk::port))
                .toList();
    }

    private static ServiceOwner ownerOf(ListeningSocket socket, PmApp app,
                                        Map<Integer, DockerContainer> byPublishedPort) {
        if (app != null) {
            return new ServiceOwner(ServiceOwner.Kind.PM2, app.name(),
                    "pm2 · " + app.status() + " · " + app.restarts() + " restarts", app.name(), socket.pid());
        }
        String process = socket.processName().toLowerCase(Locale.ROOT);
        DockerContainer container = byPublishedPort.get(socket.port());
        // docker-proxy holds the host side of a published container port.
        if (container != null && (process.contains("docker") || process.isEmpty())) {
            return new ServiceOwner(ServiceOwner.Kind.DOCKER, container.name(), container.image(),
                    container.id(), socket.pid());
        }
        if (Kin.heldByPm2(socket)) {
            // Several applications share its ports and nobody was seen on this one: PM2, whatever its version.
            return ServiceOwner.system("pm2", socket.pid());
        }
        return ServiceOwner.of(socket.processName(), socket.unit(), socket.pid());
    }

    // Actions

    /**
     * Opens a port, to everyone or to each of the sources, for a time or for good. See
     * {@link NetworkCommands#ufwOpen}.
     *
     * @param until when it closes, or null to stay
     */
    public CommandEntry open(java.util.List<String> sources, int port, Protocol protocol, java.time.Instant until) {
        long now = java.time.Instant.now().getEpochSecond();
        long end = until == null ? 0 : until.getEpochSecond();
        if (zoned) {
            // firewalld closes by itself what is opened for a time, and forgets it when it starts again.
            long seconds = end == 0 ? 0 : Math.max(1, end - now);
            return zones(orders -> some(sources).forEach(source -> orders.open(source.isEmpty() ? orders.outside() : orders.of(source), source,
                    port, NetworkCommands.suffix(protocol), seconds)));
        }
        return runAsRoot(NetworkCommands.ufwOpen(sources, port, protocol, end, now), ACTION_TIMEOUT);
    }

    /**
     * The address this computer reaches the server from, as the server sees it: what a rule for "this computer"
     * names. Empty when the server does not say.
     */
    public String clientAddress() {
        return OnlyReading.of(() -> clientAddressNow());
    }

    private String clientAddressNow() {
        CommandEntry entry = run("printf '%s' \"${SSH_CLIENT%% *}\"").answered();
        String address = entry.output().strip();
        try {
            GuardCommands.checkedAddress(address);
            return address;
        } catch (IllegalArgumentException e) {
            return "";
        }
    }

    /** The same, asked once: the address this session came from does not change while it is open. */
    public String cameFrom() {
        return OnlyReading.of(() -> cameFromNow());
    }

    private String cameFromNow() {
        if (client == null) {
            client = clientAddress();
        }
        return client;
    }

    /**
     * The port of the server this session came in by, asked once. It is not always the one that was dialled: a router or a
     * published port may stand in between. 0 when the server does not say.
     */
    public int cameInBy() {
        return OnlyReading.of(() -> {
            if (door == null) {
                String[] words = run("printf '%s' \"$SSH_CONNECTION\"").answered().output().strip().split("\\s+");
                door = words.length == 4 && words[3].matches("\\d{1,5}") ? Integer.parseInt(words[3]) : 0;
            }
            return door;
        });
    }

    public CommandEntry allow(int port, Protocol protocol) {
        return zoned ? open(java.util.List.of(), port, protocol, null)
                : runAsRoot(NetworkCommands.ufwAllow(port, protocol), ACTION_TIMEOUT);
    }

    public CommandEntry closePort(int port, Protocol protocol) {
        return zoned ? zones(orders -> orders.let(orders.outside(), "", port, NetworkCommands.suffix(protocol), false, 0))
                : runAsRoot(NetworkCommands.ufwDeleteAllow(port, protocol), ACTION_TIMEOUT);
    }

    /** The addresses somebody named, or everybody, as an empty one, when there are none. */
    private static java.util.List<String> some(java.util.List<String> sources) {
        return sources == null || sources.isEmpty() ? java.util.List.of("")
                : sources.stream().map(GuardCommands::checkedAddress).toList();
    }

    /**
     * Changes firewalld, now and after a restart. What it says is read anew first: what has to be told depends on what is
     * already there.
     */
    private CommandEntry zones(java.util.function.Consumer<ZoneOrders> what) {
        Firewall wall = FirewallCommands.parseFirewalld(OnlyReading.of(() -> runAsRoot(FirewallCommands.FIREWALLD, TIMEOUT)
                .answered().output()));
        if (!wall.isEnforcing()) {
            // It was stopped since, or does not answer this account: it says which itself, and nothing is changed blind.
            return runAsRoot("firewall-cmd --state; exit 1", ACTION_TIMEOUT);
        }
        ZoneOrders orders = new ZoneOrders(wall);
        what.accept(orders);
        return runAsRoot(orders.script(), ACTION_TIMEOUT);
    }

    /**
     * Opens a port to one source address instead of to the world.
     *
     * @throws IllegalArgumentException when the source is not an address
     */
    public CommandEntry allowFrom(String source, int port, Protocol protocol) {
        return zoned ? open(java.util.List.of(source), port, protocol, null)
                : runAsRoot(NetworkCommands.ufwAllowFrom(source, port, protocol), ACTION_TIMEOUT);
    }

    /** Refuses a port to each of the sources, or to everyone when there are none. */
    public CommandEntry block(java.util.List<String> sources, int port, Protocol protocol) {
        if (zoned) {
            return zones(orders -> some(sources).forEach(source -> orders.refuse(source.isEmpty() ? orders.outside() : orders.of(source),
                    source, port, NetworkCommands.suffix(protocol))));
        }
        if (sources == null || sources.isEmpty()) {
            return runAsRoot(NetworkCommands.ufwDenyFrom("", port, protocol), ACTION_TIMEOUT);
        }
        java.util.List<String> steps = new java.util.ArrayList<>();
        for (String source : sources) {
            steps.add(NetworkCommands.ufwDenyFrom(source, port, protocol));
        }
        return runAsRoot(String.join(" && ", steps), ACTION_TIMEOUT);
    }

    /** Refuses a port to one source, or to everyone when the source is empty. */
    public CommandEntry denyFrom(String source, int port, Protocol protocol) {
        return zoned ? block(source == null || source.isBlank() ? java.util.List.of() : java.util.List.of(source), port, protocol)
                : runAsRoot(NetworkCommands.ufwDenyFrom(source, port, protocol), ACTION_TIMEOUT);
    }

    /**
     * Switches the firewall on or off, and forgets what was read: its whole state just changed.
     *
     * @throws IllegalArgumentException for a firewall Kubo has no switch for
     */
    public CommandEntry switchFirewall(com.kubo.model.network.Firewall.Kind kind, boolean on) {
        String command = on ? FirewallCommands.switchOn(kind) : FirewallCommands.switchOff(kind);
        CommandEntry entry = runAsRoot(command, ACTION_TIMEOUT);
        forget();
        return entry;
    }

    /** Takes a rule out, with its half for IPv6 when it has one. The caller re-reads afterwards: UFW's numbers move. */
    public CommandEntry deleteRules(Firewall.RuleGroup group) {
        com.kubo.model.network.FirewallRule rule = group.rule();
        return runAsRoot(rule.place().zone().isEmpty() ? NetworkCommands.ufwDeleteRules(group.numbers())
                : ZoneOrders.script(java.util.List.of(new ZoneOrders.Order(rule.place().zone(), false, rule.place().element(), 0))),
                ACTION_TIMEOUT);
    }

    /**
     * Bans an address in a jail, or lifts a ban.
     *
     * @throws IllegalArgumentException when the address or the jail name is not one
     */
    public CommandEntry ban(String jail, String address) {
        return runAsRoot(GuardCommands.ban(jail, address), ACTION_TIMEOUT);
    }

    public CommandEntry unban(String jail, String address) {
        return runAsRoot(GuardCommands.unban(jail, address), ACTION_TIMEOUT);
    }

    /** Whether the Nginx configuration parses. Changes nothing. */
    public CommandEntry testNginx() {
        return OnlyReading.of(() -> testNginxNow());
    }

    private CommandEntry testNginxNow() {
        return runAsRoot(NetworkCommands.NGINX_TEST, ACTION_TIMEOUT);
    }

    /** The sites available and the sites enabled. */
    public CommandEntry nginxSites() {
        return OnlyReading.of(() -> nginxSitesNow());
    }

    private CommandEntry nginxSitesNow() {
        return runAsRoot(NetworkCommands.NGINX_SITES, TIMEOUT);
    }

    /** Every site file as it is written, switched on or not, each under its own heading. */
    public CommandEntry nginxSiteFiles() {
        return OnlyReading.of(() -> nginxSiteFilesNow());
    }

    private CommandEntry nginxSiteFilesNow() {
        return runAsRoot(NetworkCommands.NGINX_SITE_FILES, TIMEOUT);
    }

    /**
     * Turns a site on, tests the configuration, and undoes the link if Nginx refuses it.
     */
    public CommandEntry enableSite(String site) {
        return runAsRoot(NetworkCommands.enableSite(site), ACTION_TIMEOUT);
    }

    public CommandEntry disableSite(String site) {
        return runAsRoot(NetworkCommands.disableSite(site), ACTION_TIMEOUT);
    }

    /**
     * One configuration file as it is written on disk, read as root because most of /etc/nginx is.
     */
    public CommandEntry nginxFile(String path) {
        return OnlyReading.of(() -> nginxFileNow(path));
    }

    private CommandEntry nginxFileNow(String path) {
        return runAsRoot(NetworkCommands.readFile(path), TIMEOUT);
    }

    /**
     * The last lines of one log file, as root: Nginx writes its logs owned by root on every install Kubo has
     * seen.
     */
    public CommandEntry nginxLog(String path, int lines) {
        return OnlyReading.of(() -> nginxLogNow(path, lines));
    }

    private CommandEntry nginxLogNow(String path, int lines) {
        return runAsRoot(NetworkCommands.readLog(path, lines), TIMEOUT);
    }

    /** Every pool of servers the configuration names, from the reading already kept. */
    public List<com.kubo.model.network.Upstream> upstreams() {
        return kept(() -> upstreamsNow());
    }

    private List<com.kubo.model.network.Upstream> upstreamsNow() {
        return nginxUpstreams == null ? List.of() : nginxUpstreams;
    }

    /**
     * One folder on the server, for choosing a site's directory by walking to it.
     *
     * <p>The same reading FILES.SCOPE does, so a folder reads the same wherever it is opened from. As root when
     * root is on, because the folders a web server serves from are often not the connected user's to open.
     */
    public com.kubo.model.files.DirectoryListing listFolder(String path) {
        return OnlyReading.of(() -> listFolderNow(path));
    }

    private com.kubo.model.files.DirectoryListing listFolderNow(String path) {
        CommandEntry entry = runAsRoot(com.kubo.files.ListingParser.command(path), TIMEOUT);
        if (!entry.ran()) {
            return com.kubo.model.files.DirectoryListing.unread(path, entry.error());
        }
        return com.kubo.files.ListingParser.parse(path, entry.output(), entry.error());
    }

    /**
     * The armour line of a certificate or key file, or empty when it has none. As root, because the files under
     * /etc/letsencrypt are root's.
     */
    public String pemArmour(String path) {
        return OnlyReading.of(() -> pemArmourNow(path));
    }

    private String pemArmourNow(String path) {
        return runAsRoot(NetworkCommands.pemArmour(path), TIMEOUT).answered().output().strip();
    }

    /** Whether a site file of this name is already on the server. */
    public boolean siteExists(String site) {
        return OnlyReading.of(() -> siteExistsNow(site));
    }

    private boolean siteExistsNow(String site) {
        return runAsRoot(NetworkCommands.siteExists(site), TIMEOUT).answered().output().strip().equals("YES");
    }

    /**
     * Creates a site: writes its file, writes the rate limit zones when it needs one, then switches it on,
     * which tests the configuration and undoes the link if Nginx refuses it.
     *
     * <p>The one thing in Kubo that writes a configuration file. Every value in that file came from a choice
     * or from a field already refused by {@link SiteDraft#problems()}, and the file itself travels on standard
     * input, so no part of it is ever read by a shell.
     *
     * @return the entry that decides it: the switch on, or whichever step failed first
     */
    public CommandEntry createSite(SiteDraft draft) {
        if (!draft.ready()) {
            throw new IllegalArgumentException(String.join(" ", draft.problems()));
        }
        if (draft.rateLimit().on()) {
            CommandEntry zones = writeAsRoot(NetworkCommands.writeRateLimits(), SiteDraft.rateLimitZones());
            if (!zones.success()) {
                return zones;
            }
        }
        CommandEntry written = writeAsRoot(NetworkCommands.writeSite(draft.fileName()), draft.toConfig());
        if (!written.success()) {
            return written;
        }
        CommandEntry on = enableSite(draft.fileName());
        if (!on.success()) {
            // The site is on disk and off. Left there on purpose: it is the thing to look at to find out why
            // Nginx refused it, and deleting somebody's file because a test failed would be worse than keeping
            // a switched-off file around.
            forget();
        }
        return on;
    }

    /** Removes a site Kubo just created, for undoing one that was refused. */
    public CommandEntry deleteSite(String site) {
        CommandEntry entry = runAsRoot(NetworkCommands.deleteSite(site), ACTION_TIMEOUT);
        forget();
        return entry;
    }

    /**
     * Runs a command that reads a file from its own standard input, as root.
     *
     * <p>The sudo password goes first and the content follows it on the same stream, which is safe only because
     * {@link Privilege#asRootReadingInput} drops any cached ticket so sudo always eats exactly one line.
     */
    private CommandEntry writeAsRoot(String command, String content) {
        byte[] data = content.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (privilege == null) {
            throw new IllegalStateException("Writing a configuration file needs root.");
        }
        Privilege.Command wrapped = privilege.asRootReadingInput(AdminPath.with(command));
        byte[] input = wrapped.input() == null ? data : join(wrapped.input(), data);
        CommandEntry raw = connection.exec(wrapped.command(), input, ACTION_TIMEOUT);
        // The history keeps the command, as it keeps every command. It has never kept what a command was fed,
        // and this is the one place where that mattered anyway.
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, CommandService.Origin.NETWORK);
        return entry;
    }

    private static byte[] join(byte[] first, byte[] second) {
        byte[] both = java.util.Arrays.copyOf(first, first.length + second.length);
        System.arraycopy(second, 0, both, first.length, second.length);
        return both;
    }

    public CommandEntry restartApp(String app) {
        return run(NetworkCommands.pm2Restart(app), ACTION_TIMEOUT);
    }

    public CommandEntry stopApp(String app) {
        return run(NetworkCommands.pm2Stop(app), ACTION_TIMEOUT);
    }

    public CommandEntry appLogs(String app, int lines) {
        return OnlyReading.of(() -> appLogsNow(app, lines));
    }

    private CommandEntry appLogsNow(String app, int lines) {
        return run(NetworkCommands.pm2Logs(app, lines), ACTION_TIMEOUT);
    }

    /**
     * Ends a process. A process Kubo does not own needs root, so this goes through sudo.
     */
    public CommandEntry kill(int pid) {
        return runAsRoot(NetworkCommands.kill(pid), ACTION_TIMEOUT);
    }

    /**
     * Checks the Nginx configuration and reloads it only if it is valid.
     */
    public CommandEntry reloadNginx() {
        return runAsRoot(NetworkCommands.NGINX_RELOAD, ACTION_TIMEOUT);
    }

    // Running

    private CommandEntry run(String command) {
        return run(command, TIMEOUT);
    }

    /**
     * Sends a command with the administration directories on the PATH, and records the plain one. Every tool this
     * screen reads — ss, ufw, nginx, nft, iptables, firewall-cmd — lives in /usr/sbin or /sbin, which a non-root
     * SSH session does not have on its PATH.
     */
    private CommandEntry run(String command, Duration timeout) {
        CommandEntry raw = connection.exec(AdminPath.with(command), null, timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, false, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, Origin.NETWORK);
        return entry;
    }

    /**
     * Runs a command as root when the account is not already root. The history keeps the plain command with its
     * root flag, never the sudo wrapper and never the password.
     */
    private CommandEntry runAsRoot(String command, Duration timeout) {
        // Root mode may be possible without being on yet: nobody has typed the sudo password. Running the command
        // as the connected user is the honest thing to do — it fails with "you need to be root", which is exactly
        // what the screen then reports, instead of throwing and leaving the read half done.
        if (privilege == null || !privilege.available() || privilege.needsPassword()) {
            return run(command, timeout);
        }
        Privilege.Command wrapped = privilege.asRoot(AdminPath.with(command));
        CommandEntry raw = connection.exec(wrapped.command(), wrapped.input(), timeout);
        CommandEntry entry = new CommandEntry(raw.executedAt(), command, true, raw.exitCode(), raw.output(),
                raw.error(), raw.duration());
        commands.add(entry, Origin.NETWORK);
        return entry;
    }
}
