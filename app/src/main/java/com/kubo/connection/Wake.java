package com.kubo.connection;

import com.kubo.connection.ssh.SshConnection;
import com.kubo.connection.ssh.SshTarget;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Wakes a server that sleeps on the same local network as this computer: its network card stays on, and starts the
 * machine when its own address is called out sixteen times in a row.
 *
 * <p>The card is asked for while the server is up, and only one that says it can wake its machine is kept: a rented
 * server, a virtual machine or a card with that turned off never gets a button that would do nothing. The card is not
 * alone to decide: the firmware of the machine can refuse, and says so to nobody. A call that brings nobody is
 * therefore no fault of anything.
 */
public final class Wake {

    /** Why it did not come. */
    public enum Silence {
        /** It was called, and did not answer in time. */
        CALLED,
        /** The call never left this computer. */
        NOT_CALLED
    }

    /**
     * The address this connection came in by, the card under it, and whether that card may wake the machine. Under a
     * bridge or a bond it is the card they are made of.
     */
    static final String CARD = "set -- $SSH_CONNECTION; a=$3; i=$(ip -o -4 addr show 2>/dev/null | "
            + "while read -r n i f x rest; do [ \"${x%%/*}\" = \"$a\" ] && echo \"$i\"; done | head -n 1); "
            + "[ -n \"$i\" ] || exit 0; d=/sys/class/net/$i; "
            + "[ -e $d/device/power/wakeup ] || for l in $d/lower_*; do "
            + "[ -e \"$l/device/power/wakeup\" ] && { d=$l; break; }; done; "
            + "echo \"$(cat $d/address 2>/dev/null) $a $(cat $d/device/power/wakeup 2>/dev/null)\"";

    private static final Pattern SAID = Pattern.compile(
            "((?:[0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}) (\\d+(?:\\.\\d+){3}) enabled");
    private static final Duration PATIENCE = Duration.ofMinutes(3);
    private static final Duration FRESH = Duration.ofSeconds(30);

    /** One network this computer is on. */
    record Net(InetAddress own, int prefix, InetAddress everyone) {

        boolean holds(byte[] address) {
            byte[] mine = own.getAddress();
            if (mine.length != address.length) {
                return false;
            }
            for (int bit = 0; bit < prefix; bit++) {
                int mask = 0x80 >> (bit % 8);
                if ((mine[bit / 8] & mask) != (address[bit / 8] & mask)) {
                    return false;
                }
            }
            return true;
        }
    }

    private static List<Net> nets = List.of();
    private static long netsRead;

    private Wake() {
    }

    // While it is up

    /** Asks an open server for its card and keeps it, beside everything else: nothing waits for it. */
    public static void learn(SshConnection open, SshTarget target, SessionStore store) {
        Thread thread = new Thread(() -> {
            try {
                store.wakes(target.host(), target.port(), read(open.exec(CARD).output()));
            } catch (IOException | RuntimeException notSaid) {
                // What was known of it stays.
            }
        }, "kubo-wake-card");
        thread.setDaemon(true);
        thread.start();
    }

    /** "b8:27:eb:01:02:03 192.168.1.20", or empty when it cannot be woken. */
    static String read(String answer) {
        Matcher said = SAID.matcher(answer == null ? "" : answer.strip());
        return said.matches() ? said.group(1).toLowerCase(java.util.Locale.ROOT) + " " + said.group(2) : "";
    }

    // Once it is not

    /** True when this server can be woken, and this computer is on its network now. */
    public static boolean possible(SavedSession session) {
        return session != null && !session.card().isEmpty() && session.jump().isEmpty()
                && !nets(session.card()).isEmpty();
    }

    /**
     * Calls the server, then waits for it to answer, three minutes at most, on a thread of its own.
     *
     * @param wanted false once nobody waits for it any more
     * @param up     told on that thread when its port answers
     * @param silent told on that thread, once, when it did not come, whatever went wrong
     */
    public static void up(SavedSession session, BooleanSupplier wanted, Runnable up, Consumer<Silence> silent) {
        up(session, wanted, up, silent, PATIENCE);
    }

