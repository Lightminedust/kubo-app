package com.kubo.connection;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SshConfigTest {

    private static final String HOME = Path.of("/home/xana").toString();

    @Test
    void eachHostTakesTheFirstValueFoundAndTheDefaultsAtTheBottom() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                # my servers
                Host shop
                    HostName 203.0.113.10
                    User deploy
                    Port 2222
                    IdentityFile ~/.ssh/shop_ed25519

                Host bastion
                    HostName bastion.example.com
                    User jump

                Host db internal-*
                    HostName 10.0.0.12
                    ProxyJump bastion

                Host old
                    HostName old.example.com
                    ProxyCommand ssh -W %h:%p gate

                Host *
                    User xana
                    IdentityFile ~/.ssh/id_ed25519
                    Port 22
                """, "nell", HOME);
        assertEquals(List.of("shop", "bastion", "db", "old"), hosts.stream().map(SshConfig.Host::alias).toList(),
                "internal-* is a pattern, not a host");
        SshConfig.Host shop = hosts.get(0);
        assertEquals("deploy@203.0.113.10:2222", shop.target().toString().replace(" ", ""));
        assertEquals(Path.of(HOME, ".ssh", "shop_ed25519").toString(), shop.identityFile());
        SshConfig.Host bastion = hosts.get(1);
        assertEquals("jump", bastion.user(), "its own User comes before the one of Host *");
        assertEquals(Path.of(HOME, ".ssh", "id_ed25519").toString(), bastion.identityFile(), "from Host *");
        SshConfig.Host db = hosts.get(2);
        assertEquals("10.0.0.12", db.hostName());
        assertEquals("xana", db.user());
        assertEquals("jump@bastion.example.com", db.jump(), "the alias of the jump is resolved");
        assertTrue(hosts.get(3).note().contains("ProxyCommand"));
    }

    @Test
    void aJumpWrittenOutAndNegatedPatternsAreReadAsSshReadsThem() throws Exception {
        List<SshConfig.Host> hosts = SshConfig.parseForTest("""
                Host web
                    HostName web.internal
                    ProxyJump admin@gate.example.com:2200,second

                Host * !web
                    User other
                """, "nell", HOME);
        SshConfig.Host web = hosts.get(0);
        assertEquals("admin@gate.example.com:2200", web.jump());
        assertEquals("nell", web.user(), "Host * !web does not apply to web; the local name does");
        assertTrue(web.note().contains("first jump"));
        assertTrue(SshConfig.parseForTest("", "nell", HOME).isEmpty());
    }
}
