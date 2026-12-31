package com.kubo.connection.ssh;

import com.kubo.command.CommandEntry;
import com.kubo.command.CommandService;
import com.kubo.connection.ssh.LineState.Stage;
import com.kubo.monitor.ServerMonitor;
import com.kubo.monitor.parse.IdentityParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What becomes of a connection when the line under it breaks, goes silent or is refused. */
@Timeout(60)
class LineIntegrationTest {

    @TempDir
    Path temp;

    private TestServer server;
    private BadLine between;
    private final List<SshConnection.HostKey> prompted = new CopyOnWriteArrayList<>();
    private final List<Stage> seen = new CopyOnWriteArrayList<>();

    @BeforeEach
    void start() throws Exception {
        server = new TestServer(temp.resolve("host.ser"), 0, null);
        between = new BadLine(server.port());
        TestServer.forgetReceived();
    }

    @AfterEach
    void stop() throws Exception {
        between.close();
        server.close();
    }

    private SshConnection open(boolean kept) throws SshConnectionException {
        SshConnection connection = SshConnection.open(new SshTarget(TestServer.USER, "127.0.0.1", between.port()),
                new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), prompted::add, temp.resolve("known_hosts"));
        connection.onState(state -> seen.add(state.stage()));
        if (kept) {
            connection.keepOpen();
        }
        return connection;
    }

    private static void until(BooleanSupplier there, String what) throws InterruptedException {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        while (!there.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "never: " + what);
            Thread.sleep(20);
        }
    }

    private static long times(String command) {
        return TestServer.received().stream().filter(command::equals).count();
    }

    @Test
    void aLineThatBreaksIsOpenedAgainAndTheConnectionStaysTheSame() throws Exception {
        try (SshConnection connection = open(true)) {
            assertEquals("before", connection.exec("echo before").output().strip());
            until(() -> connection.state().trip() != null, "the time an answer takes");
            between.cut();
            assertEquals("after", connection.exec("echo after").output().strip());
            assertTrue(connection.state().up());
            assertEquals(2, between.taken());
            assertEquals(1, prompted.size(), "its key is known: nobody is asked again");
            assertTrue(seen.contains(Stage.CUT) && seen.get(seen.size() - 1) == Stage.UP, seen.toString());
        }
    }

    @Test
    void aReadingThatWasCutIsAskedAgainAndAChangeNever() throws Exception {
        try (SshConnection connection = open(true)) {
            CompletableFuture<CommandEntry> reading = CompletableFuture.supplyAsync(() -> connection.read("sleep 1500"));
            CompletableFuture<CommandEntry> change = CompletableFuture.supplyAsync(() -> connection.exec("sleep 1600"));
            until(() -> times("sleep 1500") == 1 && times("sleep 1600") == 1, "both started");
            between.cut();
            assertEquals("slept", reading.get().output().strip(), reading.get().error());
            assertFalse(change.get().ran());
            assertTrue(change.get().error().contains("it may have been done"), change.get().error());
            assertEquals(2, times("sleep 1500"));
            assertEquals(1, times("sleep 1600"));
        }
    }

    @Test
    void anAccountWithAShellOfItsOwnHasItsCommandsHandedToSh() throws Exception {
        server.shell = "zsh ";
        try (SshConnection connection = open(true)) {
            connection.exec("echo written");
            connection.execTyped("echo typed", Duration.ofSeconds(5));
            between.cut();
            connection.read("echo again");
            assertEquals(List.of("exec /bin/sh -c 'echo written'", "echo typed", "exec /bin/sh -c 'echo again'"),
                    TestServer.received());
            assertEquals(1, server.shellAsked.get(), "asked once, whatever the line did");
        }
    }

    @Test
    void whileNobodyAnswersItTriesAgainAndSaysWhen() throws Exception {
        try (SshConnection connection = open(true)) {
            between.refuse(true);
            between.cut();
            until(() -> connection.state().stage() == Stage.CUT && connection.state().attempt() >= 2
                    && connection.state().next() != null, "a second try");
            LineState cut = connection.state();
            assertEquals(LinkLoss.Cause.CUT, cut.cause());
            assertFalse(cut.said().isBlank(), "why it cannot be opened");
            assertFalse(connection.isConnected());
            between.refuse(false);
            long asked = System.nanoTime();
            connection.reconnect();
            until(connection::isConnected, "opened again");
            assertTrue(System.nanoTime() - asked < TimeUnit.MILLISECONDS.toNanos(1_500), "at once, not after the pause");
        }
    }

    /** What failed on its way is started again only when the line is why. */
    @Test
    void whetherTheLineBrokeSinceAMomentIsKnownEvenOnceItIsBack() throws Exception {
        try (SshConnection connection = open(true)) {
            Instant before = Instant.now();
            assertFalse(connection.brokeSince(before));
            between.refuse(true);
            between.cut();
            until(() -> connection.state().stage() == Stage.CUT, "the cut");
            assertTrue(connection.brokeSince(before), "while it is cut");
            between.refuse(false);
            connection.reconnect();
            until(connection::isConnected, "opened again");
            assertTrue(connection.brokeSince(before), "once it is back");
            assertFalse(connection.brokeSince(Instant.now()), "not for what starts now");
        }
    }

    @Test
    void aConnectionNobodyKeepsOpenIsLostAtOnceAndMayBeOpenedAgain() throws Exception {
        try (SshConnection connection = open(false)) {
            between.cut();
            long asked = System.nanoTime();
            assertFalse(connection.exec("echo nobody").ran());
            assertTrue(System.nanoTime() - asked < TimeUnit.SECONDS.toNanos(3), "nothing to wait for");
            assertEquals(Stage.LOST, connection.state().stage());
            connection.reconnect();
            assertEquals("back", connection.exec("echo back").output().strip());
        }
    }

    @Test
    void anotherServerInItsPlaceIsNotTakenForTheSame() throws Exception {
        try (SshConnection connection = open(true)) {
            int port = server.port();
            server.close();
            try (TestServer other = new TestServer(temp.resolve("other.ser"), port, null)) {
                between.cut();
                until(() -> connection.state().stage() == Stage.LOST, "given up");
                assertTrue(connection.state().said().contains("host key changed"), connection.state().said());
                assertFalse(connection.exec("echo secret").ran());
                assertEquals(0, times("echo secret"));
                assertEquals(1, prompted.size());
                assertEquals(port, other.port());
            }
        }
    }

    @Test
    void aSilentLineIsSaidToBeQuietAndWhatWaitsEndsWhenItSpeaksAgain() throws Exception {
        try (SshConnection connection = open(true)) {
            until(() -> connection.state().trip() != null, "a first answer");
            between.freeze(true);
            CompletableFuture<CommandEntry> waiting = CompletableFuture.supplyAsync(() -> connection.exec("echo patient", null,
                    Duration.ofSeconds(9)));
            until(() -> connection.state().stage() == Stage.QUIET, "quiet");
            assertTrue(Duration.between(connection.state().since(), java.time.Instant.now()).toSeconds() >= 5, "since it was heard");
            Thread.sleep(3_500);
            between.freeze(false);
            assertEquals("patient", waiting.get().output().strip(), waiting.get().error());
            until(() -> connection.state().up(), "up again");
            assertEquals(1, between.taken(), "the same line");
        }
    }

    @Test
    void aReadingPastItsLimitIsLetGoAndGivesItsPlaceBack() throws Exception {
        server.limitChannels(1);
        try (SshConnection connection = open(true)) {
            long asked = System.nanoTime();
            CommandEntry late = connection.read("hang", null, Duration.ofMillis(400));
            assertTrue(System.nanoTime() - asked < TimeUnit.SECONDS.toNanos(2), "whoever asked is not kept waiting");
            assertEquals("no complete answer within 0 s", late.error());
            assertEquals("free", connection.exec("echo free").output().strip());
        }
    }

    @Test
    void theSessionTooManyWaitsWhateverTheServerCallsItsRefusal() throws Exception {
        server.limitChannels(2);
        server.refusal = 2;
        try (SshConnection connection = open(true)) {
            List<CompletableFuture<CommandEntry>> all = java.util.stream.IntStream.range(0, 10)
                    .mapToObj(i -> CompletableFuture.supplyAsync(() -> connection.read("sleep 100"),
                            command -> Thread.ofVirtual().start(command))).toList();
            for (CompletableFuture<CommandEntry> one : all) {
                assertEquals("slept", one.get().output().strip(), one.get().error());
            }
        }
    }

    @Test
    void aTunnelKeepsItsPortWhenTheLineBreaksAndWhenNobodyListens() throws Exception {
        int port;
        try (ServerSocket free = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            port = free.getLocalPort();
        }
        try (SshConnection connection = open(true)) {
            Tunnel tunnel = connection.openTunnel("127.0.0.1", port, 0);
            assertEquals("", said(tunnel), "nobody listens there");
            assertTrue(tunnel.open(), "one refusal does not end it");
            try (ServerSocket site = new ServerSocket(port, 50, InetAddress.getLoopbackAddress())) {
                Thread.ofVirtual().start(() -> {
                    while (!site.isClosed()) {
                        try (Socket visitor = site.accept()) {
                            byte[] asked = visitor.getInputStream().readNBytes(5);
                            visitor.getOutputStream().write(("got " + new String(asked, StandardCharsets.UTF_8))
                                    .getBytes(StandardCharsets.UTF_8));
                        } catch (IOException ended) {
                            // Closed, or a visitor who left.
                        }
                    }
                });
                assertEquals("got hello", said(tunnel));
                between.cut();
                assertEquals("got hello", said(tunnel), "on the next line, by the same port");
            }
        }
    }

    /** Nothing has left yet at that moment: whatever is being opened goes on the next line, and nobody hears of it. */
    @Test
    void whatIsAskedAtTheVeryMomentTheLineBreaksGoesOnTheNextOne() throws Exception {
        try (SshConnection connection = open(true)) {
            for (int i = 0; i < 12; i++) {
                String word = "at once " + i;
                String asked = "echo " + word;
                between.cut();
                CommandEntry entry = switch (i % 4) {
                    case 0 -> connection.exec(asked);
                    case 1 -> connection.execWatching(asked, null, line -> { }, Duration.ofSeconds(10));
                    case 2 -> connection.execInteractive(asked, line -> { }, live -> { }, Duration.ofSeconds(10));
                    default -> connection.execInto(asked, new java.io.ByteArrayOutputStream(), sent -> { }, () -> false,
                            Duration.ofSeconds(10));
                };
                assertTrue(entry.ran(), i + ": " + entry.error());
                assertEquals(1, times(asked), "once and only once");
            }
        }
    }

    private static String said(Tunnel tunnel) throws IOException {
        try (Socket here = new Socket(InetAddress.getLoopbackAddress(), tunnel.localPort())) {
            here.setSoTimeout(20_000);
            here.getOutputStream().write("hello".getBytes(StandardCharsets.UTF_8));
            return new String(here.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (java.net.SocketException reset) {
            return "";
        }
    }

    @Test
    void leavingAServerReachedThroughAnotherLeavesTheOtherAlone() throws Exception {
        try (TestServer behind = new TestServer(temp.resolve("behind.ser"), 0, null); SshConnection first = open(true)) {
            for (int i = 0; i < 3; i++) {
                SshConnection second = SshConnection.openThrough(first, new SshTarget(TestServer.USER, "127.0.0.1", behind.port()),
                        new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), key -> true,
                        List.of(pin(behind)));
                CompletableFuture<CommandEntry> busy = CompletableFuture.supplyAsync(() -> second.exec("flood 30000000"));
                Thread.sleep(60);
                second.close();
                busy.get();
                assertEquals("here " + i, first.exec("echo here " + i).output().strip());
            }
            assertEquals(1, between.taken(), "its line never broke");
        }
    }

    @Test
    void aServerBehindABastionComesBackThroughItWithBothAccesses() throws Exception {
        try (TestServer gate = new TestServer(temp.resolve("gate.ser"), 0, null, "jump", "gate word");
             BadLine line = new BadLine(gate.port());
             SshConnection connection = SshConnection.open(server.target(), new SshCredentials.Password(TestServer.PASSWORD.toCharArray()),
                     prompted::add, temp.resolve("known_hosts"), step -> { }, new Route(List.of(new Route.Hop(
                             new SshTarget("jump", "127.0.0.1", line.port()), new SshCredentials.Password("gate word".toCharArray())))))) {
            connection.keepOpen();
            assertEquals("one", connection.exec("echo one").output().strip());
            line.cut();
            assertEquals("two", connection.exec("echo two").output().strip());
            assertEquals(List.of("jump:gate word", "jump:gate word"), gate.offered, "signed in to twice, with its own password");
            assertEquals(2, prompted.size(), "nobody is asked again");
        }
    }

    @Test
    void aServerReachedThroughAnotherComesBackWithIt() throws Exception {
        try (TestServer behind = new TestServer(temp.resolve("behind.ser"), 0, null); SshConnection first = open(true);
             SshConnection second = SshConnection.openThrough(first, new SshTarget(TestServer.USER, "127.0.0.1", behind.port()),
                     new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), key -> true, List.of(pin(behind)))) {
            second.keepOpen();
            assertEquals("one", second.exec("echo one").output().strip());
            between.cut();
            assertEquals("two", second.exec("echo two").output().strip());
            assertTrue(first.isConnected());
        }
    }

    @Test
    void aServerReachedThroughAnotherDoesNotWaitOnceTheOtherIsBack() throws Exception {
        try (TestServer behind = new TestServer(temp.resolve("behind.ser"), 0, null); SshConnection first = open(true);
             SshConnection second = SshConnection.openThrough(first, new SshTarget(TestServer.USER, "127.0.0.1", behind.port()),
                     new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), key -> true, List.of(pin(behind)))) {
            second.keepOpen();
            between.refuse(true);
            between.cut();
            // The third try is over, and the fourth waits three seconds.
            until(() -> second.state().stage() == Stage.CUT && second.state().attempt() >= 3 && second.state().next() != null,
                    "a third try");
            between.refuse(false);
            first.reconnect();
            until(first::isConnected, "the first again");
            long back = System.nanoTime();
            until(second::isConnected, "the second again");
            assertTrue(System.nanoTime() - back < TimeUnit.MILLISECONDS.toNanos(1_500), "with it, not after its own pause");
        }
    }

    /** A reading that waited for the line says nothing of the server: the figures of the main window do not rest for it. */
    @Test
    void whatIsReadEveryTwoSecondsGoesOnAsSoonAsTheLineIsBack() throws Exception {
        TestServer.ANSWERS.put(IdentityParser.COMMAND, """
                @@hostname
                shop-1
                @@os
                PRETTY_NAME="Debian GNU/Linux 13 (trixie)"
                @@kernel
                6.12.38
                @@cpu
                model name : AMD EPYC
                @@cores
                4
                @@memory
                MemTotal:        8130548 kB
                @@user
                uid=1000(deploy) gid=1000(deploy) groups=1000(deploy)
                """);
        List<Long> read = new CopyOnWriteArrayList<>();
        try (SshConnection connection = open(true); ServerMonitor monitor = new ServerMonitor(connection, new CommandService(),
                now -> read.add(System.nanoTime()), why -> { })) {
            monitor.start();
            until(() -> read.size() >= 2, "a reading, and the next");
            // The one after waits four seconds without a word, then the line breaks and is there again at once.
            between.freeze(true);
            Thread.sleep(4_500);
            between.cut();
            between.freeze(false);
            until(connection::isConnected, "opened again");
            long back = System.nanoTime();
            until(() -> read.stream().filter(at -> at > back).count() >= 3, "three readings more");
            long took = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - back);
            assertTrue(took < 7_500, "one every two seconds, without a rest for the line: " + took + " ms");
        } finally {
            TestServer.ANSWERS.clear();
        }
    }

    /** The key it shows, as a link writes it down. */
    private String pin(TestServer other) throws Exception {
        Path known = temp.resolve("pins-" + other.port());
        SshConnection.open(new SshTarget(TestServer.USER, "127.0.0.1", other.port()),
                new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), key -> true, known).close();
        return new String(com.kubo.vault.LocalSeal.forFile(known).read(known), StandardCharsets.UTF_8).strip();
    }
}
