package com.kubo.databases.line;

import static com.kubo.i18n.Words.t;

import com.kubo.connection.ssh.Pipe;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Hashtable;
import java.util.List;
import java.util.concurrent.TimeUnit;
import javax.naming.NamingEnumeration;
import javax.naming.NamingException;
import javax.naming.directory.Attribute;
import javax.naming.directory.InitialDirContext;

/**
 * What a name stands for when it is not the name of one machine: an address in {@code mongodb+srv} names a whole set of servers, which
 * only the directory of names tells. The resolver of the server is asked, on its own port, through the line that is there already.
 */
public final class Names {

    /** A server of the set. */
    public record Seat(String host, int port) {
    }

    /** @param words what else is written there about it, such as where people sign in */
    public record Set(List<Seat> seats, String words) {
    }

    private static final int SRV = 33;
    private static final int TXT = 16;
    private static final int PATIENCE = 6;

    private Names() {
    }

    /** @param resolver the way to whoever knows the names, on its port 53 */
    public static Set of(Road resolver, String host) throws IOException {
        List<byte[]> seats = ask(resolver, "_mongodb._tcp." + host, SRV);
        List<Seat> all = new ArrayList<>();
        for (byte[] one : seats) {
            all.add(new Seat(name(one, answer(one), 6), ByteBuffer.wrap(one).getShort(answer(one) + 4) & 0xffff));
        }
        StringBuilder words = new StringBuilder();
        for (byte[] one : ask(resolver, host, TXT)) {
            int from = answer(one);
            int end = from + (ByteBuffer.wrap(one).getShort(from - 2) & 0xffff);
            for (int at = from; at < end; at += 1 + (one[at] & 0xff)) {
                words.append(new String(one, at + 1, one[at] & 0xff, StandardCharsets.UTF_8));
            }
        }
        return checked(host, all, words.toString());
    }

    /** The same, asked from this computer. */
    public static Set here(String host) throws IOException {
        Hashtable<String, String> how = new Hashtable<>();
        how.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
        how.put("com.sun.jndi.dns.timeout.initial", "2000");
        how.put("com.sun.jndi.dns.timeout.retries", "2");
        try {
            InitialDirContext names = new InitialDirContext(how);
            try {
                List<Seat> all = new ArrayList<>();
                Attribute seats = names.getAttributes("_mongodb._tcp." + host, new String[] {"SRV"}).get("SRV");
                NamingEnumeration<?> each = seats == null ? null : seats.getAll();
                while (each != null && each.hasMore()) {
                    String[] parts = String.valueOf(each.next()).split("\\s+");
                    all.add(new Seat(parts[3].replaceAll("\\.$", ""), Integer.parseInt(parts[2])));
                }
                String words = "";
                try {
                    Attribute told = names.getAttributes(host, new String[] {"TXT"}).get("TXT");
                    words = told == null ? "" : String.valueOf(told.get()).replace("\"", "");
                } catch (NamingException nothing) {
                    // It may say nothing more.
                }
                return checked(host, all, words);
            } finally {
                names.close();
            }
        } catch (NamingException | RuntimeException unknown) {
            throw new IOException(t("no server is behind the name {0}", host), unknown);
        }
    }

    /** Those it names have to be of the same house: a directory that lies would send a password elsewhere. */
    private static Set checked(String host, List<Seat> all, String words) throws IOException {
        String house = host.substring(host.indexOf('.'));
        List<Seat> its = all.stream().filter(one -> one.host().toLowerCase(java.util.Locale.ROOT).endsWith(house.toLowerCase(java.util.Locale.ROOT)))
                .sorted(Comparator.comparing(Seat::host)).toList();
        if (its.isEmpty()) {
            throw new IOException(t("no server is behind the name {0}", host));
        }
        return new Set(its, words);
    }

    // The language of the directory

    /** Each answer as the whole message, cut to begin... where {@link #answer} says. */
    private static List<byte[]> ask(Road resolver, String name, int kind) throws IOException {
        ByteArrayOutputStream asked = new ByteArrayOutputStream();
        asked.writeBytes(new byte[] {0x4b, 0x75, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0});
        for (String part : name.split("\\.")) {
            byte[] raw = part.getBytes(StandardCharsets.UTF_8);
            if (raw.length == 0 || raw.length > 63) {
                throw new IOException(t("no server is behind the name {0}", name));
            }
            asked.write(raw.length);
            asked.writeBytes(raw);
        }
        asked.writeBytes(new byte[] {0, 0, (byte) kind, 0, 1});
        byte[] said;
        Pipe pipe = resolver.open();
        var late = java.util.concurrent.CompletableFuture.delayedExecutor(PATIENCE, TimeUnit.SECONDS);
        java.util.concurrent.CompletableFuture<Void> end = java.util.concurrent.CompletableFuture.runAsync(pipe::close, late);
        try {
            pipe.out().write(asked.size() >> 8);
            pipe.out().write(asked.size());
            pipe.out().write(asked.toByteArray());
            pipe.out().flush();
            byte[] size = pipe.in().readNBytes(2);
            said = size.length < 2 ? size : pipe.in().readNBytes((size[0] & 0xff) << 8 | size[1] & 0xff);
        } finally {
            end.cancel(false);
            pipe.close();
        }
        if (said.length < 12) {
            throw new IOException(t("the names of the server do not answer"));
        }
        return answers(said, kind);
    }

    /** Where what it says begins, kept in the last two bytes of each. */
    private static int answer(byte[] one) {
        return ByteBuffer.wrap(one).getShort(one.length - 2) & 0xffff;
    }

    static List<byte[]> answers(byte[] said, int kind) throws IOException {
        List<byte[]> all = new ArrayList<>();
        try {
            ByteBuffer its = ByteBuffer.wrap(said);
            int questions = its.getShort(4);
            int many = its.getShort(6) & 0xffff;
            int at = 12;
            for (int i = 0; i < questions; i++) {
                at = after(said, at) + 4;
            }
            for (int i = 0; i < many; i++) {
                at = after(said, at);
                int its1 = its.getShort(at) & 0xffff;
                int size = its.getShort(at + 8) & 0xffff;
                if (its1 == kind) {
                    byte[] one = java.util.Arrays.copyOf(said, said.length + 2);
                    ByteBuffer.wrap(one).putShort(said.length, (short) (at + 10));
                    all.add(one);
                }
                at += 10 + size;
            }
        } catch (RuntimeException broken) {
            throw new IOException(t("the names of the server do not answer"), broken);
        }
        return all;
    }

    private static int after(byte[] said, int at) {
        int its = at;
        while ((said[its] & 0xff) != 0) {
            if ((said[its] & 0xc0) == 0xc0) {
                return its + 2;
            }
            its += 1 + (said[its] & 0xff);
        }
        return its + 1;
    }

    /** @param skip what stands before the name: how much it counts, and its port */
    private static String name(byte[] said, int from, int skip) {
        StringBuilder all = new StringBuilder();
        int at = from + skip;
        for (int steps = 0; steps < 128 && (said[at] & 0xff) != 0; steps++) {
            if ((said[at] & 0xc0) == 0xc0) {
                at = (said[at] & 0x3f) << 8 | said[at + 1] & 0xff;
                continue;
            }
            all.append(all.isEmpty() ? "" : ".").append(new String(said, at + 1, said[at] & 0xff, StandardCharsets.UTF_8));
            at += 1 + (said[at] & 0xff);
        }
        return all.toString();
    }
}
