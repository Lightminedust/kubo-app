package com.kubo.connection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import java.nio.file.Path;

/** An ssh command, pasted where an address is asked for. */
class SshLineTest {

    @Test
    void theAddressIsTakenOutOfACommand() {
        assertEquals(new SshLine("deploy@203.0.113.10", "", ""), SshLine.read("ssh deploy@203.0.113.10"));
        assertEquals(new SshLine("deploy@203.0.113.10:2222", "", ""), SshLine.read("$ ssh -p 2222 deploy@203.0.113.10"));
        assertEquals(new SshLine("root@shop.example", "", ""), SshLine.read("ssh -l root shop.example uptime"));
        assertEquals(new SshLine("deploy@203.0.113.10:2222", "", ""), SshLine.read("ssh://deploy@203.0.113.10:2222/"));
        assertEquals(new SshLine("root@[2001:db8::7]:2200", "", ""), SshLine.read("ssh -p2200 root@2001:db8::7"));
        assertEquals(new SshLine("deploy@files.example:2022", "", ""), SshLine.read("sftp -P 2022 deploy@files.example"));
    }

    @Test
    void soAreItsKeyAndTheServerItGoesThrough() {
        String home = Path.of(System.getProperty("user.home"), ".ssh/shop").toString();
        assertEquals(new SshLine("deploy@10.0.0.12", home, "jump@bastion.example.com"),
                SshLine.read("ssh -i ~/.ssh/shop -J jump@bastion.example.com deploy@10.0.0.12"));
        assertEquals(new SshLine("deploy@10.0.0.12", "", "deploy@front,jump@inner:2200"),
                SshLine.read("ssh -J deploy@front,jump@inner:2200 deploy@10.0.0.12"));
        assertEquals(new SshLine("deploy@10.0.0.12", "", "jump@bastion:2222", "bastion.pem"),
                SshLine.read("ssh -o ProxyCommand=\"ssh -i 'bastion.pem' -W %h:%p -p 2222 jump@bastion\" deploy@10.0.0.12"));
        assertEquals(new SshLine("alex@10.0.0.12:2200", "C:\\my keys\\shop.pem", ""),
                SshLine.read("ssh.exe -tA -i \"C:\\my keys\\shop.pem\" -o Port=2200 -o StrictHostKeyChecking=no alex@10.0.0.12"));
    }

    @Test
    void anAddressAloneIsNoCommand() {
        assertNull(SshLine.read("deploy@203.0.113.10:2222"));
        assertNull(SshLine.read("ssh"));
        assertNull(SshLine.read("ssh -p 22"));
        assertNull(SshLine.read(""));
        assertNull(SshLine.read(null));
        assertNull(SshLine.read("scp file deploy@203.0.113.10:"));
    }
}
