package com.kubo.packages;

import com.kubo.model.packages.HomeProgram;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What winget and brew say of the programs of a computer. */
class HomeKeeperTest {

    /** Its titles are in the language of the computer, and what turns while it looks is on the first line. */
    @Test
    void readsTheTableOfWinget() {
        List<HomeProgram> all = HomeKeeper.WINGET.read("""
                \r   - \r   \\ \rNom                  ID                     Version     Disponible Source
                -------------------------------------------------------------------------------
                Git                  Git.Git                2.51.0      2.52.0     winget
                Shop Desk 3          ARP\\Machine\\X64\\Shop D 3.1
                微信                 Tencent.WeChat         3.9.12                 winget
                2 mises à niveau disponibles.
                """);
        assertEquals(List.of(new HomeProgram("Git.Git", "Git", "2.51.0", "2.52.0", "winget"),
                new HomeProgram("ARP\\Machine\\X64\\Shop D", "Shop Desk 3", "3.1", "", ""),
                new HomeProgram("Tencent.WeChat", "微信", "3.9.12", "", "winget")), all);
        assertTrue(all.get(0).waits());
        assertFalse(all.get(1).followed());
    }

    @Test
    void readsWhatWingetFinds() {
        assertEquals(List.of(new HomeProgram("Mozilla.Firefox", "Mozilla Firefox", "145.0", "", "winget")), HomeKeeper.WINGET.found("""
                Name            Id              Version Match        Source
                -----------------------------------------------------------
                Mozilla Firefox Mozilla.Firefox 145.0   Tag: firefox winget
                """));
        assertTrue(HomeKeeper.WINGET.found("No package found matching input criteria.").isEmpty());
    }

    @Test
    void readsWhatBrewSays() {
        List<HomeProgram> all = HomeKeeper.BREW.read("""
                nginx 1.29.1 1.29.3
                redis 8.2.1
                @@casks
                rectangle 0.90
                @@waits
                {"formulae":[{"name":"redis","installed_versions":["8.2.1"],"current_version":"8.4.0"}],"casks":[]}
                """);
        assertEquals(List.of(new HomeProgram("nginx", "nginx", "1.29.3", "", "brew"), new HomeProgram("redis", "redis", "8.2.1", "8.4.0", "brew"),
                new HomeProgram("rectangle", "rectangle", "0.90", "", "cask")), all);
        assertEquals(3, HomeKeeper.BREW.read("a 1\nb 2\n@@casks\nc 3\n@@waits\nError: no network\n").size());
        assertEquals(List.of("wget", "wget2"), HomeKeeper.BREW.found("==> Formulae\nwget   wget2\n").stream().map(HomeProgram::id).toList());
    }

    @Test
    void givesANameOnlyAsAName() {
        HomeProgram odd = new HomeProgram("a'; calc", "a", "1", "", "winget");
        assertTrue(HomeKeeper.WINGET.install(odd).contains("--id 'a'\\''; calc'"), HomeKeeper.WINGET.install(odd));
        assertTrue(HomeKeeper.BREW.remove(odd).endsWith("'a'\\''; calc'"));
        assertTrue(HomeKeeper.WINGET.upgrade(null).contains("--all"));
    }
}
