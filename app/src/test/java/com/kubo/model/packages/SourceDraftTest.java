package com.kubo.model.packages;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** What the page of a program says to type, read back into the source it adds. */
class SourceDraftTest {

    private static SourceDraft read(String text) {
        return SourceDraft.read(text, "noble", "ubuntu", "amd64");
    }

    @Test
    void dockerAsItsPageHasIt() {
        SourceDraft docker = read("""
                # Add Docker's official GPG key:
                sudo apt-get update
                sudo apt-get install ca-certificates curl
                sudo install -m 0755 -d /etc/apt/keyrings
                sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
                sudo chmod a+r /etc/apt/keyrings/docker.asc

                # Add the repository to Apt sources:
                echo \\
                  "deb [arch=$(dpkg --print-architecture) signed-by=/etc/apt/keyrings/docker.asc] https://download.docker.com/linux/ubuntu \\
                  $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}") stable" | \\
                  sudo tee /etc/apt/sources.list.d/docker.list > /dev/null
                sudo apt-get update
                """);
        assertEquals(new SourceDraft("docker", "https://download.docker.com/linux/ubuntu", "noble", "stable", "amd64",
                "https://download.docker.com/linux/ubuntu/gpg"), docker);
    }

    @Test
    void theNewerFormAsWell() {
        SourceDraft docker = read("""
                sudo tee /etc/apt/sources.list.d/docker.sources <<EOF
                Types: deb
                URIs: https://download.docker.com/linux/ubuntu
                Suites: $(. /etc/os-release && echo "${UBUNTU_CODENAME:-$VERSION_CODENAME}")
                Components: stable
                Architectures: $(dpkg --print-architecture)
                Signed-By: /etc/apt/keyrings/docker.asc
                EOF
                """);
        assertEquals(new SourceDraft("docker", "https://download.docker.com/linux/ubuntu", "noble", "stable", "amd64", ""), docker);
    }

    @Test
    void postgresAndItsNameOfASuite() {
        SourceDraft pgdg = read("""
                sudo curl -o /usr/share/postgresql-common/pgdg/apt.postgresql.org.asc --fail https://www.postgresql.org/media/keys/ACCC4CF8.asc
                sudo sh -c 'echo "deb [signed-by=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc] https://apt.postgresql.org/pub/repos/apt $(lsb_release -cs)-pgdg main" > /etc/apt/sources.list.d/pgdg.list'
                """);
        assertEquals("pgdg", pgdg.name());
        assertEquals("https://apt.postgresql.org/pub/repos/apt", pgdg.uri());
        assertEquals("noble-pgdg", pgdg.suite());
        assertEquals("main", pgdg.components());
        assertEquals("https://www.postgresql.org/media/keys/ACCC4CF8.asc", pgdg.key());
    }

    @Test
    void aFileThatHoldsTheLineIsNoAddress() {
        SourceDraft tailscale = read("""
                curl -fsSL https://pkgs.tailscale.com/stable/ubuntu/noble.noarmor.gpg | sudo tee /usr/share/keyrings/tailscale-archive-keyring.gpg >/dev/null
                curl -fsSL https://pkgs.tailscale.com/stable/ubuntu/noble.tailscale-keyring.list | sudo tee /etc/apt/sources.list.d/tailscale.list
                """);
        assertEquals("https://pkgs.tailscale.com/stable/ubuntu/noble.noarmor.gpg", tailscale.key());
        assertEquals("", tailscale.uri(), "nothing says where the packages are: that is left to be written");
        assertFalse(tailscale.isEmpty());
    }

    @Test
    void onlyALine() {
        SourceDraft grafana = read("deb [signed-by=/etc/apt/keyrings/grafana.gpg] https://apt.grafana.com stable main");
        assertEquals(new SourceDraft("grafana", "https://apt.grafana.com", "stable", "main", "", ""), grafana);
        assertEquals("./", read("deb http://apt.shop.example.com/packages ./").suite());
        assertEquals("", read("deb http://apt.shop.example.com/packages ./").components());
    }

    @Test
    void onlyAnAddress() {
        SourceDraft shop = read("https://apt.shop.example.com/debian.");
        assertEquals("https://apt.shop.example.com/debian", shop.uri());
        assertEquals("example", shop.name());
        assertEquals("", shop.suite());
    }

    @Test
    void oneOfLaunchpad() {
        SourceDraft git = read("sudo add-apt-repository ppa:git-core/ppa\nsudo apt update");
        assertTrue(git.ppa());
        assertEquals("ppa:git-core/ppa", git.uri());
        assertEquals("git-core-ppa", git.name());
        assertEquals("noble", git.suite());
    }

    @Test
    void whatSaysNothingOfASource() {
        assertTrue(read("").isEmpty());
        assertTrue(read("sudo apt install nginx").isEmpty());
        assertEquals(SourceDraft.EMPTY, read("deb is a word"));
    }

    @Test
    void theNamePeopleGiveThePlace() {
        assertEquals("docker", SourceDraft.named("https://download.docker.com/linux/ubuntu"));
        assertEquals("postgresql", SourceDraft.named("https://apt.postgresql.org/pub/repos/apt"));
        assertEquals("localhost", SourceDraft.named("http://localhost:8080/x"));
        assertEquals("shop", SourceDraft.named("https://nell@shop.example/x"));
    }
}
