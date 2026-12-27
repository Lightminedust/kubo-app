package com.kubo.model.tasks;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class GivenTest {

    private static List<String> to(String command) {
        return Given.to("/opt/shop/backup.sh", command);
    }

    @Test
    void whatFollowsTheScriptIsGivenToIt() {
        assertEquals(List.of("shop", "/srv/backups/shop-$(date +%F).sql.gz"),
                to("/opt/shop/backup.sh shop /srv/backups/shop-$(date +%F).sql.gz >> /var/log/backup.log 2>&1"));
        assertEquals(List.of("a b", "c"), to("cd /opt/shop && ./backup.sh 'a b' \"c\" && echo done"));
        assertEquals(List.of("--all"), to("bash \"/opt/shop/backup.sh\" --all 2> /dev/null"));
        assertEquals(List.of(), to("/opt/shop/backup.sh"));
        assertEquals(List.of(), to("/opt/shop/backup.sh > /dev/null 2>&1"));
        assertEquals(List.of(""), to("/opt/shop/backup.sh ''"));
    }

    @Test
    void itTakesItsPlaceInTheScript() {
        List<String> given = List.of("shop", "/srv/shop.sql.gz");
        assertEquals("pg_dump \"shop\" | gzip > /srv/shop.sql.gz\n", Given.filled("pg_dump \"$1\" | gzip > ${2}\n", given));
        assertEquals("find /srv/old -delete", Given.filled("find ${3:-/srv/old} -delete", given));
        assertEquals("echo $3 $0 $HOME", Given.filled("echo $3 $0 $HOME", given), "what is not given stays as written");
        assertEquals("tar shop /srv/shop.sql.gz", Given.filled("tar $@", given));
        assertEquals("tar $@", Given.filled("tar $@", List.of()));
    }

    @Test
    void notWhereItIsSomethingElse() {
        List<String> given = List.of("shop");
        String text = """
                log() { echo "$1"; }
                save() {
                  cp "$1" /mnt
                }
                function sweep {
                  rm -rf "$1"
                }
                awk '{ print $1 }' /etc/x  # don't take $1
                echo \\$1 "it's $1"
                awk '
                  { print $1 }
                ' "$1"
                """;
        assertEquals(text.replace("\"it's $1\"", "\"it's shop\"").replace("' \"$1\"", "' \"shop\""), Given.filled(text, given));
    }

    @Test
    void twoLinesOfTheSameScriptAreToldApart() {
        assertEquals("vacuum.sh --carts", Doing.nameOf("/opt/shop/vacuum.sh --carts"));
        assertEquals("backup.sh blog", Doing.nameOf("/opt/shop/backup.sh /srv/blog"));
        assertEquals("backup.sh shop daily", Doing.nameOf("/opt/shop/backup.sh shop daily more"));
        assertEquals("backup.sh", Doing.nameOf("/opt/shop/backup.sh /srv/x-$(date +%F).sql"));
    }

    @Test
    void aNameNeverHoldsWhatOpensADoor() {
        assertEquals("backup.sh", Doing.nameOf("/opt/shop/backup.sh --password hunter"));
        assertEquals("backup.sh", Doing.nameOf("/opt/shop/backup.sh --token=abc"));
        assertEquals("backup.sh", Doing.nameOf("/opt/shop/backup.sh -phunter"));
        assertEquals("backup.sh", Doing.nameOf("/opt/shop/backup.sh hunter2"));
        assertEquals("backup.sh", Doing.nameOf("/opt/shop/backup.sh --user admin"));
    }
}
