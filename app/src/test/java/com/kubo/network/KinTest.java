package com.kubo.network;

import com.kubo.model.network.Connection;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Kin;
import com.kubo.model.network.ListeningSocket;
import com.kubo.model.network.PmApp;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.ServiceOwner.Kind;
import com.kubo.model.server.ListeningPort;
import com.kubo.model.server.ListeningPort.Protocol;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Whose a process is, and which program a port belongs to: a call has the same name at both ends. */
class KinTest {

    private static final PmApp API = new PmApp("shop-api", 0, 2201, "online", 1, 1024, 0, 0);
    /** Started with npm: PM2 knows npm, and what answers is its grandchild. */
    private static final PmApp WEB = new PmApp("shop-web", 1, 2300, "online", 1, 1024, 0, 0);
    private static final Kin KIN = new Kin(Map.of(2201, 900, 2300, 900, 2311, 2300, 2322, 2311, 900, 1, 77, 77),
            List.of(API, WEB));

    private static PmApp cluster(String name, int id, int pid, int port) {
        return new PmApp(name, id, pid, "online", 1, 1024, 0, 0, true, port);
    }

    private static Connection held(int port, int pid) {
        return new Connection(Protocol.TCP, "10.0.0.5", port, "192.0.2.17", 51000, "node", pid, true);
    }

    private static Endpoint endpoint(Protocol protocol, int port, String process, int pid, ServiceOwner owner) {
        return new Endpoint(new ListeningSocket(new ListeningPort(protocol, "127.0.0.1", port, process), pid), owner,
                List.of(), Endpoint.Reach.ISOLATED);
    }

    private static Endpoint service(int port, String process, int pid) {
        return endpoint(Protocol.TCP, port, process, pid, ServiceOwner.system(process, pid));
    }

    @Test
    void aProcessWorksForTheApplicationThatStartedItHoweverLongAgo() {
        assertEquals(Optional.of(API), KIN.app(2201));
        assertEquals(Optional.of(WEB), KIN.app(2322), "npm started a shell, which started node");
        assertEquals(Optional.empty(), KIN.app(900), "PM2 itself is none of its applications");
        assertEquals(Optional.empty(), KIN.app(-1));
        assertEquals(Optional.empty(), KIN.app(77), "one that says it started itself");
        assertTrue(KIN.from(2322, 2300) && KIN.from(2300, 2300));
        assertFalse(KIN.from(2300, 2322));
    }

    @Test
    void aStoppedApplicationHasNoProcess() {
        Kin kin = new Kin(Map.of(), List.of(new PmApp("shop-old", 0, 0, "stopped", 0, 0, 0, 0)));
        assertEquals(Optional.empty(), kin.app(0));
    }

    @Test
    void aPortPm2HoldsItselfIsKnownByWhatPm2CallsItself() {
        assertTrue(Kin.heldByPm2(service(3080, "PM2 v5.4.3: God", 900).socket()));
        assertFalse(Kin.heldByPm2(service(3080, "node", 2201).socket()));
    }

    @Test
    void behindAPortPm2HoldsIsTheApplicationWithSomebodyOnIt() {
        PmApp first = cluster("shop-web", 0, 3001, 0);
        PmApp second = cluster("shop-admin", 1, 3002, 0);
        Kin kin = new Kin(Map.of(), List.of(first, second));
        assertEquals(Optional.of(second), kin.behind(3080, List.of(held(443, 3001), held(3080, 3002))));
        assertEquals(Optional.empty(), kin.behind(3080, List.of()), "nobody is on it and two could be there");
        assertEquals(Optional.empty(), KIN.behind(3080, List.of(held(3080, 2201))),
                "one that has a port of its own is not behind that of PM2");
    }

    @Test
    void behindAPortPm2HoldsIsTheOneToldToAnswerThereOrTheOnlyOneToldNothing() {
        PmApp told = cluster("shop-web", 0, 3001, 3080);
        PmApp silent = cluster("shop-admin", 1, 3002, 0);
        PmApp twin = cluster("shop-admin", 2, 3003, 0);
        Kin kin = new Kin(Map.of(), List.of(told, silent, twin));
        assertEquals(Optional.of(told), kin.behind(3080, List.of()));
        assertEquals(Optional.of(silent), kin.behind(4000, List.of()), "two processes of one application are one");
    }

