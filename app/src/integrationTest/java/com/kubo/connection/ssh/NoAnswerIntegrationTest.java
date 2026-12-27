package com.kubo.connection.ssh;

import com.kubo.apps.AppService;
import com.kubo.bridge.BridgeService;
import com.kubo.command.CommandService;
import com.kubo.command.NoAnswer;
import com.kubo.command.RemoteRunner;
import com.kubo.databases.StoreReader;
import com.kubo.databases.StoreReader;
import com.kubo.docker.DockerCommands;
import com.kubo.docker.DockerService;
import com.kubo.files.FileBrowser;
import com.kubo.github.GitService;
import com.kubo.hardware.HardwareService;
import com.kubo.health.Finding;
import com.kubo.health.HealthService;
import com.kubo.kubernetes.KubeService;
import com.kubo.links.LinkService;
import com.kubo.machines.VmService;
import com.kubo.model.docker.DockerStatus;
import com.kubo.model.files.DirectoryListing;
import com.kubo.model.tasks.CronSource;
import com.kubo.network.NetworkService;
import com.kubo.packages.PackageService;
import com.kubo.privilege.Privilege;
import com.kubo.privilege.RootAccess;
import com.kubo.privilege.RootSession;
import com.kubo.secrets.SecretsService;
import com.kubo.services.ServiceReader;
import com.kubo.tasks.TaskService;
import com.kubo.tools.HelperService;
import com.kubo.tools.ToolService;
import com.kubo.trust.TrustService;
import com.kubo.users.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a server did not answer stays unknown: nothing Kubo reads may take its silence for a server with nothing on it. */
@Timeout(60)
class NoAnswerIntegrationTest {

    @TempDir
    Path temp;

    private TestServer server;
    private BadLine between;
    private SshConnection connection;
    private final CommandService commands = new CommandService();
    private final RootSession root = new RootSession(RootAccess.SUDO_NOPASSWD);

    /** A connection nobody keeps open: once its line is cut, each command fails at once. */
    @BeforeEach
    void cut() throws Exception {
        server = new TestServer(temp.resolve("host.ser"), 0, null);
        between = new BadLine(server.port());
        connection = SshConnection.open(new SshTarget(TestServer.USER, "127.0.0.1", between.port()),
                new SshCredentials.Password(TestServer.PASSWORD.toCharArray()), key -> true, temp.resolve("known_hosts"));
        assertTrue(connection.exec("echo there").ran());
        between.cut();
        assertFalse(connection.exec("echo nobody").ran());
        TestServer.forgetReceived();
    }

    @AfterEach
    void stop() throws Exception {
        connection.close();
        between.close();
        server.close();
    }

    @Test
    void whatIsReadFailsRatherThanComeBackEmpty() {
        Privilege privilege = root.privilege();
        RemoteRunner runner = new RemoteRunner(connection, commands, root, CommandService.Origin.MACHINES);
        DockerService docker = new DockerService(connection, commands, privilege);
        Map<String, Executable> readings = new LinkedHashMap<>();
        readings.put("the apps", () -> new AppService(connection, commands, privilege).read());
        readings.put("the bridges", () -> new BridgeService(runner).read());
        readings.put("the databases", () -> new StoreReader(connection, commands, root).look());
        readings.put("the containers", docker::list);
        readings.put("the repositories", () -> new GitService(connection, commands, root).find());
        readings.put("the hardware", () -> new HardwareService(runner).read());
        readings.put("the cluster", () -> new KubeService(runner).read());
        readings.put("the links", () -> new LinkService(runner, connection).read());
        readings.put("the machines", () -> new VmService(runner).detect());
        readings.put("the network", () -> new NetworkService(connection, commands, privilege, docker).read());
        readings.put("the packages", () -> new PackageService(connection, commands, privilege).read());
        readings.put("the map of the databases", () -> new StoreReader(connection, commands, root).look());
        readings.put("the keys", () -> new SecretsService(runner).read());
        readings.put("the services", () -> new ServiceReader(connection, commands).read());
        readings.put("the tasks", () -> new TaskService(connection, commands, privilege).read());
        readings.put("a crontab, looked at again before it is written", () -> new TaskService(connection, commands, privilege)
                .write(new CronSource(CronSource.Kind.USER, "deploy", "0 2 * * * /srv/shop/backup.sh\n"), "", "deploy"));
        readings.put("the helpers", () -> new HelperService(connection, commands, root).read());
        readings.put("the tools", () -> new ToolService(connection, commands).present());
        readings.put("the trust", () -> new TrustService(runner).read());
        readings.put("the accounts", () -> new UserService(connection, commands, privilege).read());
        assertAll(readings.entrySet().stream().map(one -> () -> {
            NoAnswer said = assertThrows(NoAnswer.class, one.getValue(), one.getKey());
            assertFalse(said.getMessage().isBlank(), one.getKey() + " says why");
        }));
    }

    @Test
    void aFolderIsNotSaidToBeEmptyNorClosed() {
        DirectoryListing folder = new FileBrowser(connection, commands).list("/srv");
        assertFalse(folder.answered(), "nothing is known of it");
        assertFalse(folder.error().isBlank(), "and why is said");
        assertTrue(folder.entries().isEmpty());
    }

    @Test
    void theBoardSaysWhatHadNoAnswerAndCallsNothingFine() {
        HealthService board = new HealthService(connection, commands, root);
        assertAll(HealthService.CHECKS.stream().map(check -> () -> {
            List<Finding> found = board.run(check.area());
            assertEquals(1, found.size(), check.area() + ": " + found);
            assertEquals(Finding.Severity.SILENT, found.get(0).severity(), check.area());
        }));
    }

    /** Whether root is needed for Docker is only known once the server says so: it is asked again, not guessed. */
    @Test
    void howToReachDockerIsAskedAgainOnceTheServerAnswers() throws Exception {
        DockerService docker = new DockerService(connection, commands, root.privilege());
        assertEquals(DockerStatus.Availability.NO_ANSWER, docker.detect().availability());
        assertThrows(NoAnswer.class, docker::list);
        connection.reconnect();
        assertEquals("back", connection.exec("echo back").output().strip());
        TestServer.forgetReceived();
        docker.list();
        assertTrue(TestServer.received().stream().anyMatch(sent -> sent.endsWith(DockerCommands.STATUS)),
                "asked again: " + TestServer.received());
    }

    @Test
    void howTheAccountBecomesRootStaysUnknown() {
        assertEquals(RootAccess.UNKNOWN, RootAccess.parse(connection.exec(RootAccess.DETECT).output()));
    }
}
