package com.kubo.model.wiring;

import java.util.List;
import java.util.Map;

/**
 * A network of Docker, or one somebody is drawing.
 *
 * @param name   what it is called, which no other one is
 * @param closed nobody on it reaches the outside, and nobody outside reaches them through it
 * @param range  the addresses it gives, empty when Docker does not say
 * @param gate   the address the server has on it
 * @param made   how Docker made the one that is there, null for a new one
 */
public record Net(String name, boolean closed, String range, String gate, Made made) {

    /**
     * What one that is there is made of, whole, so that it can be made again.
     *
     * @param ranges  the first one is what {@link Net#range} says
     * @param bridge  the interface of the server that carries it, empty for a kind that has none
     */
    public record Made(String id, String driver, String scope, boolean six, boolean attachable, String bridge, List<Range> ranges,
                       Map<String, String> options, Map<String, String> labels) {
        public Made {
            ranges = List.copyOf(ranges);
            options = Map.copyOf(options);
            labels = Map.copyOf(labels);
        }
    }

    /** @param spare addresses that are given to nobody, by their name */
    public record Range(String subnet, String gate, String part, Map<String, String> spare) {
        public Range {
            spare = Map.copyOf(spare);
        }
    }

    private static final String PROJECT = "com.docker.compose.project";
    private static final String KEY = "com.docker.compose.network";

    /** The one Docker always has, where whoever asks for nothing goes: no name is known on it. */
    public static final String USUAL = "bridge";

    public boolean fresh() {
        return made == null;
    }

    public boolean usual() {
        return name.equals(USUAL);
    }

    /** Whether this server alone holds it: one of several servers, or of the local network, is only looked at. */
    public boolean ours() {
        return made == null || made.driver().equals("bridge");
    }

    /** The stack whose file makes it, empty for one made by hand. */
    public String stack() {
        return made == null ? "" : made.labels().getOrDefault(PROJECT, "");
    }

    /** What that file calls it. */
    public String key() {
        return made == null ? "" : made.labels().getOrDefault(KEY, "");
    }

    /** Whether its members call one another by their names. */
    public boolean names() {
        return !usual();
    }

    public Net closed(boolean on) {
        return new Net(name, on, range, gate, made);
    }

    public Net called(String another) {
        return new Net(another, closed, range, gate, made);
    }
}
