package com.kubo.wiring;

import java.util.Collection;

/** The addresses of IPv4 networks: which one holds which, and which are free. */
public final class Ranges {

    private Ranges() {
    }

    /** An address as a number, -1 when it is not one. */
    static long number(String address) {
        String[] part = address.strip().split("\\.", -1);
        if (part.length != 4) {
            return -1;
        }
        long all = 0;
        for (String one : part) {
            if (!one.matches("\\d{1,3}") || Integer.parseInt(one) > 255) {
                return -1;
            }
            all = all << 8 | Integer.parseInt(one);
        }
        return all;
    }

    static String written(long number) {
        return (number >> 24 & 255) + "." + (number >> 16 & 255) + "." + (number >> 8 & 255) + "." + (number & 255);
    }

    /** How many bits the network of a range has; 32 for one address, -1 for what is neither. */
    static int bits(String range) {
        int slash = range.indexOf('/');
        if (slash < 0) {
            return number(range) < 0 ? -1 : 32;
        }
        String bits = range.substring(slash + 1).strip();
        return bits.matches("\\d{1,2}") && Integer.parseInt(bits) <= 32 && number(range.substring(0, slash)) >= 0 ? Integer.parseInt(bits) : -1;
    }

    private static long start(String range) {
        int slash = range.indexOf('/');
        long at = number(slash < 0 ? range : range.substring(0, slash));
        int bits = bits(range);
        return bits == 0 ? 0 : at & (0xffffffffL << 32 - bits & 0xffffffffL);
    }

    /** Whether something is an IPv4 network, or an address: 10.0.0.0/8, 192.168.1.4. */
    public static boolean ok(String range) {
        return bits(range) >= 0;
    }

    public static boolean overlap(String one, String two) {
        int a = bits(one);
        int b = bits(two);
        if (a < 0 || b < 0) {
            return false;
        }
        int least = Math.min(a, b);
        return least == 0 || start(one) >> 32 - least == start(two) >> 32 - least;
    }

    /** Whether the first one holds the whole of the second. */
    public static boolean holds(String range, String address) {
        return bits(range) >= 0 && bits(address) >= bits(range) && overlap(range, address);
    }

    /** The network an address with its bits is on: 192.168.1.10/24 is on 192.168.1.0/24. */
    public static String of(String address) {
        return bits(address) < 0 ? address : written(start(address)) + "/" + bits(address);
    }

    /** The first network of 254 addresses nobody uses, out of those Kubo gives to the ones it makes. */
    public static String free(Collection<String> taken) {
        for (int i = 0; i < 256 * 16; i++) {
            String range = "10." + (201 + i / 256) + "." + i % 256 + ".0/24";
            if (taken.stream().noneMatch(one -> overlap(one, range))) {
                return range;
            }
        }
        return "";
    }

    /** The first address of a network, which Docker gives to the server. */
    public static String gate(String range) {
        return bits(range) < 0 ? "" : written(start(range) + 1);
    }
}
