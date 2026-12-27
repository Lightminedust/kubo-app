package com.kubo.files;

import com.kubo.model.files.RemoteEntry;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PeekTest {

    private static RemoteEntry file(String path) {
        return new RemoteEntry(RemoteEntry.folder(path).name(), path, RemoteEntry.Type.FILE, 1, Instant.EPOCH, "", "", "",
                "", RemoteEntry.UNKNOWN, true);
    }

    @Test
    void tellsLinesFromWhatIsNotTextAndFromNoAnswer() {
        assertEquals(new Peek(Peek.Kind.FIRST, List.of("a", "", "b"), ""), Peek.parse("@@first\na\n\nb\n", true));
        assertEquals(Peek.Kind.LAST, Peek.parse("@@last\nx\n", true).kind());
        assertEquals("ELF 64-bit", Peek.parse("@@binary\nELF 64-bit\n", true).what());
        assertEquals(Peek.Kind.CLOSED, Peek.parse("@@closed\n", true).kind());
        assertEquals(Peek.Kind.UNREAD, Peek.parse("", true).kind());
        assertEquals(Peek.Kind.UNREAD, Peek.parse("@@first\na", false).kind());
    }

    @Test
    void aLogIsReadByItsEnd() {
        assertTrue(Peek.byItsEnd(file("/srv/shop/server.log")));
        assertTrue(Peek.byItsEnd(file("/srv/shop/server.log.1")));
        assertTrue(Peek.byItsEnd(file("/var/log/syslog")));
        assertFalse(Peek.byItsEnd(file("/etc/nginx/nginx.conf")));
    }

    @Test
    void aKeyIsNeverShownInPassing() {
        for (String key : List.of("/home/nell/.ssh/id_ed25519", "/etc/ssl/private/shop.key", "/etc/shadow",
                "/etc/ssh/ssh_host_rsa_key", "/srv/cert/privkey.pem")) {
            assertTrue(Peek.isKey(file(key)), key);
        }
        assertFalse(Peek.isKey(file("/home/nell/.ssh/id_ed25519.pub")));
        assertFalse(Peek.isKey(file("/etc/passwd")));
    }

    @Test
    void aPathStaysOneWord() {
        assertTrue(Peek.command("/srv/it's; here", false).startsWith("set -- '/srv/it'\\''s; here' ''\n"));
    }
}
