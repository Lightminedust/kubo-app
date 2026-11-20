package com.kubo.tools;

import com.kubo.model.tools.PackageManager;
import com.kubo.model.tools.Software;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class SoftwareServiceTest {

    @Test
    void detectionAsksForEveryBinaryAndEveryManagerInOneCommand() {
        for (Software software : Software.values()) {
            assertTrue(SoftwareService.DETECT.contains("command -v " + software.binary() + " "), software.name());
        }
        assertTrue(SoftwareService.DETECT.contains("command -v apt-get "));
        assertTrue(SoftwareService.DETECT.endsWith("true"));
    }

    @Test
    void readsWhatIsThere() {
        String output = "@@software\ngit\nnginx\nredis-server\nsomething-else\n@@manager\napt-get\ndnf\n";
        assertEquals(Set.of(Software.GIT, Software.NGINX, Software.REDIS), SoftwareService.parse(output));
        assertEquals(PackageManager.APT, ToolCommands.parseManager(output));
        assertTrue(SoftwareService.parse("").isEmpty());
    }

    @Test
    void installsOnlyKnownPackagesWithTheManagersOwnSentence() {
        assertTrue(SoftwareService.command(Software.DOCKER, PackageManager.APT)
                .startsWith("DEBIAN_FRONTEND=noninteractive apt-get install -y docker.io"));
        assertEquals("pacman -S --noconfirm --needed github-cli", SoftwareService.command(Software.GH,
                PackageManager.PACMAN));
        assertEquals("apk add --no-cache nodejs npm", SoftwareService.command(Software.NODE, PackageManager.APK));
        assertThrows(IllegalArgumentException.class, () -> SoftwareService.command(Software.UFW,
                PackageManager.ZYPPER));
        assertThrows(IllegalArgumentException.class, () -> SoftwareService.command(Software.GIT,
                PackageManager.NONE));
    }

    @Test
    void everyPackageNameIsPlainWords() {
        for (Software software : Software.values()) {
            for (PackageManager manager : PackageManager.values()) {
                String packages = software.packageFor(manager);
                assertTrue(packages.matches("[a-z0-9 ._+-]*"), software + " " + manager + ": " + packages);
            }
        }
    }
}
