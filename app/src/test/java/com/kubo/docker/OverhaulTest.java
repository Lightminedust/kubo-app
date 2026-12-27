package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Overhaul.Fate;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Where;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class OverhaulTest {

    private static final String FILE = """
            services:
              web:
                image: shop/web:1
                ports:
                  - "8080:80"
                depends_on:
                  - db
              db:
                image: postgres:16.3
                volumes:
                  - data:/var/lib/postgresql/data
              worker:
                image: shop/worker:1
              move:
                image: shop/move:1
            networks:
              back:
            volumes:
              data:
            """;

    private static final Yard YARD = Looks.yard(
            Looks.box("shop-web-1", 10).in("shop", "web").of("shop/web:1"),
            Looks.box("shop-db-1", 11).in("shop", "db").of("postgres:16.3").volume("shop_data", "/var/lib/postgresql/data"),
            Looks.box("shop-worker-1", 12).in("shop", "worker").of("shop/worker:1").state("exited", "Exited (143) 2 days ago"));

    private static Stack stack() {
        return new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN, List.of(), "",
                List.of());
    }

    private static Draft draft() {
        return new Draft(List.of(new Jobs.Text("/srv/shop/compose.yml", FILE)), new Jobs.Text("/srv/shop/.env", null));
    }

    private static List<String> names(List<Box> all) {
        return all.stream().map(Box::name).toList();
    }

    @Test
    void onlyWhatIsNoLongerTheSameIsTouched() throws Exception {
        Draft draft = draft();
        Port was = draft.file().service("web").ports().get(0);
        draft.change("", pens -> pens.port("web", was, new Port("", 8090, 80, "tcp", "", Where.NOWHERE)));
        Overhaul its = new Overhaul(YARD, stack(), draft);
        assertEquals(List.of(Fate.AWAY, Fate.SAME, Fate.SAME, Fate.SAME),
                List.of(its.fate("web"), its.fate("db"), its.fate("worker"), its.fate("move")));
        assertEquals(List.of("shop-web-1"), names(its.cut()));
        assertEquals(List.of("shop-db-1"), names(its.kept()));
        assertTrue(its.images().isEmpty() && its.copies().isEmpty());
        String script = Jobs.change(its.change(false, true));
        assertTrue(script.contains("up -d --no-deps"), "the others are left alone");
        assertFalse(script.contains("docker pull") || script.contains("compose pull"));
    }

    /** One that was stopped is made again without being started, and one that has no container is only written. */
    @Test
    void whatSleepsStaysAsleep() throws Exception {
        Draft draft = draft();
        draft.change("", pens -> pens.set("worker", "image", "shop/worker:2"));
        draft.change("", pens -> pens.set("move", "image", "shop/move:2"));
        Overhaul its = new Overhaul(YARD, stack(), draft);
        assertEquals(List.of(Fate.STOPPED, Fate.LATER), List.of(its.fate("worker"), its.fate("move")));
        assertTrue(its.cut().isEmpty() && its.up().isEmpty());
        assertTrue(Jobs.change(its.change(false, true)).contains("--no-start"));

        Draft file = draft();
        file.change("", pens -> pens.set("move", "image", "shop/move:2"));
        assertTrue(new Overhaul(YARD, stack(), file).quiet());
    }

    @Test
    void aDatabaseThatChangesItsVersionIsCopiedFirst() throws Exception {
        Draft draft = draft();
        draft.change("", pens -> pens.set("db", "image", "postgres:16.4"));
        Overhaul its = new Overhaul(YARD, stack(), draft);
        assertEquals(List.of("postgres:16.4"), its.images());
        assertEquals(List.of("shop_data"), its.copies().stream().map(Jobs.Copy::from).toList());
        String script = Jobs.change(its.change(true, true));
        int copy = script.indexOf("say step copy");
        assertTrue(script.indexOf("say step fetch") < script.indexOf("say step stop") && script.indexOf("say step stop") < copy
                && copy < script.indexOf("say step make"));
        assertFalse(Jobs.change(its.change(false, true)).contains("say step copy"));
    }

    @Test
    void whoComesAndWhoLeaves() throws Exception {
        Draft draft = draft();
        draft.change("", pens -> pens.of("web").dropService("web"));
        draft.change("", pens -> pens.of("db").service("cache", Map.of("image", "redis:8")));
        Overhaul its = new Overhaul(YARD, stack(), draft);
        assertEquals(List.of(Fate.GONE, Fate.NEW), List.of(its.fate("web"), its.fate("cache")));
        assertEquals(List.of("shop-web-1"), names(its.gone()));
        assertEquals(List.of("cache"), its.up());
        assertEquals(List.of("redis:8"), its.images());
        assertTrue(its.left().isEmpty());
    }

    /** What was never asked to be deleted is told, and stays. */
    @Test
    void aVolumeTheFileNoLongerHasStaysOnTheServer() throws Exception {
        Draft draft = draft();
        draft.change("", pens -> pens.of("db").dropService("db"));
        draft.change("", pens -> pens.of("web").dropVolume("data"));
        Overhaul its = new Overhaul(YARD, stack(), draft);
        assertEquals(List.of("data"), its.left());
        assertFalse(Jobs.change(its.change(false, true)).contains("docker volume rm 'shop_data'"));
    }

    @Test
    void whatIsWishedOfOneStartedByHand() {
        Service was = ComposeRead.of("""
                services:
                  kuma:
                    image: louislam/uptime-kuma:1
                    ports: ["3001:3001", "3002:3002"]
                    volumes: ["kuma:/app/data"]
                    environment: {TZ: UTC}
                """, Map.of()).service("kuma");
        Service now = ComposeRead.of("""
                services:
                  kuma:
                    image: louislam/uptime-kuma:2
                    ports: ["127.0.0.1:3001:3001", "3002:3002"]
                    volumes: ["kuma:/app/data:ro"]
                    environment: {TZ: Europe/Paris}
                    mem_limit: 512m
                    logging: {driver: none}
                """, Map.of()).service("kuma");
        assertEquals(List.of(new Remake.Version("louislam/uptime-kuma:2"), new Remake.Close(3001, "tcp"),
                new Remake.Open("127.0.0.1", 3001, 3001, "tcp"),
                new Remake.Give("kuma", "/app/data", true), new Remake.Variables(Map.of("TZ", "Europe/Paris")),
                new Remake.Limit(512L * 1024 * 1024, now.cores()), new Remake.Mute()), Remake.wishes(was, now));
        assertTrue(Remake.wishes(now, now).isEmpty());
    }
}
