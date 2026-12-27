package com.kubo.ui.servers;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.monitor.Serving;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.IntStream;

class ListensTest {

    private static Serving.Program program(String name, int... ports) {
        return new Serving.Program(name, false, IntStream.of(ports).mapToObj(port ->
                new Serving.Port(Math.abs(port), port < 0)).toList());
    }

    /** Each line as it is read: "nginx 80 443", then "(local)" or its address. */
    private static List<String> said(List<Listens.Heard> heard) {
        return Listens.lines(heard).stream().map(line -> line.name() + " " + String.join(" ", line.ports().stream()
                .map(Serving.Run::words).toList()) + (line.local() ? " (local)" : "") + (line.where().isEmpty() ? ""
                : " " + line.where())).toList();
    }

    @Test
    void aProgramIsOneLineWithAllItsPorts() {
        assertEquals(List.of("nginx 80 443", "dovecot 110 143 993"),
                said(Listens.heard(List.of(program("dovecot", 993, 110, 143), program("nginx", 443, 80)))));
    }

    @Test
    void whatOnlyTheServerReachesComesAfterAndAProgramCanBeInBoth() {
        assertEquals(List.of("gitea 2222", "rabbitmq-server 4369 25672", "gitea 3300 (local)",
                        "rabbitmq-server 5672 15672 (local)"),
                said(Listens.heard(List.of(program("rabbitmq-server", 4369, 25672, -5672, -15672),
                        program("gitea", 2222, -3300)))));
    }

    @Test
    void portsThatFollowEachOtherAreWrittenTogether() {
        assertEquals(List.of("node 3001-3012 (local)"),
                said(Listens.heard(List.of(program("node", IntStream.rangeClosed(3001, 3012).map(port -> -port)
                        .toArray())))));
    }

    @Test
    void whatPeopleComeForIsFirstAndThePartsOfTheSystemAreLast() {
        List<String> said = said(Listens.heard(List.of(program("systemd-resolved", 53), program("", 7000),
                program("postgresql", 5432), program("shop-api", 8000), program("nginx", 80))));
        assertEquals(List.of("nginx 80", "shop-api 8000", "postgresql 5432", " 7000", "systemd-resolved 53"), said);
    }

    @Test
    void whatAnswersAtOneAddressOnlySaysWhichOne() {
        List<Listens.Heard> heard = List.of(new Listens.Heard("nginx", Family.WEB, 443, false, ""),
                new Listens.Heard("nginx", Family.WEB, 8443, false, "10.20.0.10"),
                new Listens.Heard("nginx", Family.WEB, 80, false, ""));
        assertEquals(List.of("nginx 80 443", "nginx 8443 10.20.0.10"), said(heard));
    }

    @Test
    void aServerWithNothingOnItSaysNothing() {
        assertTrue(Listens.lines(Listens.heard(List.of())).isEmpty());
    }
}
