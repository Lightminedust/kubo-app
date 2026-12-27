package com.kubo.connection;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The SSH servers of the network this computer is plugged in, looked for when somebody asks: each address is knocked at once, on the port
 * SSH answers on, and what answers says its name first. Nobody signs in anywhere.
 */
public final class Around {

    /**
     * @param host its address
     * @param name what this network calls it, or empty
     */
    public record Seen(String host, String name, Knock knock) {
    }

    static final int PORT = 22;
    private static final int PATIENCE = 900;
    private static final int HANDS = 64;
    private static final Pattern NET = Pattern.compile("(\\d+)\\.(\\d+)\\.(\\d+)\\.(\\d+)/(\\d+)");

    private Around() {
    }

    /**
     * Knocks at every address of a network and comes back once all have been tried: not for the thread that draws.
     *
     * @param net    its addresses, such as "192.168.1.0/24"
     * @param own    this computer's own address there
     * @param wanted false once nobody waits for it any more
     * @param tried  told how many have been tried, in hundredths
     * @param seen   told of each that answers, from several threads
     */
    public static void look(String net, String own, BooleanSupplier wanted, IntConsumer tried, Consumer<Seen> seen) throws InterruptedException {
        look(places(net, own), PORT, wanted, tried, seen);
    }

    static void look(List<String> places, int port, BooleanSupplier wanted, IntConsumer tried, Consumer<Seen> seen) throws InterruptedException {
        AtomicInteger done = new AtomicInteger();
        ExecutorService hands = Executors.newFixedThreadPool(HANDS, runnable -> {
            Thread thread = new Thread(runnable, "kubo-around");
            thread.setDaemon(true);
            return thread;
        });
        try {
            for (String place : places) {
                hands.execute(() -> {
                    if (!wanted.getAsBoolean()) {
                        return;
                    }
                    Knock knock = Knock.at(place, port, PATIENCE);
                    if (knock.answers()) {
                        seen.accept(new Seen(place, name(place), knock));
                    }
                    tried.accept(done.incrementAndGet() * 100 / places.size());
                });
            }
            hands.shutdown();
            while (!hands.awaitTermination(200, TimeUnit.MILLISECONDS)) {
                if (!wanted.getAsBoolean()) {
                    return;
                }
            }
        } finally {
            hands.shutdownNow();
        }
    }

    /** Every address of a network but this computer's own; of one larger than a house's, those next to it. */
    static List<String> places(String net, String own) {
        Matcher said = NET.matcher(net);
        if (!said.matches()) {
            return List.of();
        }
        int prefix = Integer.parseInt(said.group(5));
        if (prefix > 30) {
            return List.of();
        }
        long first = number(net.substring(0, net.indexOf('/')));
        if (prefix < 22) {
            prefix = 24;
            first = number(own) & 0xffffff00L;
        }
        long many = 1L << (32 - prefix);
        List<String> all = new ArrayList<>();
        // The first one names the network, and the last one is everybody.
        for (long one = first + 1; one < first + many - 1; one++) {
            String place = (one >> 24 & 255) + "." + (one >> 16 & 255) + "." + (one >> 8 & 255) + "." + (one & 255);
            if (!place.equals(own)) {
                all.add(place);
            }
        }
        return all;
    }

    private static long number(String address) {
        long its = 0;
        for (String part : address.split("\\.")) {
            its = its << 8 | Integer.parseInt(part);
        }
        return its;
    }

    /** What the network calls it, without the end every machine of a house shares. */
    private static String name(String place) {
        try {
            String name = InetAddress.getByName(place).getHostName();
            return name.equals(place) ? "" : name.replaceFirst("\\..*$", "");
        } catch (UnknownHostException | SecurityException unnamed) {
            return "";
        }
    }
}
