package com.kubo.i18n;

import com.kubo.command.CommandEntry;
import com.kubo.files.FileCommands;
import com.kubo.model.files.FileText;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.PackageSheet;
import com.kubo.model.packages.ServiceRisk;
import com.kubo.model.packages.SigningKey;
import com.kubo.packages.PackageCommands;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

class FrenchBoundariesTest {

    @AfterEach
    void english() {
        Words.use(Words.Language.ENGLISH);
    }

    @Test
    void packageLabelsFollowTheLanguageEvenAfterTheirEnumsWereLoaded() {
        Words.use(Words.Language.ENGLISH);
        assertEquals("may close the way in", ServiceRisk.of("ssh.service").badge());
        Words.use(Words.Language.FRENCH);
        assertEquals("peut couper l'accès", ServiceRisk.of("ssh.service").badge());
        assertFalse(ServiceRisk.safeToBatch("ssh.service"));
        assertTrue(ServiceRisk.safeToBatch("nginx.service"));
    }

    @Test
    void sizeAndExpiryUseFrenchFormatsWithoutChangingEnglish() {
        SigningKey key = new SigningKey("/etc/apt/keyrings/vendor.gpg", "vendor", "ABCDEF",
                LocalDate.of(2026, 11, 20));
        Words.use(Words.Language.FRENCH);
        assertEquals("2,0 Go", PackageSheet.bytes(2L * 1024 * 1024 * 1024));
        assertTrue(key.note(LocalDate.of(2026, 11, 19)).startsWith("Expire dans 1 jour, le 20 nov. 2026."));
        assertTrue(key.note(LocalDate.of(2026, 11, 18)).startsWith("Expire dans 2 jours, le 20 nov. 2026."));
        Words.use(Words.Language.ENGLISH);
        assertEquals("2.0 GB", PackageSheet.bytes(2L * 1024 * 1024 * 1024));
        assertTrue(key.note(LocalDate.of(2026, 11, 19)).startsWith("Expires in 1 day, on 2026-11-20."));
    }

    @Test
    void frenchDoesNotChangeAptCommandsOrParsingItsEnglishOutput() {
        Words.use(Words.Language.FRENCH);
        assertEquals("apt-get install nginx", PackageCommands.said(new Job(Job.Kind.INSTALL, java.util.List.of("nginx"))));
        assertTrue(PackageCommands.nameProblem("nginx; reboot").isPresent());
        Forecast forecast = Forecast.read("The following packages will be REMOVED:\n  openssh-server\n"
                + "0 upgraded, 0 newly installed, 1 to remove and 0 not upgraded.\n");
        assertEquals(java.util.List.of("openssh-server"), forecast.closing());
    }

    @Test
    void binaryIdentityAndFileContentStayIntactInFrench() {
        Words.use(Words.Language.FRENCH);
        FileText binary = FileCommands.parseRead("/a", success("1:0:1 w\nELF\0\0"));
        assertEquals("Binary file", binary.readOnlyReason(), "the editor uses this identity to disable binary files");
        assertEquals("Fichier binaire", Words.t(binary.readOnlyReason()));
        assertEquals("", binary.text());
        FileText text = FileCommands.parseRead("/a", success("1:0:1 w\nread\r\nlog\r\n"));
        assertEquals("read\nlog\n", text.text());
        assertTrue(text.crlf());
        assertFalse(text.readOnly());
        assertEquals("Saisissez un nom", FileCommands.nameProblem("").orElseThrow());
    }

    @Test
    void theSameWordIsSaidOtherwiseWhereItMeansSomethingElse() {
        Words.use(Words.Language.FRENCH);
        assertEquals("lire", Words.t("read"));
        assertEquals("lecture", Words.context("access", "read"));
        assertEquals("copier", Words.t("copy"));
        assertEquals("copie", Words.context("action", "copy"));
        Words.use(Words.Language.ENGLISH);
        assertEquals("read", Words.context("access", "read"));
        assertEquals("copy", Words.context("action", "copy"));
    }

    private static CommandEntry success(String output) {
        return new CommandEntry(Instant.EPOCH, "read", false, 0, output, "", Duration.ZERO);
    }
}
