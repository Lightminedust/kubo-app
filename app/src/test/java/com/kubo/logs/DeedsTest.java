package com.kubo.logs;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DeedsTest {

    /** What was done, and to what: the commands Kubo sends, and those people type. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\u0001', value = {
            "systemctl restart nginx.service | POWER | restart | nginx.service",
            "sudo systemctl enable --now cron | POWER | start | cron",
            "docker restart shop-api | BOX | restart | shop-api",
            "docker rm -f shop-api | GONE | delete | shop-api",
            "docker network rm 'quiet' | GONE | delete the network | quiet",
            "docker compose -p 'blog' --project-directory '/srv/blog' up -d | BOX | start | blog",
            "rm -rf --one-file-system -- '/srv/shop/tmp' | GONE | delete | /srv/shop/tmp",
            "mkdir -p -- '/srv/shop/new' | FILE | create | /srv/shop/new",
            "chmod 640 -- '/srv/shop/.env' | FILE | change the rights of | /srv/shop/.env",
            "mv -- '/srv/a.txt' ~/.local/share/Trash/files/ | GONE | throw away | /srv/a.txt",
            "DEBIAN_FRONTEND=noninteractive apt-get install -y -- redis-tools | PACKAGE | install | redis-tools",
            "ufw allow 443/tcp comment 'shop' | DOOR | allow | 443/tcp",
            "ufw deny from 198.51.100.7 | DOOR | block | 198.51.100.7",
            "firewall-cmd --zone=public --add-port=443/tcp && firewall-cmd --permanent --zone=public --add-port=443/tcp | DOOR | allow | port 443/tcp",
            "firewall-cmd --zone=docker --add-rich-rule='rule family=\"ipv4\" source address=\"172.20.0.0/16\" port port=\"5000\" protocol=\"tcp\" drop' | DOOR | block | 5000/tcp",
            "firewall-cmd --add-rich-rule='rule priority=\"-1\" port port=\"22\" protocol=\"tcp\" accept' | DOOR | allow | 22/tcp",
            "firewall-cmd --permanent --remove-service=ssh | DOOR | take off the rule | service ssh",
            "usermod -aG 'docker' 'lea' | PEOPLE | add to the group | lea",
            "useradd -m -s '/bin/sh' 'shop-worker' | PEOPLE | add the account | shop-worker",
            "git -C '/srv/shop' pull --ff-only | GIT | pull | /srv/shop",
            "pm2 restart 'shop-api' | POWER | restart | shop-api",
            "crontab -u deploy - | TASK | change the crontab of | deploy",
    })
    void saysWhatWasDone(String command, Deed.Sort sort, String verb, String object) {
        Deed deed = Deeds.of(command.strip());
        assertTrue(deed.acts(), command);
        assertEquals(verb + " " + object, deed.verb() + " " + deed.object());
        assertEquals(sort, deed.sort());
    }

    @Test
    void aRuleSaysForWhomItIs() {
        assertEquals("198.51.100.7", Deeds.of("firewall-cmd --permanent --add-rich-rule='rule family=\"ipv4\" source address=\"198.51.100.7\" "
                + "port port=\"5432\" protocol=\"tcp\" accept'").with());
        assertEquals("198.51.100.7", Deeds.of("firewall-cmd --add-rich-rule='rule family=\"ipv4\" source address=\"198.51.100.7\" drop'").object());
    }

    /** Reading is never told as doing, however long the line. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '\u0001', value = {
            "systemctl list-units --type=service --all --no-pager --plain",
            "systemctl show nginx.service --no-pager",
            "docker ps -a --no-trunc --format '{{json .}}'",
            "LC_ALL=C ss -tlnp",
            "LC_ALL=C ufw status numbered",
            "LC_ALL=C firewall-cmd --list-all-zones",
            "git -C '/srv/shop' status --porcelain=v2",
            "wget -qO- http://127.0.0.1/",
            "crontab -l",
            "apt-get install --print-uris redis-tools",
            "echo @@stat; head -n1 /proc/stat; echo @@meminfo; cat /proc/meminfo",
            "tar -xOf a.tar.gz b.txt",
    })
    void readingIsNotDoing(String command) {
        assertFalse(Deeds.of(command.strip()).acts(), command);
    }

    @Test
    void whatCannotBeReadIsStillSomething() {
        for (String odd : new String[]{"", " ", "'", "$(", "if then fi", "((((", "a\u0000b", "<<EOF"}) {
            assertEquals(Deeds.of(odd), Deeds.of(odd), "never throws, always says the same");
        }
    }

    /** Every verb the rules may give has its French word. */
    @Test
    void everyVerbHasItsFrench() throws IOException {
        Map<?, ?> french = new ObjectMapper().readValue(Path.of("src/main/resources/com/kubo/i18n/fr.json").toFile(), Map.class);
        TreeSet<String> missing = new TreeSet<>();
        Matcher made = Pattern.compile("did\\(Sort\\.\\w+, \\d+, ([^;]*?)\\)[;:\\s,]").matcher(Files.readString(
                Path.of("src/main/java/com/kubo/logs/Deeds.java")).replaceAll("\\s+", " "));
        Pattern literal = Pattern.compile("^(?:[^\"]*\\? )?\"([a-z][a-z ]+)\"(?: : \"([a-z][a-z ]+)\")?");
        int seen = 0;
        while (made.find()) {
            Matcher verb = literal.matcher(made.group(1));
            if (verb.find()) {
                for (int i = 1; i <= 2; i++) {
                    if (verb.group(i) != null) {
                        seen++;
                        if (!french.containsKey("deed::" + verb.group(i))) {
                            missing.add(verb.group(i));
                        }
                    }
                }
            }
        }
        assertTrue(seen > 80, "read " + seen);
        assertEquals("[]", missing.toString());
    }
}