    static void up(SavedSession session, BooleanSupplier wanted, Runnable up, Consumer<Silence> silent,
                   Duration patience) {
        Thread thread = new Thread(() -> {
            long end = System.nanoTime() + patience.toNanos();
            boolean called = false;
            try {
                for (int turn = 0; System.nanoTime() < end; turn++) {
                    if (!wanted.getAsBoolean()) {
                        return;
                    }
                    if (turn % 5 == 0) {
                        // Called again now and then: a call can be lost, and one more changes nothing.
                        called |= call(session.card());
                        if (!called) {
                            break;
                        }
                    }
                    if (answers(session.host(), session.port())) {
                        if (wanted.getAsBoolean()) {
                            up.run();
                        }
                        return;
                    }
                    Thread.sleep(1500);
                }
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
                return;
            } catch (RuntimeException unreadable) {
                // A card that cannot be read is one that was not called: told below, or it would be awaited forever.
            }
            if (wanted.getAsBoolean()) {
                silent.accept(called ? Silence.CALLED : Silence.NOT_CALLED);
            }
        }, "kubo-wake");
        thread.setDaemon(true);
        thread.start();
    }

    private static boolean answers(String host, int port) {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 1500);
            return true;
        } catch (IOException notYet) {
            return false;
        }
    }

    /**
     * Calls it on every network it may be on: a computer can be on the same one by cable and by Wi-Fi, and only one
     * of them may let the call through.
     *
     * @return false when no network took the call
     */
    static boolean call(String card) {
        byte[] packet = packet(card.substring(0, 17));
        boolean left = false;
        for (Net net : nets(card)) {
            try (DatagramSocket socket = new DatagramSocket(new InetSocketAddress(net.own(), 0))) {
                socket.setBroadcast(true);
                socket.send(new DatagramPacket(packet, packet.length, net.everyone(), 9));
                left = true;
            } catch (IOException refused) {
                // This network does not take it; another one may.
            }
        }
        return left;
    }

    /** Six bytes of ones, then the card's address sixteen times. */
    static byte[] packet(String mac) {
        byte[] packet = new byte[6 + 16 * 6];
        java.util.Arrays.fill(packet, 0, 6, (byte) 0xff);
        String[] parts = mac.split(":");
        for (int i = 6; i < packet.length; i++) {
            packet[i] = (byte) Integer.parseInt(parts[(i - 6) % 6], 16);
        }
        return packet;
    }

    private static List<Net> nets(String card) {
        byte[] address = bytes(card.substring(card.indexOf(' ') + 1));
        return address == null ? List.of() : nets().stream().filter(one -> one.holds(address)).toList();
    }

    /** The four numbers of an address, never looked up as a name. */
    static byte[] bytes(String address) {
        String[] parts = address.split("\\.");
        if (parts.length != 4) {
            return null;
        }
        byte[] bytes = new byte[4];
        for (int i = 0; i < 4; i++) {
            if (!parts[i].matches("\\d{1,3}") || Integer.parseInt(parts[i]) > 255) {
                return null;
            }
            bytes[i] = (byte) Integer.parseInt(parts[i]);
        }
        return bytes;
    }

    /** The networks of this computer, looked at again every half a minute at most: a laptop moves. */
    private static synchronized List<Net> nets() {
        if (netsRead != 0 && System.nanoTime() - netsRead < FRESH.toNanos()) {
            return nets;
        }
        List<Net> all = new ArrayList<>();
        try {
            for (Enumeration<NetworkInterface> cards = NetworkInterface.getNetworkInterfaces();
                    cards != null && cards.hasMoreElements(); ) {
                for (InterfaceAddress one : cards.nextElement().getInterfaceAddresses()) {
                    if (one != null && one.getAddress() instanceof Inet4Address && one.getBroadcast() != null
                            && !one.getAddress().isLoopbackAddress() && one.getNetworkPrefixLength() > 0) {
                        all.add(new Net(one.getAddress(), one.getNetworkPrefixLength(), one.getBroadcast()));
                    }
                }
            }
        } catch (IOException unknown) {
            // On no network, as far as is known.
        }
        nets = List.copyOf(all);
        netsRead = System.nanoTime();
        return nets;
    }
}