    @Test
    void aPortBelongsToTheApplicationTheContainerOrTheServiceBehindIt() {
        Endpoint api = endpoint(Protocol.TCP, 3000, "node", 2201,
                new ServiceOwner(Kind.PM2, "shop-api", "online", "shop-api", 2201));
        Endpoint redis = endpoint(Protocol.TCP, 6379, "docker-proxy", 1500,
                new ServiceOwner(Kind.DOCKER, "shop-redis", "redis:7", "abc", 1500));
        Endpoint names = endpoint(Protocol.UDP, 53, "systemd-resolve", 600, ServiceOwner.system("systemd-resolve", 600));
        Endpoint other = endpoint(Protocol.TCP, 53, "dnsmasq", 601, ServiceOwner.system("dnsmasq", 601));
        Programs programs = new Programs(List.of(api, redis, names, other), KIN);

        assertEquals(new Program(Kind.PM2, "shop-api", 0), programs.of(api));
        assertEquals(Program.container("shop-redis"), programs.of(redis));
        assertEquals("dnsmasq", programs.at(53).orElseThrow().name(), "TCP first");
        assertEquals(Optional.empty(), programs.at(8080));
        assertEquals(Optional.of(programs.of(other)), programs.named("dnsmasq"));
        assertEquals(Optional.empty(), programs.named("shop-redis"), "a container is not a service");
        assertEquals(programs.of(api), programs.of(2201, "node", ""), "who calls is who answers");
        assertEquals("shop-web", programs.of(2322, "node", "").name());
    }

    @Test
    void portsNobodyWouldNameAreNotTakenForOneProgram() {
        Endpoint one = endpoint(Protocol.TCP, 5432, "", -1, ServiceOwner.unknown());
        Endpoint two = endpoint(Protocol.TCP, 6379, "", -1, ServiceOwner.unknown());
        Programs programs = new Programs(List.of(one, two), KIN);
        assertNotEquals(programs.of(one), programs.of(two));
        assertFalse(programs.of(one).known());
        assertEquals(Program.UNKNOWN, programs.of(-1, "", ""));
    }

    @Test
    void twoServersOfTheSameNameAreTwoPrograms() {
        Endpoint shop = service(3000, "node", 4100);
        Endpoint blog = service(3001, "node", 4200);
        Kin kin = new Kin(Map.of(4100, 1, 4210, 4200, 4200, 1), List.of());
        Programs programs = new Programs(List.of(shop, blog), kin);

        assertNotEquals(programs.of(shop), programs.of(blog));
        assertEquals(programs.of(shop), programs.of(4100, "node", ""));
        assertEquals(programs.of(blog), programs.of(4210, "node", ""), "a process it started");
        assertEquals(new Program(Kind.SYSTEM, "node", 0), programs.of(9999, "node", ""), "neither of the two");
    }

    @Test
    void aServiceNamesWhatRunsOnAnInterpreterAndWhatTheAccountMayNotSee() {
        Programs programs = new Programs(List.of(), KIN);
        assertEquals("shop-queue", programs.of(9999, "python3", "shop-queue.service").name(), "python3 says nothing of it");
        assertEquals("nginx", programs.of(-1, "", "nginx.service").name());
        assertEquals("postgres", programs.of(-1, "", "postgresql@17-main.service").name(), "as its process is called");
        assertFalse(programs.of(-1, "", "docker.service").known(), "it holds the ports of its containers: which is not known");
        assertFalse(programs.of(-1, "", "user@1000.service").known(), "all that an account runs is in there");
    }

    @Test
    void whoeverIsSignedInIsOnSshdWhateverItsProcessIsCalled() {
        Programs programs = new Programs(List.of(service(22, "sshd", 812)), KIN);
        assertEquals(programs.of(service(22, "sshd", 812)), programs.of(8213, "sshd-session", ""));
    }
}
