package com.kubo.docker;

import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.ContainerDetails;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.DockerDisk;
import com.kubo.model.docker.DockerImage;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.docker.Health;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DockerDiskTest {

    private static final String DISK = """
            {"Images":[
              {"ID":"sha256:aaa111bbb222ccc333","Repository":"postgres","Tag":"16","Size":"438MB",
               "SharedSize":"0B","UniqueSize":"438MB","CreatedSince":"3 weeks ago"},
              {"ID":"sha256:ddd444eee555fff666","Repository":"<none>","Tag":"<none>","Size":"1.2GB",
               "SharedSize":"200MB","UniqueSize":"1GB","CreatedSince":"13 months ago"}],
             "Containers":[],
             "Volumes":[{"Name":"data","Links":"1","Size":"90MB"},{"Name":"lone","Links":"0","Size":"310MB"}],
             "BuildCache":[{"ID":"x","Size":"100MB","InUse":"false","Shared":"false"},
                           {"ID":"y","Size":"50MB","InUse":"true","Shared":"false"},
                           {"ID":"z","Size":"70MB","InUse":"false","Shared":"true"}]}
            """;

    private static Box made(String image) {
        DockerContainer container = new DockerContainer("id-" + image, "c", image, ContainerState.RUNNING, Health.NONE, "Up", "", "",
                List.of(), null);
        return new Box(container, Box.unknown(container));
    }

    /** One of which Docker told the image it was really made from. */
    private static Box made(String image, String id) {
        Box box = made(image);
        BoxFacts of = box.facts();
        return new Box(box.container(), new BoxFacts(of.id(), of.name(), of.pid(), image, id, "", of.place(), of.life(), of.rights(), of.plugs(),
                of.mounts(), of.ports(), of.variables(), of.log()));
    }

    private static DockerImage image(String id, String repository, String tag) {
        return new DockerImage(id, repository, tag, 10, "2 days ago", false);
    }

    @Test
    void readsImagesVolumesAndCacheAtOnce() {
        DockerDisk disk = DockerCommands.parseDisk(DISK);

        assertTrue(disk.full());
        assertEquals("<none>", disk.images().get(0).reference(), "largest first");
        assertEquals(1_000_000_000L, disk.images().get(0).own());
        assertEquals("lone", disk.volumes().get(0).name());
        assertEquals(0, disk.volumes().get(0).links());
        assertEquals(150_000_000L, disk.cache(), "what is shared is counted with its image");
        assertEquals(100_000_000L, disk.idle());
        assertEquals(400_000_000L, disk.volumesSize());
    }

    @Test
    void anAnswerThatIsNotTheOneExpectedIsNotAnEmptyDisk() {
        assertNull(DockerCommands.parseDisk(""));
        assertNull(DockerCommands.parseDisk("unknown flag: --format"));
        assertNull(DockerCommands.parseDisk("{\"Type\":\"Images\",\"TotalCount\":\"5\"}"));
    }

    @Test
    void aContainerIsTiedToTheImageItWasMadeFrom() {
        DockerImage latest = image("sha256:0123456789abcdef", "redis", "latest");
        DockerImage seven = image("sha256:fedcba9876543210", "redis", "7");
        DockerImage registry = image("sha256:aaaabbbbccccdddd", "localhost:5000/app", "latest");

        assertEquals(1, DockerDisk.using(latest, List.of(made("redis"))).size(), "no tag is the latest");
        assertEquals(1, DockerDisk.using(latest, List.of(made("redis:latest"))).size());
        assertEquals(0, DockerDisk.using(seven, List.of(made("redis"))).size());
        assertEquals(1, DockerDisk.using(seven, List.of(made("sha256:fedcba9876543210"))).size());
        assertEquals(1, DockerDisk.using(seven, List.of(made("fedcba987654"))).size(), "the tag moved on");
        assertEquals(1, DockerDisk.using(registry, List.of(made("localhost:5000/app"))).size());
    }

    /** Docker lists such an image once, under one of its names: "delete all" would only have taken that name off it. */
    @Test
    void anImageWithSeveralNamesGoesWithAllOfThem() {
        String listed = DISK.strip() + """

                @@names
                sha256:1111111111111111111111111111111111111111111111111111111111111111 shop/web:1.4
                sha256:1111111111111111111111111111111111111111111111111111111111111111 shop/web:latest
                sha256:1111111111111111111111111111111111111111111111111111111111111111 localhost:5000/shop/web:1.4
                sha256:2222222222222222222222222222222222222222222222222222222222222222 <none>:<none>
                """;
        DockerDisk disk = DockerCommands.parseDisk(listed.replace("\"Images\":[", """
                "Images":[{"ID":"sha256:1111111111111111111111111111111111111111111111111111111111111111","Repository":"shop/web",
                "Tag":"1.4","Size":"90MB","UniqueSize":"40MB","CreatedSince":"2 days ago"},"""));
        DockerImage web = disk.images().stream().filter(one -> one.repository().equals("shop/web")).findFirst().orElseThrow();

        assertEquals(List.of("shop/web:1.4", "shop/web:latest", "localhost:5000/shop/web:1.4"), web.names());
        assertEquals(1, DockerDisk.using(web, List.of(made("shop/web"))).size(), "by another of its names");
        assertEquals(1, DockerDisk.using(web, List.of(made("localhost:5000/shop/web:1.4"))).size());
        assertEquals(0, DockerDisk.using(web, List.of(made("shop/web:1.3"))).size());
    }

    @Test
    void theImageOfAContainerIsInUseOnceItsNameMovedToAnother() {
        DockerImage old = new DockerImage("sha256:0123456789abcdef", "<none>", "<none>", 10, "2 months ago", true);
        DockerImage fresh = image("sha256:fedcba9876543210", "ghost", "5");
        Box ghost = made("ghost:5", "sha256:0123456789abcdef");

        assertEquals(1, DockerDisk.using(old, List.of(ghost)).size(), "it is made from that one");
        assertEquals(1, DockerDisk.using(fresh, List.of(ghost)).size(), "it will be from this one, once made again");
    }

    @Test
    void anOldDockerListsAnImageOnceForEachName() {
        List<DockerImage> once = DockerCommands.once(List.of(image("0123456789ab", "shop/web", "1.4"), image("ba9876543210", "redis", "7"),
                image("0123456789ab", "shop/web", "latest")));

        assertEquals(2, once.size());
        assertEquals(List.of("shop/web:1.4", "shop/web:latest"), once.get(0).names());
    }

    @Test
    void whatNobodyUsesIsWhatComesBack() {
        DockerDisk disk = DockerCommands.parseDisk(DISK);

        assertEquals(1_000_000_000L, disk.reclaimable(List.of(made("postgres:16"))));
        assertEquals(1_438_000_000L, disk.reclaimable(List.of()));
    }

    @Test
    void agesAreCountedInMonths() {
        assertEquals(0, new DockerImage("a", "r", "t", 1, "3 weeks ago", false).months());
        assertEquals(13, new DockerImage("a", "r", "t", 1, "13 months ago", false).months());
        assertEquals(24, new DockerImage("a", "r", "t", 1, "2 years ago", false).months());
    }

    @Test
    void networksCarryTheirAddresses() {
        List<DockerNetwork> networks = DockerCommands.parseNetworkDetails("""
                [{"Name":"gemmie","Id":"n1","Driver":"bridge","Scope":"local","Internal":true,
                  "IPAM":{"Config":[{"Subnet":"172.18.0.0/16","Gateway":"172.18.0.1"}]},
                  "Options":{"com.docker.network.bridge.name":"shop0"},
                  "Containers":{"abc":{"Name":"api","IPv4Address":"172.18.0.4/16"}}},
                 {"Name":"host","Id":"n2","Driver":"host","Scope":"local","Internal":false,
                  "IPAM":{"Config":null},"Containers":{}}]
                """);

        assertEquals(2, networks.size());
        assertEquals("172.18.0.0/16", networks.get(0).subnet());
        assertTrue(networks.get(0).internal());
        assertEquals("172.18.0.4", networks.get(0).addresses().get("api"));
        assertTrue(networks.get(0).carriedBy("shop0"));
        assertEquals("", networks.get(1).subnet());
        assertTrue(DockerCommands.parseNetworkDetails("permission denied").isEmpty());
    }

    @Test
    void inspectSaysHowItEndedAndWhatItMayDo() {
        ContainerDetails details = DockerCommands.parseInspect("""
                [{"Id":"abc","Name":"/api","Created":"2026-09-10T08:00:00Z","Path":"node","Args":[],
                  "RestartCount":7,
                  "State":{"Status":"exited","ExitCode":137,"OOMKilled":true,"Error":"",
                           "StartedAt":"2026-09-10T08:00:00Z","FinishedAt":"2026-09-11T08:00:00Z",
                           "Health":{"FailingStreak":3,"Log":[{"Output":"first"},{"Output":"refused\\n"}]}},
                  "Config":{"Image":"api:1","Env":[],"User":"node"},
                  "HostConfig":{"RestartPolicy":{"Name":"always"},"Memory":1048576,"Privileged":true,
                                "NetworkMode":"host"},
                  "NetworkSettings":{"Ports":{},"Networks":{"proxy":{"IPAddress":"172.19.0.3"}}},
                  "Mounts":[{"Type":"bind","Source":"/var/run/docker.sock","Destination":"/var/run/docker.sock","RW":true}]}]
                """);

        assertTrue(details.comesBack());
        assertTrue(details.holdsDocker());
        assertEquals(137, details.inside().exitCode());
        assertTrue(details.inside().oomKilled());
        assertEquals(7, details.inside().restarts());
        assertEquals(3, details.inside().healthStreak());
        assertEquals("refused", details.inside().healthOutput());
        assertEquals(1048576, details.inside().memoryLimit());
        assertTrue(details.inside().privileged());
        assertTrue(details.inside().onHostNetwork());
        assertEquals("proxy", details.inside().plugs().get(0).network());
    }

    @Test
    void neverStartedHasNoMoment() {
        ContainerDetails details = DockerCommands.parseInspect("""
                [{"Id":"abc","Name":"/api","State":{"Status":"created","StartedAt":"0001-01-01T00:00:00Z",
                  "FinishedAt":"0001-01-01T00:00:00Z"},"Config":{},"HostConfig":{}}]
                """);

        assertEquals("", details.inside().startedAt());
        assertEquals("", details.inside().finishedAt());
        assertFalse(details.comesBack());
    }

    @Test
    void everyNameIsQuoted() {
        String name = "a'b; rm -rf /";
        for (String command : List.of(DockerCommands.removeVolume(name), DockerCommands.connect(name, "c"),
                DockerCommands.disconnect("n", name), DockerCommands.createNetwork(name, true),
                DockerCommands.removeNetwork(name), DockerCommands.restartPolicy(name, true),
                DockerCommands.unpause(name), DockerCommands.removeStopped(List.of("x", name)),
                DockerCommands.removeImages(List.of("x", name)))) {
            assertTrue(command.contains("'a'\\''b; rm -rf /'"), command);
        }
        assertThrows(IllegalArgumentException.class, () -> DockerCommands.removeImages(List.of()));
        assertThrows(IllegalArgumentException.class, () -> DockerCommands.removeStopped(List.of()));
    }

    @Test
    void onlyWhatWasShownIsRemoved() {
        // Never a force, never a prune: what started meanwhile is refused by Docker and stays.
        assertFalse(DockerCommands.removeStopped(List.of("one", "two")).contains("-f"));
        assertFalse(DockerCommands.removeImages(List.of("a")).contains("-f"));
    }

    @Test
    void networkNamesAreDockers() {
        assertTrue(DockerCommands.validNetworkName("back_end-1.x"));
        assertFalse(DockerCommands.validNetworkName("-x"));
        assertFalse(DockerCommands.validNetworkName("a b"));
        assertFalse(DockerCommands.validNetworkName(""));
    }

    @Test
    void theBuildersTotalIsReadToo() {
        assertEquals(2_000_000L, DockerCommands.parseReclaimed("ID RECLAIMABLE SIZE\nabc true 2MB\nTotal:\t2MB\n"));
    }

    @Test
    void aRefusedAccountIsNotADaemonThatDoesNotRun() {
        assertEquals(com.kubo.model.docker.DockerStatus.Availability.NO_PERMISSION, DockerCommands.parseStatus(
                "NO\npermission denied while trying to connect to the Docker daemon socket at "
                        + "unix:///var/run/docker.sock", false).availability());
        assertEquals(com.kubo.model.docker.DockerStatus.Availability.STOPPED, DockerCommands.parseStatus(
                "NO\nCannot connect to the Docker daemon at unix:///var/run/docker.sock. Is the docker daemon running?",
                false).availability());
        assertEquals(com.kubo.model.docker.DockerStatus.Availability.NO_ANSWER,
                DockerCommands.parseStatus("", false).availability(), "silence is not an absent docker");
        com.kubo.model.docker.DockerStatus other = DockerCommands.parseStatus("NO\nError response from daemon: "
                + "client version 1.52 is too new", false);
        assertEquals(com.kubo.model.docker.DockerStatus.Availability.OTHER, other.availability());
        assertTrue(other.said().contains("too new"));
        assertEquals(com.kubo.model.docker.DockerStatus.Availability.ABSENT,
                DockerCommands.parseStatus("ABSENT", false).availability());
    }

    @Test
    void composeFolderIsReadAndQuoted() {
        ContainerDetails details = DockerCommands.parseInspect("""
                [{"Id":"abc","Name":"/api","State":{"Status":"running"},
                  "Config":{"Labels":{"com.docker.compose.project.working_dir":"/srv/gemmie"}},"HostConfig":{}}]
                """);
        assertEquals("/srv/gemmie", details.inside().folder());
        assertTrue(DockerCommands.listIn("/srv/a b'c").contains(com.kubo.files.ShellQuote.quote(
                "label=com.docker.compose.project.working_dir=/srv/a b'c")));
    }
}
