package com.kubo.wiring;

import static com.kubo.ui.files.ScreenDriver.broke;
import static com.kubo.ui.files.ScreenDriver.check;
import static com.kubo.ui.files.ScreenDriver.note;

import com.kubo.command.CommandService;
import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshCredentials;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.docker.DockerService;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.network.NetworkService;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.ui.files.DataLab;
import com.kubo.ui.files.ScreenDriver;
import com.kubo.wiring.Plan.What;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringJob.Kind;
import com.kubo.wiring.WiringJob.Told;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;
import javafx.application.Platform;

/**
 * The editor of the networks on throwaway servers that have a Docker and a firewall of their own: what is drawn is compared with what
 * the server became, asked beside it, and what cannot be done leaves the server as it was.
 *
 * <p>Several parts at once, each on its own server. Run with {@code gradlew wiringTest}, which needs Docker and a screen. Pictures and
 * result.txt of each in build/reports/wiring-test.
 */
public final class WiringOnServer {

    /**
     * NETS: closed and open networks, who is on them, the file of the stack. DOORS: ports of containers, of the server, its firewall.
     * BACK: a step that fails, a line that does not open, one that is cut. SCREEN: all of it by hand, in the window. HOMES: the network
     * one was made on goes, which Docker does not forgive, and one that restarts again and again; all of them are started once more after.
     * ZONES: the ports of a server behind firewalld, by the editor and by the screen of the network, looked at from another machine.
     * TIMES: ports opened for a time, which the server closes by itself. HOURS: the same behind firewalld.
     */
    private enum Part { NETS, DOORS, BACK, SCREEN, HOMES, ZONES, TIMES, HOURS }

    private static final String IMAGE = "kubo-docker-test";
    private static final String ZONED = "kubo-firewalld-test";

    static String server;
    static int port;
    /** What is asked beside the editor, to know what is true. */
    static SshConnection admin;
    private static WiringService service;
    /** What the map of the network, which is not the editor, reads. */
    private static NetworkService network;
    private static final List<Told> TOLD = new ArrayList<>();

    private WiringOnServer() {
    }

