package com.kubo.files;

import com.kubo.model.files.Place;
import com.kubo.model.files.PlaceBook;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlacesTest {

    private static PlaceBook read(String... lines) {
        return Places.parse(String.join("\n", lines) + "\n@@end\n");
    }

    private static List<String> at(PlaceBook book, String path) {
        return book.at(path).stream().map(place -> place.kind() + " " + place.name() + " " + place.detail() + " "
                + place.state()).toList();
    }

    @Test
    void aSiteIsTheFolderItIsServedFromOrTheOneOfTheProgramItIsHandedTo() {
        PlaceBook book = read("@@sites", "shop.example.com|/var/www/shop||/etc/nginx/sites-enabled/shop",
                "api.example.com||3000|/etc/nginx/sites-enabled/api", "_|$here/www||/etc/nginx/nginx.conf",
                "@@ports", "3000 812", "@@folders", "812\t/srv/api", "@@programs", "  812 node");

        assertEquals(List.of("SITE shop.example.com /etc/nginx/sites-enabled/shop UNKNOWN"), at(book, "/var/www/shop"));
        assertEquals(List.of("SITE api.example.com /etc/nginx/sites-enabled/api UNKNOWN", "PROGRAM node 3000 RUNNING"),
                at(book, "/srv/api"));
        assertEquals(3, book.all().size(), "a folder written with a variable is not known");
    }

    @Test
    void aServiceIsWhereItRunsAndWhereItsProgramIs() {
        PlaceBook book = read("@@units", "Id=shop.service", "ActiveState=active", "WorkingDirectory=/srv/shop",
                "Exec=/usr/bin/node /srv/shop/server.js", "@@@", "Id=mail.service", "ActiveState=failed",
                "WorkingDirectory=!/opt/mail", "@@@", "Id=ssh.service", "ActiveState=active", "Exec=/usr/sbin/sshd -D");

        assertEquals(List.of("SERVICE shop  RUNNING"), at(book, "/srv/shop"));
        assertEquals(List.of("SERVICE shop  RUNNING"), at(book, "/srv/shop/server.js"));
        assertEquals(List.of("SERVICE mail  FAILED"), at(book, "/opt/mail"));
        assertEquals(3, book.all().size(), "what the packages of the system run is not told");
    }

    @Test
    void whatRunsInAContainerOrAtAKeyboardIsNoProgramOfAFolder() {
        PlaceBook book = read("@@groups", "7 !", "8 shop.service", "@@folders", "7\t/srv/inside", "8\t/srv/shop",
                "9\t/srv/shop", "10\t/srv/tool", "11\t/home/nell", "@@programs", "7 node", "8 node", "9 bash", "10 python3",
                "11 python3");

        assertTrue(book.at("/srv/inside").isEmpty());
        assertEquals(List.of("SERVICE shop  RUNNING"), at(book, "/srv/shop"));
        assertEquals(List.of("PROGRAM python3  RUNNING"), at(book, "/srv/tool"));
        assertTrue(book.at("/home/nell").isEmpty(), "standing in one's home says nothing of it");

        PlaceBook byHand = read("@@units", "Id=rescue.service", "ActiveState=inactive", "WorkingDirectory=-/root", "@@groups",
                "5 ssh.service", "6 ssh.service", "7 shop.service", "@@folders", "5\t/srv/tool", "6\t/srv/tool",
                "7\t/home/nell", "@@programs", "5 bash", "6 python3", "7 node");
        assertEquals(List.of("PROGRAM python3  RUNNING"), at(byHand, "/srv/tool"), "by its name, not the service of the line");
        assertEquals(1, byHand.all().size());
    }

    @Test
    void containersComposeTasksAndDisks() {
        PlaceBook book = read("@@containers", "compose|/srv/metrics|metrics|running", "compose|/srv/metrics|metrics|exited",
                "bind|/srv/data|/shop-db|running", "bind|/var/run/docker.sock|/watch|running",
                "volume|/var/lib/docker/volumes/pg/_data|/shop-db|running", "@@cron",
                "15 3 * * * nell /srv/backup.sh >> /srv/backup.log 2>&1", "@daily /srv/clean.sh", "PATH=/usr/bin:/bin",
                "@@disks", "91%|ext4|/dev/sdb1|/mnt/data", "3%|vfat|/dev/sda1|/boot/efi");

        assertEquals(List.of("COMPOSE metrics 1/2 RUNNING"), at(book, "/srv/metrics"));
        assertEquals(List.of("CONTAINER shop-db  RUNNING"), at(book, "/srv/data"));
        assertEquals(List.of("CONTAINER shop-db  RUNNING"), at(book, "/var/lib/docker/volumes/pg"));
        assertTrue(book.at("/var/run/docker.sock").isEmpty());
        assertEquals(List.of("TASK backup.sh 15 3 * * * UNKNOWN"), at(book, "/srv/backup.sh"));
        assertTrue(book.at("/srv/backup.log").isEmpty(), "what a task writes to is not what it runs");
        assertEquals(List.of("TASK clean.sh @daily UNKNOWN"), at(book, "/srv/clean.sh"));
        assertEquals(List.of("DISK sdb1 91 UNKNOWN"), at(book, "/mnt/data"));
        assertTrue(book.at("/boot/efi").isEmpty());
    }

    @Test
    void whatIsUnderAFolderAndAroundAPath() {
        PlaceBook book = new PlaceBook(List.of(
                new Place(Place.Kind.SERVICE, "/srv/shop", "shop", "", Place.State.RUNNING),
                new Place(Place.Kind.SERVICE, "/srv/shop/server.js", "shop", "", Place.State.RUNNING),
                new Place(Place.Kind.SITE, "/srv/shop-web/", "shop.example.com", "", Place.State.UNKNOWN)));

        assertEquals(List.of("shop.example.com", "shop"), book.under("/srv").stream().map(Place::name).toList(),
                "each thing once, however many of its folders are there");
        assertTrue(book.under("/srv/shop-web").isEmpty(), "its own use is not under it");
        assertTrue(book.under("/srv/shop").isEmpty(), "nor is its own program");
        assertEquals(1, book.at("/srv/shop-web").size(), "a slash at the end changes nothing");
        assertEquals("shop", book.around("/srv/shop/src/index.js").orElseThrow().name());
        assertTrue(book.around("/srv/other").isEmpty());
        assertEquals(2, book.under("/").size());
    }
}
