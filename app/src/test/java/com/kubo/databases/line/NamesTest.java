package com.kubo.databases.line;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.kubo.connection.ssh.Pipe;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** A directory of names that answers as a real one does, names cut short by a pointer included. */
class NamesTest {

    private static void name(ByteArrayOutputStream out, String name) {
        for (String part : name.split("\\.")) {
            out.write(part.length());
            out.writeBytes(part.getBytes(StandardCharsets.UTF_8));
        }
        out.write(0);
    }

    private static void two(ByteArrayOutputStream out, int... figures) {
        for (int one : figures) {
            out.write(one >> 8);
            out.write(one);
        }
    }

    private static byte[] answer(String asked, int kind, String... seats) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        two(out, 0x4b75, 0x8180, 1, kind == 33 ? seats.length : 1, 0, 0);
        name(out, asked);
        two(out, kind, 1);
        for (String seat : kind == 33 ? seats : new String[] {"authSource=admin&replicaSet=rs0"}) {
            two(out, 0xc00c, kind, 1, 0, 60);
            ByteArrayOutputStream its = new ByteArrayOutputStream();
            if (kind == 33) {
                two(its, 0, 0, 27017);
                name(its, seat);
            } else {
                its.write(seat.length());
                its.writeBytes(seat.getBytes(StandardCharsets.UTF_8));
            }
            two(out, its.size());
            out.writeBytes(its.toByteArray());
        }
        ByteArrayOutputStream whole = new ByteArrayOutputStream();
        two(whole, out.size());
        whole.writeBytes(out.toByteArray());
        return whole.toByteArray();
    }

    private static Road directory(String... seats) {
        return () -> new Pipe() {
            private final ByteArrayOutputStream asked = new ByteArrayOutputStream();
            private InputStream said;

            @Override
            public InputStream in() {
                if (said == null) {
                    byte[] raw = asked.toByteArray();
                    int kind = raw[raw.length - 3];
                    said = new ByteArrayInputStream(kind == 33 ? answer("_mongodb._tcp.shop.db.example.net", 33, seats)
                            : answer("shop.db.example.net", 16));
                }
                return said;
            }

            @Override
            public OutputStream out() {
                return asked;
            }

            @Override
            public boolean open() {
                return true;
            }

            @Override
            public void close() {
            }
        };
    }

    @Test
    void theServersBehindAName() throws IOException {
        Names.Set its = Names.of(directory("shop-1.db.example.net", "shop-0.db.example.net"), "shop.db.example.net");
        assertEquals("shop-0.db.example.net:27017 shop-1.db.example.net:27017", String.join(" ", its.seats().stream().map(one -> one.host() + ":"
                + one.port()).toList()));
        assertEquals("authSource=admin&replicaSet=rs0", its.words());
    }

    /** A directory that lies does not get the password. */
    @Test
    void aServerOfAnotherHouseIsNotTaken() {
        assertThrows(IOException.class, () -> Names.of(directory("shop-0.elsewhere.example"), "shop.db.example.net"));
    }
}