    interface Step {
        void go() throws Exception;
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, args[1]);
            }
            if (DataLab.run(30, "docker", "images", "-q", ZONED).isBlank()) {
                DataLab.must(900, "docker", "build", "-q", "-t", ZONED, Path.of(args[1]).resolveSibling("docker-firewalld").toString());
            }
            System.exit(ScreenDriver.together(WiringOnServer.class, Part.values(), args));
        }
        Part part = Part.valueOf(args[2]);
        server = "kubo-wiring-" + part.name().toLowerCase();
        port = 2481 + part.ordinal();
        ScreenDriver.reportInto(Path.of(args[0]));
        CompletableFuture<Void> up = new CompletableFuture<>();
        Platform.startup(() -> up.complete(null));
        up.get();
        Platform.setImplicitExit(false);
        try {
            DataLab.run(60, "docker", "rm", "-f", "-v", server);
            DataLab.must(60, "docker", "run", "-d", "--name", server, "--hostname", "shop-1", "--privileged", "--cgroupns=private", "--tmpfs", "/run",
                    "--tmpfs", "/run/lock", "-p", "127.0.0.1:" + port + ":22", part == Part.ZONES || part == Part.HOURS ? ZONED : IMAGE);
            admin = reach("root");
            note(on("sh /usr/local/lib/yard/yard.sh").strip().replace("\n", ", "));
            switch (part) {
                case NETS -> go("deploy", WiringOnServer::whatIsRead, WiringOnServer::aClosedNetwork, WiringOnServer::theMapHasIt,
                        WiringOnServer::itsFileHolds, WiringOnServer::allOfItTakenBack, WiringOnServer::aStackIsClosed,
                                WiringOnServer::oneGoesWithItsNetwork);
                case DOORS -> go("deploy", WiringOnServer::aPortForTheWorld, WiringOnServer::oneStartedByHand, WiringOnServer::aPortOfTheServer,
                        WiringOnServer::onePortThatIsForItselfAlone, WiringOnServer::sshForSome);
                case BACK -> go("root", WiringOnServer::aPortThatIsTaken, WiringOnServer::nobodyComesIn, WiringOnServer::theLineIsCut);
                case SCREEN -> com.kubo.ui.wiring.WiringSteps.all(WiringOnServer::broken);
                case HOMES -> go("deploy", WiringOnServer::theNetworkItWasMadeOnGoes, WiringOnServer::itsNetworkWasGoneAlready,
                        WiringOnServer::theUsualOneIsKept, WiringOnServer::oneThatRestartsInALoop, WiringOnServer::oneThatDoesNotHold,
                                WiringOnServer::aStackIsPutBack, WiringOnServer::aStackMovesForGood);
                case HOURS -> go("deploy", WiringOnServer::whatIsOpenedForATimeInAZone);
                case TIMES -> go("deploy", WiringOnServer::whatIsOpenedForATimeIsClosed);
                case ZONES -> {
                    DataLab.run(60, "docker", "rm", "-f", "-v", OTHER);
                    DataLab.must(60, "docker", "run", "-d", "--name", OTHER, "--entrypoint", "sleep", IMAGE, "900");
                    address = on("ip -4 -o addr show eth0 | awk '{ split($4, a, \"/\"); print a[1] }'").strip();
                    go("deploy", WiringOnServer::theZonesAreRead, WiringOnServer::oneNetworkIsKeptOut, WiringOnServer::byTheZoneOfTheInternet,
                            WiringOnServer::aNewNetworkAndWhatIsSaidOfIt, WiringOnServer::itsOwnPortHandedOver, WiringOnServer::theZonesArePutBack,
                            WiringOnServer::sshForSomeByItsZone, WiringOnServer::theScreenOfTheNetworkSpeaksToIt,
                            WiringOnServer::switchedOffAndOn);
                }
            }
        } catch (Throwable why) {
            broke(why);
            why.printStackTrace(System.out);
        } finally {
            if (!Boolean.getBoolean("kubo.keepServers")) {
                DataLab.run(60, "docker", "rm", "-f", "-v", server);
                if (part == Part.ZONES) {
                    DataLab.run(60, "docker", "rm", "-f", "-v", OTHER);
                }
            }
        }
        note(ScreenDriver.passed() + " passed, " + ScreenDriver.failures() + " failed");
        System.out.flush();
        Runtime.getRuntime().halt(ScreenDriver.failures() == 0 ? 0 : 1);
    }

    /** Kubo opens them and is not asked again: what closes them is the server's own. */
    private static void whatIsOpenedForATimeIsClosed() throws Exception {
        List<String> six = List.of("203.0.113.1", "203.0.113.2", "203.0.113.3", "203.0.113.4", "203.0.113.5", "2001:DB8:0::6");
        Instant soon = Instant.now().plusSeconds(8);
        String until = " # kubo until ";
        var many = network.open(six, 9001, Protocol.TCP, soon);
        check("a port for six addresses, for a moment", many.success() && !many.output().contains("@@no-timer"));
        network.open(List.of(six.get(0)), 9002, Protocol.TCP, soon);
        network.open(List.of(), 9003, Protocol.UDP, soon);
        network.open(List.of(), 9004, Protocol.TCP, soon);
        check("another for good after all", network.open(List.of(six.get(0)), 9002, Protocol.TCP, null).success());
        check("another for longer", network.open(List.of(), 9003, Protocol.UDP, soon.plusSeconds(3600)).success());
        String rules = on("ufw status").replaceAll(" +", " ");
        check("all of them are open", rules.lines().filter(line -> line.startsWith("9001/tcp") && line.contains(until)).count() == 6
                && rules.contains("9004/tcp ALLOW Anywhere" + until) && rules.contains("9003/udp ALLOW Anywhere" + until));
        long end = System.currentTimeMillis() + 90_000;
        // systemd takes up to a minute more than it is told.
        while (on("systemctl list-timers --all --no-legend 'kubo-close*' | grep -v " + soon.plusSeconds(3600).getEpochSecond() + " | wc -l").strip().compareTo("0") != 0
                && System.currentTimeMillis() < end) {
            Thread.sleep(1000);
        }
        Thread.sleep(3000);
        rules = on("ufw status").replaceAll(" +", " ");
        note(rules.strip());
        check("the server closed it for all six", !rules.contains("9001/tcp"));
        check("and the one for everybody", !rules.contains("9004/tcp"));
        check("the one for good stays", rules.lines().anyMatch(line -> line.startsWith("9002/tcp ALLOW 203.0.113.1") && !line.contains(until)));
        check("the one for longer stays too", rules.contains("9003/udp ALLOW Anywhere" + until + soon.plusSeconds(3600).getEpochSecond()));
    }

    /** firewalld closes them by itself, and has to be told anew when it is for longer. */
    private static void whatIsOpenedForATimeInAZone() throws Exception {
        List<String> two = List.of("203.0.113.1", "203.0.113.2");
        // The screen has read it before anything is asked of it: that is how it knows whom it speaks to.
        network.read();
        Instant soon = Instant.now().plusSeconds(15);
        check("a port for two addresses, for a moment", network.open(two, 9001, Protocol.TCP, soon).success());
        network.open(List.of(), 9002, Protocol.TCP, soon);
        network.open(two, 9003, Protocol.TCP, soon);
        network.open(List.of(), 9004, Protocol.TCP, null);
        check("another for good after all", network.open(List.of(), 9002, Protocol.TCP, null).success());
        check("another for longer", network.open(two, 9003, Protocol.TCP, soon.plusSeconds(3600)).success());
        check("one that was for good, for a moment", network.open(List.of(), 9004, Protocol.TCP, soon).success());
        String all = "firewall-cmd --list-all --zone=$(firewall-cmd --get-default-zone)";
        String rules = on(all);
        check("all of them are open", List.of("9001", "9002", "9003", "9004").stream().allMatch(rules::contains));
        Thread.sleep(Math.max(0, Duration.between(Instant.now(), soon).toMillis()) + 3000);
        rules = on(all);
        note(rules.strip());
        String kept = on(all.replaceFirst("--list-all", "--permanent --list-all"));
        check("closed for the two", !rules.contains("9001"));
        check("the one for good stays, after a restart too", rules.contains("9002/tcp") && kept.contains("9002/tcp"));
        check("the one for longer stays for both", rules.lines().filter(line -> line.contains("9003")).count() == 2 && !kept.contains("9003"));
        check("the one that was for good is closed for good", !rules.contains("9004") && !kept.contains("9004"));
    }

    private static void go(String account, Step... steps) throws Exception {
        service = service(reach(account), account);
        for (Step one : steps) {
            try {
                one.go();
            } catch (Exception | AssertionError why) {
                broken(why);
            }
        }
    }

    private static void broken(Throwable why) {
        broke(why);
        why.printStackTrace(System.out);
    }

    private static WiringService service(SshConnection line, String account) {
        CommandService commands = new CommandService();
        Privilege privilege = new Privilege(RootAccess.parse(line.exec(RootAccess.DETECT).output()));
        if (!account.equals("root")) {
            privilege.setPassword(DataLab.PASSWORD.toCharArray());
        }
        DockerService docker = new DockerService(line, commands, privilege);
        docker.detect();
        network = new NetworkService(line, commands, privilege, docker);
        return new WiringService(line, commands, privilege, network);
    }

    public static String on(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.replace("\r\n", "\n").getBytes(StandardCharsets.UTF_8));
        return admin.exec("echo " + encoded + " | base64 -d | bash 2>&1", null, Duration.ofMinutes(2)).output();
    }

    /** Signs in as soon as the server answers. */
    public static SshConnection reach(String account) throws Exception {
        long until = System.currentTimeMillis() + 60_000;
        while (true) {
            try {
                SshConnection reached = SshConnection.open(new SshTarget(account, "127.0.0.1", port),
                        new SshCredentials.Password(DataLab.PASSWORD.toCharArray()), key -> true);
                reached.keepOpen();
                return reached;
            } catch (Exception notYet) {
                if (System.currentTimeMillis() > until) {
                    throw notYet;
                }
                Thread.sleep(400);
            }
        }
    }

    // What is asked beside the editor

    /** The names on a network, in their order. */
    public static String members(String net) {
        return on("docker network inspect -f '{{range .Containers}}{{.Name}} {{end}}' " + net).strip().lines().findFirst().map(line ->
                java.util.Arrays.stream(line.strip().split(" ")).sorted().collect(Collectors.joining(" "))).orElse("");
    }

    public static boolean reaches(String from, String host, int port) {
        return on("docker exec " + from + " timeout 3 nc -w 2 " + host + " " + port + " < /dev/null && echo open").contains("open");
    }

    private static String ids() {
        return on("docker ps -aq --no-trunc | sort");
    }

    /** Those that are running, started once more as they are after the server itself: what Docker answers of those it does not start. */
    private static String startedAgain() {
        return on("docker ps -q | xargs -r -P 6 -n 1 docker restart -t 1 2>&1 >/dev/null").strip();
    }

    private static void allStartAgain() {
        String refused = startedAgain();
        check("each of them starts again", refused.isEmpty());
        if (!refused.isEmpty()) {
            note(refused);
        }
    }

    private static boolean there(String net) {
        return on("docker network ls --format '{{.Name}}'").lines().anyMatch(net::equals);
    }

    private static List<String> madeAgain(Plan plan) {
        return plan.steps().stream().filter(step -> step.what() == What.AGAIN).map(Plan.Step::about).toList();
    }

    /** The same plan when nobody ever says that one can still come in. */
    private static Plan unanswered(Plan plan) {
        return new Plan(plan.steps(), plan.loose(), plan.stops(), plan.later(),
                plan.script().replace("[ -e \"$D/undo\" ] || [ \"$n\" -ge " + Plan.HOLD + " ]",
                "[ \"$n\" -ge 3 ]").replace("while [ ! -e \"$D/kept\" ]", "while :"));
    }

    private static boolean internal(String net) {
        return on("docker network inspect -f '{{.Internal}}' " + net).strip().equals("true");
    }

    // Doing it

    private static Plan plan(Draft draft) {
        Plan plan = service.plan(draft.was(), draft.now());
        note(plan.steps().stream().map(step -> step.what() + " " + step.about() + (step.with().isEmpty() ? "" : " " + step.with()))
                .collect(Collectors.joining(" | ")));
        if (!plan.stops().isEmpty() || !plan.loose().isEmpty()) {
            note("stops " + plan.stops() + " loose " + plan.loose());
        }
        return plan;
    }

    private static End done(Draft draft) {
        return done(plan(draft));
    }

    private static End done(Plan plan) {
        TOLD.clear();
        long since = System.currentTimeMillis();
        End end = service.apply(plan, told -> {
            synchronized (TOLD) {
                TOLD.add(told);
            }
        });
        note("ended " + end + " after " + (System.currentTimeMillis() - since) + " ms" + TOLD.stream().filter(told -> told.kind() == Kind.SAID)
                .map(told -> "\n    " + told.words()).collect(Collectors.joining()));
        return end;
    }

    private static String knocks() {
        return TOLD.stream().filter(told -> told.kind() == Kind.KNOCK).map(Told::words).collect(Collectors.joining(" "));
    }

    private static Door door(Wiring all, String node, int port) {
        return all.node(node).doors().stream().filter(door -> door.port() == port).findFirst()
                .orElseThrow(() -> new IllegalStateException(node + " has no "
                + port + ": " + all.node(node).doors()));
    }

    private static String drawn(Wiring all) {
        return all.nets().stream().map(net -> net.name() + "=" + all.on(net.name()).stream().map(Node::name).sorted().toList())
                .collect(Collectors.joining(" "));
    }

    // NETS

    private static void whatIsRead() throws Exception {
        Wiring all = service.read(null);
        // The api calls again every two seconds until its database is there.
        for (int i = 0; i < 6 && all.calls().stream().noneMatch(call -> call.to().equals("shop-db") && call.port() == 5432); i++) {
            Thread.sleep(2000);
            all = service.read(null);
        }
        read(all);
    }

    private static void read(Wiring all) {
        note(drawn(all));
        note(all.programs().stream().map(node -> node.name() + node.doors().stream().map(door -> " " + door.port() + ":" + door.who()).toList())
                .collect(Collectors.joining(" ")));
        note(all.calls().stream().map(call -> call.from() + ">" + call.to() + ":" + call.port() + "/" + call.open())
                .collect(Collectors.joining(" ")));
        check("its four networks are read, with who is on them", drawn(all).equals("blog_default=[blog-db, blog-web] figures_default=[grafana, node, "
                + "prometheus] shop_default=[api, cache, shop-db, shop-web, worker] bridge=[kuma, portainer, sandbox]"));
        check("the shop's page is for the whole internet", door(all, "shop-web", 80).who() == Who.WORLD
                && door(all, "shop-web", 80).outside() == 443);
        check("the figures answer to the server alone", door(all, "grafana", 3000).who() == Who.SERVER);
        check("the database answers to its networks alone", door(all, "shop-db", 5432).who() == Who.NETS);
        check("the api is heard calling the database", all.calls().stream().anyMatch(call -> call.from().equals("api") && call.to().equals("shop-db")
                && call.port() == 5432));
        check("the firewall is one Kubo speaks to", all.site().steers() && all.site().relays());
        check("ssh is there, open to all", all.programs().stream().anyMatch(node -> node.door(22, "tcp") != null
                && node.door(22, "tcp").who() == Who.WORLD));
        check("where one comes from is known", !all.site().from().isEmpty());
        check("nothing is drawn yet", Shift.between(all, all).isEmpty() && !new Draft(all).touched());
    }

    /** The database and its cache go to a closed network with the api, and leave the one of the page. */
    private static void aClosedNetwork() throws Exception {
        String before = ids();
        Draft draft = new Draft(service.read(null));
        draft.gather("back", true, List.of("api", "shop-db", "cache", "worker"));
        draft.unplug("shop-db", "shop_default");
        draft.unplug("cache", "shop_default");
        List<Fallout> all = Fallout.of(draft.was(), draft.now());
        note(all.toString());
        check("nothing is cut by it", all.stream().noneMatch(Fallout.Cut.class::isInstance));
        check("they no longer go out to the internet", all.stream().filter(Fallout.Offline.class::isInstance).count() == 2);
        Plan plan = plan(draft);
        check("its file is written first, its network made next", plan.steps().get(0).what() == What.FILE && plan.steps().get(1).what() == What.MAKE);
        check("done", done(plan) == End.OK);
        check("the network is closed", internal("back"));
        check("the four of them are on it", members("back").equals("shop-api-1 shop-cache-1 shop-db-1 shop-worker-1")
                || members("back").equals("shop-api-1 shop-cache-1 shop-db-1"));
        check("the page and the api are left alone on the other", members("shop_default").startsWith("shop-api-1 shop-web-1"));
        check("the api reaches the database by its name", reaches("shop-api-1", "db", 5432));
        check("the page reaches the api, and no longer the database", reaches("shop-web-1", "api", 3000) && !reaches("shop-web-1", "db", 5432));
        check("no container was made again", ids().equals(before));
        check("each tie that goes another way was tried", !knocks().contains("no"));
        note("knocks " + knocks());
        note(on("cat /srv/shop/compose.yml"));
    }

    /** What was drawn is a place of its own on the map of the network too, without the editor. */
    private static void theMapHasIt() {
        List<DockerNetwork> apart = network.read().naming().apart().toList();
        note(apart.stream().map(net -> net.name() + " " + net.subnet() + " " + net.internal() + " " + net.containers()).toList().toString());
        check("the map has it apart, closed, with who is on it", apart.size() == 1 && apart.get(0).name().equals("back") && apart.get(0).internal()
                && apart.get(0).containers().containsAll(List.of("shop-api-1", "shop-cache-1", "shop-db-1")));
        check("and says of the database that it is there", network.read().naming().apart("shop-db-1").equals(apart));
        // Those that called them where they were keep their old lines open for a while.
        List<String> calls = network.read().talks().calls().stream().filter(call -> call.to().kind() == ServiceOwner.Kind.DOCKER)
                .map(call -> call.from().name() + " " + call.to().name() + " " + call.port()).sorted().toList();
        note(calls.toString());
        check("nobody is said to call an address that is nobody's", calls.stream().noneMatch(call -> call.matches(".* [0-9.]+ [0-9]+")));
        check("nor a container on a port of another", calls.stream().noneMatch(call -> call.matches(".* shop-(worker|api)-1 (6379|5432)")));
    }

    private static void itsFileHolds() {
        String before = places();
        String said = on("cd /srv/shop && docker compose config -q && docker compose up -d");
        check("its file says the same: started again, everybody is where they were put", places().equals(before));
        check("the database too", members("back").contains("shop-db-1") && !members("shop_default").contains("shop-db-1"));
        check("its comments are still there", on("cat /srv/shop/compose.yml").contains("# kept in step with the web page"));
        note(said.strip());
        Wiring all = service.read(null);
        Net back = all.net("back");
        check("the editor reads it as a closed network of the shop", back != null && back.closed() && back.stack().equals("shop"));
    }

    private static void allOfItTakenBack() {
        // Made again a moment ago by its file, the one that never holds is not known for it yet: all of it would be put back because of it.
        on("for i in $(seq 30); do [ \"$(docker inspect -f '{{.RestartCount}}' shop-worker-1)\" -ge 3 ] && break; sleep 1; done");
        List<String> others = on("docker ps -aq --no-trunc | xargs docker inspect -f '{{.Id}} {{.HostConfig.NetworkMode}}'").lines()
                .filter(line -> !line.endsWith(" back")).map(line -> line.split(" ")[0]).toList();
        Wiring all = service.read(null);
        Draft draft = new Draft(all);
        try {
            draft.plug("shop-db", "shop_default");
            draft.plug("cache", "shop_default");
            draft.drop("back");
        } catch (Refusal refusal) {
            throw new IllegalStateException(refusal);
        }
        check("done", done(draft) == End.OK);
        check("the network is gone", !on("docker network ls --format '{{.Name}}'").contains("back"));
        check("from the map too", network.read().naming().apart().findAny().isEmpty());
        check("all of the shop is on its own again", members("shop_default").contains("shop-api-1 shop-cache-1 shop-db-1"));
        check("the file no longer speaks of it", !on("cat /srv/shop/compose.yml").contains("back"));
        check("only those that were made on it were made again", !others.isEmpty() && others.stream().allMatch(ids()::contains));
        allStartAgain();
        String places = places();
        String said = on("cd /srv/shop && docker compose up -d");
        note(said.strip());
        check("its file says the same: started again, nobody moves", places().equals(places));
    }

    /** The network of the figures is closed, then opened. */
    private static void aStackIsClosed() throws Exception {
        String before = ids();
        String at = on("docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' figures-grafana-1 figures-prometheus-1 figures-node-1");
        Draft draft = new Draft(service.read(null));
        draft.turn("figures_default", true);
        List<Fallout> all = Fallout.of(draft.was(), draft.now());
        check("the port that led to it is said to lead nowhere", all.stream().anyMatch(Fallout.Dead.class::isInstance));
        check("done", done(draft) == End.OK);
        check("it is closed", internal("figures_default"));
        check("each has the address it had",
                at.equals(on("docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' figures-grafana-1 "
                + "figures-prometheus-1 figures-node-1")));
        check("they reach one another by their names", reaches("figures-grafana-1", "prometheus", 9090)
                && reaches("figures-prometheus-1", "node", 9100));
        check("the port of the server is dead", !on("timeout 2 bash -c 'exec 3<>/dev/tcp/127.0.0.1/3000' && echo open").contains("open"));
        String said = on("cd /srv/figures && docker compose up -d");
        note(said.strip());
        check("its file says so too: nothing is made again by it", ids().equals(before) && internal("figures_default"));
        Draft back = new Draft(service.read(null));
        back.turn("figures_default", false);
        check("opened again", done(back) == End.OK && !internal("figures_default"));
        check("the port of the server leads there again", on("timeout 2 bash -c 'exec 3<>/dev/tcp/127.0.0.1/3000' && echo open").contains("open"));
        check("no container was made again", ids().equals(before));
        allStartAgain();
    }

    private static void oneGoesWithItsNetwork() throws Exception {
        Draft draft = new Draft(service.read(null));
        draft.seclude("kuma", "kuma-alone", true);
        check("done", done(draft) == End.OK);
        check("the one started by hand is alone on a closed one", members("kuma-alone").equals("kuma") && !members("bridge").contains("kuma"));
        Wiring now = service.read(null);
        Draft back = new Draft(now, Shift.again(now, Shift.between(draft.now(), draft.was())));
        check("what is done the other way round puts it back", done(back) == End.OK && members("bridge").contains("kuma")
                && !on("docker network ls --format '{{.Name}}'").contains("kuma-alone"));
    }

    // DOORS

    private static void aPortForTheWorld() throws Exception {
        String db = on("docker inspect -f '{{.Id}}' shop-db-1");
        Draft draft = new Draft(service.read(null));
        draft.open("api", door(draft.now(), "api", 3000), Who.WORLD, List.of(), 3100);
        check("done", done(draft) == End.OK);
        note(on("docker ps --format '{{.Names}} {{.Ports}}' | grep shop"));
        check("the api answers on a port of the server", on("docker port shop-api-1").contains("3000/tcp -> 0.0.0.0:3100"));
        check("its file says so", on("cat /srv/shop/compose.yml").contains("3100:3000"));
        check("the others of the stack were not touched", on("docker inspect -f '{{.Id}}' shop-db-1").equals(db));
        Draft less = new Draft(service.read(null));
        less.open("api", door(less.now(), "api", 3000), Who.SERVER, List.of(), 3200);
        less.gather("private", true, List.of("api", "shop-db"));
        check("another port, for the server alone, and a network with it", done(less) == End.OK);
        check("so it is", on("docker port shop-api-1").contains("3000/tcp -> 127.0.0.1:3200") && members("private").equals("shop-api-1 shop-db-1"));
        note(on("cat /srv/shop/compose.yml"));
        Draft none = new Draft(service.read(null));
        none.open("api", door(none.now(), "api", 3000), Who.NETS, List.of(), 0);
        none.drop("private");
        check("closed again", done(none) == End.OK && on("docker port shop-api-1").isBlank());
        check("the file is as it was, without a port", !on("cat /srv/shop/compose.yml").contains("3000"));
    }

    private static void oneStartedByHand() throws Exception {
        Draft draft = new Draft(service.read(null));
        draft.open("kuma", door(draft.now(), "kuma", 3001), Who.WORLD, List.of(), 3009);
        draft.gather("watch", false, List.of("kuma"));
        check("done", done(draft) == End.OK);
        check("the one started by hand has its new port", on("docker port kuma").contains("3001/tcp -> 0.0.0.0:3009"));
        check("and its new network", members("watch").equals("kuma"));
        check("it kept what it was told", on("docker inspect -f '{{.Config.Env}}' kuma").contains("KUMA_TOKEN=not-a-real-one"));
        Wiring now = service.read(null);
        Draft back = new Draft(now, Shift.again(now, Shift.between(draft.now(), draft.was())));
        check("and all of it the other way round", done(back) == End.OK && on("docker port kuma").contains("3001/tcp -> 127.0.0.1:3001"));
    }

    private static void aPortOfTheServer() throws Exception {
        Wiring all = service.read(null);
        Node registry = all.programs().stream().filter(node -> node.door(5000, "tcp") != null).findFirst().orElseThrow();
        Door door = registry.door(5000, "tcp");
        String gate = all.net("shop_default").gate();
        check("the registry is behind the firewall", door.who() == Who.SHUT);
        check("a container of the shop does not reach it", !reaches("shop-web-1", gate, 5000));
        Draft draft = new Draft(all);
        draft.link("shop-web", registry.name(), 5000, "tcp", null);
        check("done", done(draft) == End.OK);
        note(on("ufw status numbered") + knocks());
        check("it does now, and it was tried", reaches("shop-web-1", gate, 5000) && knocks().equals("yes"));
        check("those of the other networks still do not", !reaches("blog-web-1", all.net("blog_default").gate(), 5000));
        Wiring now = service.read(null);
        check("the editor reads it so", now.node(registry.name()).door(5000, "tcp").nets().equals(List.of("shop_default")));
        Draft world = new Draft(now);
        world.open(registry.name(), now.node(registry.name()).door(5000, "tcp"), Who.WORLD, List.of(), 0);
        check("opened to the internet", done(world) == End.OK && on("ufw status").contains("5000/tcp"));
        Wiring open = service.read(null);
        check("and read so", open.node(registry.name()).door(5000, "tcp").who() == Who.WORLD);
        Draft shut = new Draft(open);
        shut.open(registry.name(), open.node(registry.name()).door(5000, "tcp"), Who.SHUT, List.of(), 0);
        shut.let(registry.name(), shut.now().node(registry.name()).door(5000, "tcp"), "shop_default", false);
        check("closed again, to all of them", done(shut) == End.OK && !on("ufw status").contains("5000") && !reaches("shop-web-1", gate, 5000));
    }

    /** A program that answers on 127.0.0.1 alone, with what it is told. */
    private static void ledger() {
        on("""
                cat > /etc/systemd/system/ledger.service <<'U'
                [Service]
                ExecStart=/usr/bin/perl -MIO::Socket::INET -e '$$s = IO::Socket::INET->new(LocalAddr => "127.0.0.1", LocalPort => 6543, Listen => 5, ReuseAddr => 1) or die $$!; while ($$c = $$s->accept) { while (<$$c>) { print $$c $$_ } close $$c }'
                U
                systemctl daemon-reload; systemctl start ledger; sleep 1""");
    }

    /** A database of the server that answers on 127.0.0.1 only, for the containers of the blog. */
    private static void onePortThatIsForItselfAlone() throws Exception {
        ledger();
        Wiring all = service.read(null);
        Node ledger = all.programs().stream().filter(node -> node.door(6543, "tcp") != null).findFirst().orElseThrow();
        check("it answers to the server alone", ledger.door(6543, "tcp").within());
        String gate = all.net("blog_default").gate();
        Draft draft = new Draft(all);
        draft.let(ledger.name(), ledger.door(6543, "tcp"), "blog_default", true);
        check("done", done(draft) == End.OK);
        note(on("systemctl list-units 'kubo-link*' --no-legend; ufw status numbered"));
        // Its line stays open until it is answered, as a program's does: systemd hands nothing back to one that hangs up its half first.
        check("the containers of the blog are heard by it", on("docker exec blog-web-1 sh -c '(echo ledger-says-hello; sleep 1) | timeout 3 nc -w 2 "
                + gate + " 6543'")
                .contains("ledger-says-hello"));
        check("those of the shop are not", !reaches("shop-web-1", all.net("shop_default").gate(), 6543));
        Wiring now = service.read(null);
        check("the editor reads it so, and no port more", now.node(ledger.name()).door(6543, "tcp").nets().equals(List.of("blog_default"))
                && now.programs().size() == all.programs().size());
        Draft back = new Draft(now);
        back.let(ledger.name(), now.node(ledger.name()).door(6543, "tcp"), "blog_default", false);
        check("taken back, with nothing left of it", done(back) == End.OK && on("ls /etc/systemd/system | grep kubo-link").isBlank()
                && !on("ufw status").contains("6543"));
    }

    private static void sshForSome() throws Exception {
        Wiring all = service.read(null);
        String sshd = all.programs().stream().filter(node -> node.door(22, "tcp") != null).findFirst().orElseThrow().name();
        Draft draft = new Draft(all);
        String refused = "";
        try {
            draft.open(sshd, door(all, sshd, 22), Who.SHUT, List.of(), 0);
        } catch (Refusal refusal) {
            refused = refusal.why().name();
        }
        check("the port one comes in by cannot be shut", refused.equals("SSH"));
        draft.open(sshd, door(all, sshd, 22), Who.SOME, List.of(all.site().from()), 0);
        check("it can be kept for the address one comes from", done(draft) == End.OK);
        note(on("ufw status numbered"));
        check("a new line opened to prove it", TOLD.stream().anyMatch(told -> told.kind() == Kind.HOLD)
                && !on("ufw status").contains("Anywhere                  ALLOW"));
        check("one still comes in", reach("deploy") != null);
    }

    // BACK

    /** Somebody takes the port between the drawing and the doing: all that was done before is taken back. */
    private static void aPortThatIsTaken() throws Exception {
        String before = state();
        Draft draft = new Draft(service.read(null));
        draft.gather("back", true, List.of("api", "shop-db"));
        draft.unplug("shop-db", "shop_default");
        draft.turn("figures_default", true);
        draft.open("kuma", door(draft.now(), "kuma", 3001), Who.WORLD, List.of(), 7777);
        Plan plan = plan(draft);
        on("systemd-run --unit taker /usr/bin/busybox nc -ll -p 7777 -e /bin/cat; sleep 1");
        check("everything is put back", done(plan) == End.BACK);
        check("what refused is said", TOLD.stream().anyMatch(told -> told.kind() == Kind.SAID && told.words().contains("7777")));
        on("systemctl stop taker");
        String after = state();
        check("the server is as it was", after.equals(before));
        if (!after.equals(before)) {
            note(before + "\n----\n" + after);
        }
    }

    /** Nobody says that a new line opened: the server puts everything back by itself. */
    private static void nobodyComesIn() throws Exception {
        String before = state();
        Draft draft = new Draft(service.read(null));
        draft.gather("back", true, List.of("api", "shop-db"));
        draft.drop("figures_default");
        Wiring all = draft.now();
        Node registry = all.programs().stream().filter(node -> node.door(5000, "tcp") != null).findFirst().orElseThrow();
        draft.open(registry.name(), registry.door(5000, "tcp"), Who.WORLD, List.of(), 0);
        check("the server puts everything back by itself", done(unanswered(plan(draft))) == End.BACK);
        String after = state();
        check("and is as it was", after.equals(before));
        if (!after.equals(before)) {
            note(before + "\n----\n" + after);
        }
    }

    /** The line dies in the middle: the job goes on, and is found again. */
    private static void theLineIsCut() throws Exception {
        Draft draft = new Draft(service.read(null));
        draft.gather("back", true, List.of("api", "shop-db"));
        draft.turn("figures_default", true);
        Plan plan = plan(draft);
        Thread cutter = new Thread(() -> {
            try {
                Thread.sleep(700);
            } catch (InterruptedException e) {
                return;
            }
            DataLab.run(20, "docker", "exec", server, "sh", "-c", "pkill -f 'sshd-session: root' ; pkill -f 'sshd: root'; true");
        });
        cutter.start();
        End end = done(plan);
        cutter.join();
        admin = reach("root");
        check("it is followed to its end on another line", end == End.OK);
        check("and done", internal("figures_default") && internal("back"));
    }

    // HOMES

    /** Started by hand on a network of their own, one of them stopped: the network goes, and they are on another. */
    private static void theNetworkItWasMadeOnGoes() throws Exception {
        note(on("""
                docker network create tools >/dev/null
                docker run -d --name helper --stop-timeout 1 --network tools --network-alias aide -e HELPER_KEY=kept -v helper-data:/data --restart always base:1 sleep infinity >/dev/null
                docker exec helper sh -c 'echo written > /data/mark'
                docker create --name asleep --network tools base:1 sleep infinity >/dev/null
                docker run -d --name friend --stop-timeout 1 base:1 sleep infinity >/dev/null
                docker network connect tools friend"""));
        Draft draft = new Draft(service.read(null));
        draft.gather("private", true, List.of("helper", "asleep", "friend"));
        draft.drop("tools");
        List<Fallout> all = Fallout.of(draft.was(), draft.now());
        note(all.toString());
        check("it is said which ones are made again", all.stream().anyMatch(one -> one instanceof Fallout.Reborn its
                && its.nodes().stream().map(Node::name).sorted().toList().equals(List.of("asleep", "helper"))));
        Plan plan = plan(draft);
        check("done", done(plan) == End.OK);
        check("the network is gone, and they are on the other", !there("tools") && members("private").equals("friend helper"));
        check("one kept what it was told, and what it wrote", on("docker inspect -f '{{.Config.Env}} {{.HostConfig.RestartPolicy.Name}}' helper; "
                + "docker exec helper cat /data/mark").matches("(?s).*HELPER_KEY=kept.* always\\s+written\\s*"));
        allStartAgain();
        check("the one that was stopped still is, and starts on the other",
                on("docker inspect -f '{{.State.Running}}' asleep").strip().equals("false")
                && on("docker start asleep && docker inspect -f '{{range $n, $v := .NetworkSettings.Networks}}{{$n}} {{end}}' asleep; "
                + "docker stop -t 1 asleep").contains("private"));
        Wiring now = service.read(null);
        Draft back = new Draft(now, Shift.again(now, Shift.between(draft.now(), draft.was())));
        check("and the other way round", done(back) == End.OK && !there("private") && members("tools").equals("friend helper"));
        check("on the usual network too, as before", members("bridge").contains("friend"));
        allStartAgain();
    }

    /** Somebody took it away before, by hand: Docker puts such a one on no other network, and it would not start again. */
    private static void itsNetworkWasGoneAlready() throws Exception {
        on("""
                docker network create first >/dev/null; docker network create second >/dev/null
                docker run -d --name orphan --stop-timeout 1 --network first -p 127.0.0.1:7300:80 base:1 sleep infinity >/dev/null
                docker network connect second orphan; docker network disconnect first orphan; docker network rm first >/dev/null""");
        check("Docker itself no longer starts it", !on("docker restart -t 1 orphan 2>&1; docker start orphan 2>&1").isBlank()
                && !on("docker inspect -f '{{.State.Running}}' orphan").contains("true"));
        // It runs until somebody stops it: that is when it is found out.
        on("docker rm -f orphan; docker network create first >/dev/null; docker run -d --name orphan --stop-timeout 1 --network first -p 127.0.0.1:7300:80 base:1 "
                + "sleep infinity; docker network connect second orphan; docker network disconnect first orphan; docker network rm first");
        Draft draft = new Draft(service.read(null));
        draft.turn("second", true);
        draft.plug("orphan", "blog_default");
        Plan plan = plan(draft);
        check("it is made again, once", madeAgain(plan).equals(List.of("orphan")));
        check("done", done(plan) == End.OK);
        check("it is on both", members("second").equals("orphan") && internal("second") && members("blog_default").contains("orphan"));
        check("its port leads to it still", on("docker port orphan").contains("80/tcp -> 127.0.0.1:7300"));
        allStartAgain();
        on("docker rm -f orphan; docker network rm second");
    }

    /** Made on one network, put by hand on the usual one too: another port and one network more take none of them away. */
    private static void theUsualOneIsKept() throws Exception {
        on("docker run -d --name twice --stop-timeout 1 --network tools -p 127.0.0.1:7400:80 base:1 sleep infinity; docker network connect bridge twice");
        Draft draft = new Draft(service.read(null));
        draft.open("twice", door(draft.now(), "twice", 80), Who.WORLD, List.of(), 7401);
        draft.plug("twice", "blog_default");
        check("done", done(draft) == End.OK);
        String its = on("docker inspect -f '{{.HostConfig.NetworkMode}}: {{range $n, $v := .NetworkSettings.Networks}}{{$n}} {{end}}' twice").strip();
        note(its);
        check("it is on all three, and still made on its own", its.equals("tools: blog_default bridge tools"));
        check("on its new port", on("docker port twice").contains("80/tcp -> 0.0.0.0:7401"));
        allStartAgain();
        on("docker rm -f twice");
    }

    /** Between two starts Docker lets it off no network. */
    private static void oneThatRestartsInALoop() throws Exception {
        on("""
                docker network create loops >/dev/null
                docker run -d --name faulty --network bridge --restart always base:1 sh -c 'exit 1' >/dev/null
                docker network connect loops faulty; sleep 9""");
        note(on("docker network disconnect loops faulty 2>&1; docker network connect loops faulty 2>&1; docker inspect -f '{{.State.Status}}' faulty"));
        Draft draft = new Draft(service.read(null));
        draft.gather("aside", false, List.of("faulty"));
        draft.unplug("faulty", "loops");
        check("done", done(draft) == End.OK);
        String its = on("docker inspect -f '{{range $n, $v := .NetworkSettings.Networks}}{{$n}} {{end}}' faulty").strip();
        note(its);
        check("it is where it was drawn", its.equals("aside bridge"));
        check("and Docker goes on trying", !on("sleep 3; docker inspect -f '{{.State.Status}} {{.RestartCount}}' faulty").contains(" 0"));
        on("docker rm -f faulty; docker network rm aside loops");
    }

    /** Made again where it no longer finds the one it waits for, it ends at once: everything is put back, and what it said is told. */
    private static void oneThatDoesNotHold() throws Exception {
        on("""
                docker network create nook >/dev/null; docker network connect nook friend
                docker run -d --name picky --stop-timeout 1 --network nook base:1 sh -c 'nslookup friend || { echo error: nobody is called friend; exit 3; }; while :; do sleep 1; done' >/dev/null
                sleep 1""");
        String before = places();
        check("it runs where it is", on("docker inspect -f '{{.State.Running}}' picky").strip().equals("true"));
        Draft draft = new Draft(service.read(null));
        draft.gather("apart", true, List.of("picky"));
        draft.drop("nook");
        check("everything is put back", done(draft) == End.BACK);
        check("it is said that it did not hold, and what it says itself", TOLD.stream().anyMatch(told -> told.kind() == Kind.WEAK)
                && TOLD.stream().anyMatch(told -> told.kind() == Kind.SAID && told.words().contains("nobody is called friend")));
        check("it runs where it was", places().equals(before) && on("docker inspect -f '{{.State.Running}}' picky").strip().equals("true"));
        allStartAgain();
        on("docker rm -f picky; docker network disconnect nook friend; docker network rm nook");
    }

    /** The network of a whole stack goes, all of them are made again elsewhere, and nobody says that one can still come in. */
    private static void aStackIsPutBack() throws Exception {
        String before = places() + on("cat /srv/blog/compose.yml | md5sum; docker ps --format '{{.Names}} {{.Ports}}' | sort");
        Draft draft = new Draft(service.read(null));
        draft.gather("press", false, List.of("blog-web", "blog-db", "helper"));
        draft.drop("blog_default");
        draft.drop("tools");
        Plan plan = plan(draft);
        check("whoever was made on one of them is made again", madeAgain(plan).containsAll(List.of("blog-web", "blog-db", "helper"))
                && madeAgain(plan).indexOf("blog-db") < madeAgain(plan).indexOf("blog-web"));
        check("the server puts everything back by itself", done(unanswered(plan)) == End.BACK);
        String after = places() + on("cat /srv/blog/compose.yml | md5sum; docker ps --format '{{.Names}} {{.Ports}}' | sort");
        check("everybody is where they were, with their ports, and the file is as it was", after.equals(before));
        if (!after.equals(before)) {
            note(before + "\n----\n" + after);
        }
        allStartAgain();
    }

    /** The same, and it is kept. */
    private static void aStackMovesForGood() throws Exception {
        untilItIsUnwell();
        Draft draft = new Draft(service.read(null));
        draft.gather("press", false, List.of("blog-web", "blog-db"));
        draft.drop("blog_default");
        check("done", done(draft) == End.OK);
        check("the page still reaches its database", !there("blog_default") && reaches("blog-web-1", "db", 3306));
        check("its port leads to it still", on("docker port blog-web-1").contains("8080"));
        allStartAgain();
        String places = places();
        note(on("cat /srv/blog/compose.yml; cd /srv/blog && docker compose up -d").strip());
        check("its file says the same: started again, nobody moves", places().equals(places));
        untilItIsUnwell();
        Wiring now = service.read(null);
        Draft back = new Draft(now, Shift.again(now, Shift.between(draft.now(), draft.was())));
        check("and the other way round", done(back) == End.OK && there("blog_default") && !there("press") && reaches("blog-web-1", "db", 3306));
        allStartAgain();
    }

    /** The page of the blog never answers its own checks, which Docker says a few seconds after it was started only. */
    private static void untilItIsUnwell() {
        on("for i in $(seq 30); do docker inspect -f '{{.State.Health.Status}}' blog-web-1 | grep -q unhealthy && break; sleep 1; done");
    }

    /** The networks of each container. */
    private static String places() {
        return on("for c in $(docker ps -a --format '{{.Names}}' | sort); do docker inspect -f '{{.Name}} {{range $n, $v := .NetworkSettings.Networks}}{{$n}} "
                + "{{end}}' $c; done");
    }

    /** All that this editor may change on a server. */
    private static String state() {
        return on("""
                for n in $(docker network ls --format '{{.Name}}' | sort); do docker network inspect -f '{{.Name}} {{.Internal}} {{range .IPAM.Config}}{{.Subnet}} {{.Gateway}}{{end}} {{.Labels}} {{index .Options "com.docker.network.bridge.name"}}' $n; done | sed 's/com.docker.compose.config-hash:[0-9a-f]* //; s/ br-[0-9a-f]*$//; s/ *$//'
                for c in $(docker ps -a --format '{{.Names}}' | sort); do docker inspect -f '{{.Name}} {{.State.Running}} {{range $n, $v := .NetworkSettings.Networks}}{{$n}} {{$v.IPAddress}} {{end}}{{.HostConfig.PortBindings}} {{.Config.Env}}' $c; done | grep -v worker
                cat /srv/*/compose.yml | md5sum
                ufw status numbered | md5sum
                ls /etc/systemd/system | grep -c kubo-link""");
    }

    // ZONES

    /** Another machine, which comes by the cable of the server. */
    private static final String OTHER = "kubo-wiring-other";
    /** The one the server has there. */
    private static String address = "";

    private static boolean comes(int port) {
        return DataLab.run(20, "docker", "exec", OTHER, "bash", "-c", "timeout 2 bash -c 'exec 3<>/dev/tcp/" + address + "/" + port
                + "' 2>/dev/null && echo open").contains("open");
    }

    private static String itsAddress() {
        return DataLab.run(20, "docker", "inspect", "-f", "{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}", OTHER).strip();
    }

    /** All that firewalld says, now and after a restart, whatever the order it says it in. */
    private static String zones() {
        return on("""
                for p in '' --permanent; do echo "== $p"; firewall-cmd $p --list-all-zones | awk '/^[^ \\t]/ { z = $1 } { print z " " $0 }' \\
                  | while IFS= read -r l; do case $l in *interfaces:*) echo $(echo "$l" | tr ' ' '\\n' | sort);; *) echo "$l";; esac; done | sort; done""");
    }

    private static Node registry(Wiring all) {
        return all.programs().stream().filter(node -> node.door(5000, "tcp") != null).findFirst().orElseThrow();
    }

    private static Door registryDoor(Wiring all) {
        return registry(all).door(5000, "tcp");
    }

    private static boolean shopComes(Wiring all) {
        return reaches("shop-web-1", all.net("shop_default").gate(), 5000);
    }

    private static boolean blogComes(Wiring all) {
        return reaches("blog-web-1", all.net("blog_default").gate(), 5000);
    }

    private static void theZonesAreRead() throws Exception {
        whatIsRead();
        Wiring all = service.read(null);
        check("it is firewalld, which has a zone for the networks of Docker", all.site().wall().kind() == Firewall.Kind.FIREWALLD
                && all.site().apart() && all.site().welcomes());
        note(all.site().wall().zones().toString());
        check("the registry is shut to the internet, and open to the four networks", registryDoor(all).who() == Who.SHUT
                && registryDoor(all).nets().size() == 4);
        check("which is what the server does", !comes(5000) && shopComes(all) && blogComes(all) && comes(22));
        check("what leads to a container goes round the zones", comes(9443) && door(all, "portainer", 9443).who() == Who.WORLD);
        Firewall wall = new DockerService(reach("root"), new CommandService(), rooted()).around().wall();
        check("the screen of Docker reads the same", wall.rules().equals(all.site().wall().rules()) && !wall.rules().isEmpty());
    }

    private static Privilege rooted() {
        return new Privilege(RootAccess.parse(admin.exec(RootAccess.DETECT).output()));
    }

    /** One network of Docker does not come to a port any more, the others do. */
    private static void oneNetworkIsKeptOut() throws Exception {
        String before = zones();
        Wiring all = service.read(null);
        Draft draft = new Draft(all);
        draft.let(registry(all).name(), registryDoor(all), "shop_default", false);
        check("done", done(draft) == End.OK);
        note(on("firewall-cmd --zone=docker --list-rich-rules"));
        check("the shop is kept out, the blog still comes", !shopComes(all) && blogComes(all));
        Wiring now = service.read(null);
        check("the editor reads it so", registryDoor(now).nets().size() == 3 && !registryDoor(now).nets().contains("shop_default"));
        on("firewall-cmd --reload");
        check("it holds once the firewall reads its files again", !shopComes(all) && blogComes(all));
        Draft back = new Draft(now);
        back.link("shop-web", registry(now).name(), 5000, "tcp", null);
        check("a tie that is drawn to it lets it in again", done(back) == End.OK && shopComes(all));
        check("it was tried", knocks().equals("yes"));
        same("nothing is left of it", before, zones());
    }

    /** Everybody, then one machine, then nobody. */
    private static void byTheZoneOfTheInternet() throws Exception {
        String before = zones();
        Wiring all = service.read(null);
        String name = registry(all).name();
        Draft world = new Draft(all);
        world.open(name, registryDoor(all), Who.WORLD, List.of(), 0);
        check("open to the internet", done(world) == End.OK && comes(5000));
        check("now and after a restart", on("firewall-cmd --list-ports; firewall-cmd --permanent --list-ports").lines()
                .filter(line -> line.contains("5000/tcp")).count() == 2);
        Wiring open = service.read(null);
        check("and read so", registryDoor(open).who() == Who.WORLD);
        Draft one = new Draft(open);
        one.open(name, registryDoor(open), Who.SOME, List.of("198.51.100.0/24"), 0);
        check("to an address that is not the one of the other machine", done(one) == End.OK && !comes(5000));
        Wiring some = service.read(null);
        check("read so", registryDoor(some).who() == Who.SOME && registryDoor(some).from().equals(List.of("198.51.100.0/24")));
        Draft its = new Draft(some);
        its.open(name, registryDoor(some), Who.SOME, List.of(itsAddress()), 0);
        check("to its own", done(its) == End.OK && comes(5000));
        check("the containers come all along", shopComes(all) && blogComes(all));
        Wiring last = service.read(null);
        Draft shut = new Draft(last);
        shut.open(name, registryDoor(last), Who.SHUT, List.of(), 0);
        check("to nobody", done(shut) == End.OK && !comes(5000));
        same("nothing is left of it", before, zones());
    }

    /** A closed network whose containers do not come to the registry: what was said of it goes with it. */
    private static void aNewNetworkAndWhatIsSaidOfIt() throws Exception {
        String before = zones();
        Wiring all = service.read(null);
        Draft draft = new Draft(all);
        draft.gather("vault", true, List.of("api", "shop-db", "cache", "worker"));
        draft.unplug("shop-db", "shop_default");
        check("it would come to it by itself", registryDoor(draft.now()).nets().contains("vault"));
        draft.let(registry(all).name(), registryDoor(draft.now()), "vault", false);
        check("done", done(draft) == End.OK);
        note(on("firewall-cmd --zone=docker --list-rich-rules; firewall-cmd --get-active-zones"));
        Wiring now = service.read(null);
        String gate = now.net("vault").gate();
        check("the database does not come to it, but to the other ports", !reaches("shop-db-1", gate, 5000) && reaches("shop-db-1", gate, 22));
        check("the editor reads it so", !registryDoor(now).nets().contains("vault") && registryDoor(now).nets().size() == 4);
        Draft gone = new Draft(now);
        gone.plug("shop-db", "shop_default");
        gone.drop("vault");
        check("it goes", done(gone) == End.OK && !there("vault"));
        same("with what was said of it", before, zones());
    }

    /** A port that answers to the server alone is handed over: the zone of Docker needs no rule for it. */
    private static void itsOwnPortHandedOver() throws Exception {
        String before = zones();
        ledger();
        Wiring all = service.read(null);
        Node ledger = all.programs().stream().filter(node -> node.door(6543, "tcp") != null).findFirst().orElseThrow();
        Draft draft = new Draft(all);
        draft.let(ledger.name(), ledger.door(6543, "tcp"), "blog_default", true);
        check("done", done(draft) == End.OK);
        check("the blog comes to it, the shop does not", reaches("blog-web-1", all.net("blog_default").gate(), 6543)
                && !reaches("shop-web-1", all.net("shop_default").gate(), 6543) && !comes(6543));
        Wiring now = service.read(null);
        check("the editor reads it so", now.node(ledger.name()).door(6543, "tcp").nets().equals(List.of("blog_default")));
        Draft back = new Draft(now);
        back.let(ledger.name(), now.node(ledger.name()).door(6543, "tcp"), "blog_default", false);
        check("taken back", done(back) == End.OK && !reaches("blog-web-1", all.net("blog_default").gate(), 6543));
        same("the firewall was told nothing", before, zones());
        on("systemctl stop ledger; rm /etc/systemd/system/ledger.service; systemctl daemon-reload");
    }

    /** Nobody says that a new line opened: every zone is as it was. */
    private static void theZonesArePutBack() throws Exception {
        on("firewall-cmd -q --permanent --add-port=5000/tcp");
        String before = zones() + state();
        Wiring all = service.read(null);
        Draft draft = new Draft(all);
        draft.gather("vault", true, List.of("api", "shop-db"));
        draft.open(registry(all).name(), registryDoor(all), Who.WORLD, List.of(), 0);
        draft.let(registry(all).name(), registryDoor(draft.now()), "shop_default", false);
        draft.let(registry(all).name(), registryDoor(draft.now()), "vault", false);
        Node sshd = all.programs().stream().filter(node -> node.door(22, "tcp") != null).findFirst().orElseThrow();
        draft.open(sshd.name(), sshd.door(22, "tcp"), Who.SOME, List.of(all.site().from()), 0);
        check("the server puts everything back by itself", done(unanswered(plan(draft))) == End.BACK);
        same("and is as it was, with what was there for after a restart alone", before, zones() + state());
        on("firewall-cmd -q --permanent --remove-port=5000/tcp");
    }

    private static void sshForSomeByItsZone() throws Exception {
        Wiring all = service.read(null);
        String sshd = all.programs().stream().filter(node -> node.door(22, "tcp") != null).findFirst().orElseThrow().name();
        Draft draft = new Draft(all);
        String refused = "";
        try {
            draft.open(sshd, door(all, sshd, 22), Who.SHUT, List.of(), 0);
        } catch (Refusal refusal) {
            refused = refusal.why().name();
        }
        check("the port one comes in by cannot be shut", refused.equals("SSH"));
        draft.open(sshd, door(all, sshd, 22), Who.SOME, List.of(all.site().from()), 0);
        check("it can be kept for the address one comes from", done(draft) == End.OK);
        note(on("firewall-cmd --list-all"));
        check("a new line opened to prove it", TOLD.stream().anyMatch(told -> told.kind() == Kind.HOLD));
        check("one still comes in, the other machine does not", reach("deploy") != null && !comes(22));
        Wiring now = service.read(null);
        check("the editor reads it so", door(now, sshd, 22).who() == Who.SOME && door(now, sshd, 22).from().equals(List.of(all.site().from())));
        Draft back = new Draft(now);
        back.open(sshd, door(now, sshd, 22), Who.WORLD, List.of(), 0);
        check("open to all again", done(back) == End.OK && comes(22));
    }

    /** The same firewall without the editor: a port is opened, for one, for a while, refused, and a rule is taken out. */
    private static void theScreenOfTheNetworkSpeaksToIt() throws Exception {
        on("systemd-run -q --unit seven /usr/bin/busybox nc -ll -p 7001 -e /bin/cat; sleep 1");
        Protocol tcp = Protocol.TCP;
        String before = zones();
        network.read();
        String here = itsAddress();
        check("shut", !comes(7001) && network.read().firewall().blocks(7001));
        check("open to all", network.open(List.of(), 7001, tcp, null).success() && comes(7001) && !network.read().firewall().blocks(7001));
        check("one address is refused", network.block(List.of(here), 7001, tcp).success() && !comes(7001));
        check("closed to all", network.closePort(7001, tcp).success() && !comes(7001) && network.read().firewall().blocks(7001));
        check("open to this address again", network.allowFrom(here, 7001, tcp).success() && comes(7001));
        Firewall wall = network.read().firewall();
        check("which the map says", wall.blocks(7001) && wall.trusted(7001).stream().map(rule -> rule.whom()).toList().equals(List.of(here)));
        Firewall.RuleGroup its = wall.grouped().stream().filter(group -> group.rule().ports().equals(List.of(7001))).findFirst()
                .orElseThrow();
        check("its rule is taken out", network.deleteRules(its).success() && !comes(7001));
        same("nothing is left of it", before, zones());
        check("open for a while", network.open(List.of(), 7001, tcp, Instant.now().plusSeconds(6)).success() && comes(7001)
                && !on("firewall-cmd --permanent --list-ports").contains("7001"));
        Thread.sleep(6500);
        check("then shut by itself", !comes(7001));
        same("and forgotten", before, zones());
        on("systemctl stop seven");
    }

    /** Off, everything that listens is open and nothing is written blind; on again, all is as it was, the containers too. */
    private static void switchedOffAndOn() throws Exception {
        Wiring all = service.read(null);
        String before = zones();
        check("switched off", network.switchFirewall(Firewall.Kind.FIREWALLD, false).success() && comes(5000));
        Firewall off = network.read().firewall();
        check("the map says so, and that it can be switched on", off.kind() == Firewall.Kind.FIREWALLD && off.state() == Firewall.State.INACTIVE
                && off.canBeSwitched());
        check("the editor has no firewall to speak to", !service.read(null).site().steers() && service.read(null).site().bare());
        com.kubo.command.CommandEntry refused = network.open(List.of(), 7001, Protocol.TCP, null);
        check("a port that is opened meanwhile is refused in its own words", !refused.success()
                && (refused.output() + refused.error()).contains("not running"));
        check("switched on", network.switchFirewall(Firewall.Kind.FIREWALLD, true).success() && !comes(5000));
        check("what is published still answers, the networks come as before", comes(9443) && shopComes(all) && blogComes(all));
        // Docker puts the bridges of networks that are gone back in its zone when firewalld starts.
        same("the zones say the same", before.replaceAll("(?m)^.*interfaces:.*$", ""), zones().replaceAll("(?m)^.*interfaces:.*$", ""));
    }

    private static void same(String what, String before, String after) {
        check(what, after.equals(before));
        if (!after.equals(before)) {
            List<String> was = before.lines().toList();
            List<String> is = after.lines().toList();
            note(was.stream().filter(line -> !is.contains(line)).map(line -> "- " + line).collect(Collectors.joining("\n")) + "\n"
                    + is.stream().filter(line -> !was.contains(line)).map(line -> "+ " + line).collect(Collectors.joining("\n")));
        }
    }
}
