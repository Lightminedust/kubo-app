package com.kubo.here.system;

import com.kubo.here.Here;
import com.kubo.here.sh.Bytes;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** The numbers a Linux gives to accounts. The systems that have other ways give them once here. */
public final class Ids {

    private static final Map<String, Integer> KNOWN = new ConcurrentHashMap<>(Map.of("root", 0));
    private static volatile int mine = 1000;

    private Ids() {
    }

    /** The number of the account Kubo runs as. */
    public static int mine() {
        return mine;
    }

    public static void mine(int number) {
        mine = number;
        KNOWN.put(Bytes.in(Here.account()), number);
    }

    public static void add(String name, int number) {
        KNOWN.put(name, number);
    }

    /** The number of an account; the one of nobody when it is not known. */
    public static int of(String name) {
        return KNOWN.getOrDefault(name, 65534);
    }
}
