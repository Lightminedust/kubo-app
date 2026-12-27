package com.kubo.model.docker;

import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What a Compose file says, read from its text alone: nothing here was asked of Docker.
 *
 * @param name     the name it gives its stack, empty when its folder gives it
 * @param uses     the variables it takes from elsewhere
 * @param includes the other files it brings in, which are not read here
 * @param broken   why it cannot be read, null when it can
 */
public record ComposeFile(String name, List<Service> services, List<Net> networks, List<Store> volumes, List<Use> uses, List<String> includes,
                          Broken broken) {

    public static final ComposeFile EMPTY = new ComposeFile("", List.of(), List.of(), List.of(), List.of(), List.of(), null);

    /** @param line counted from 1, 0 when it is not known */
    public record Broken(int line, String why) {
    }

    /**
     * Where a service or one thing of it is written.
     *
     * @param file which of the files of the stack, from 0
     * @param line its first line, counted from 1
     * @param end  its last line
     */
    public record Where(int file, int line, int end) {
        public static final Where NOWHERE = new Where(0, 0, 0);
    }

    /**
     * One program of the stack.
     *
     * @param build     the folder its image is built from, empty for one that is downloaded
     * @param container the name its container is given, empty for the usual one
     * @param needs     the services it waits for
     * @param memory    in bytes, 0 for no limit
     * @param cores     0 for no limit
     * @param policy    what Docker does when it ends, "no" when nothing says
     * @param command   what it runs in place of what its image says, empty for that
     * @param mode      the network it takes in place of one of its own: "host", "service:…"; empty for none
     * @param log       what becomes of what it writes, null when nothing says
     * @param check     null when nothing says
     */
    public record Service(String name, String image, String build, String container, List<Port> ports, List<Give> gives, List<String> networks,
                          List<Var> variables, List<String> envFiles, List<Need> needs, Check check, long memory, double cores, String policy,
                          String command, String mode, Log log, boolean privileged, String user, List<String> profiles,
                          Map<String, String> labels, Where where) {
        public Service {
            ports = List.copyOf(ports);
            gives = List.copyOf(gives);
            networks = List.copyOf(networks);
            variables = List.copyOf(variables);
            envFiles = List.copyOf(envFiles);
            needs = List.copyOf(needs);
            profiles = List.copyOf(profiles);
            labels = Map.copyOf(labels);
        }

        /** Its image without its version: "postgres". */
        public String program() {
            return Box.program(image);
        }

        /** Whether it has ports of its own to open: not one on the server's own network, on another one's, or on none. */
        public boolean opens() {
            return !mode.equals("host") && !mode.equals("none") && !mode.startsWith("service:") && !mode.startsWith("container:");
        }

        /** Whether it waits for another one of the stack. */
        public Need need(String wanted) {
            return needs.stream().filter(one -> one.service().equals(wanted)).findFirst().orElse(null);
        }

        public Var variable(String wanted) {
            return variables.stream().filter(one -> one.name().equals(wanted)).findFirst().orElse(null);
        }

        /** What it is given at one place, or null. */
        public Give at(String place) {
            return gives.stream().filter(one -> one.at().equals(place)).findFirst().orElse(null);
        }
    }

    /**
     * @param address who may come in: empty for everybody, 127.0.0.1 for this server only
     * @param port    of the server, 0 when Docker picks one
     * @param raw     as it is written, for one that is not understood
     */
    public record Port(String address, int port, int inside, String protocol, String raw, Where where) {
        public boolean here() {
            return address.startsWith("127.") || address.equals("::1") || address.equals("[::1]") || address.equals("localhost");
        }
    }

    /**
     * A folder of the server or a volume it is given.
     *
     * @param source a folder, the name of a volume, or empty for a volume nobody named
     * @param kind   volume, bind or tmpfs
     */
    public record Give(String source, String at, boolean readOnly, String kind, Where where) {
        public boolean named() {
            return kind.equals("volume") && !source.isEmpty();
        }

        public boolean nameless() {
            return kind.equals("volume") && source.isEmpty();
        }
    }

    /**
     * @param value what it is once the others are put in, null when nothing gives it one
     * @param raw   as it is written, null for one that is only named and comes from where Compose runs
     * @param from  the variables its value takes, empty for one written as it is
     */
    public record Var(String name, String value, String raw, Set<String> from, Where where) {
        public Var {
            from = Set.copyOf(from);
        }

        public boolean written() {
            return raw != null && from.isEmpty();
        }
    }

    /** @param how what it waits for of the other one: started, healthy or done; as Compose says it, empty for the first */
    public record Need(String service, String how) {
    }

    /**
     * What becomes of what a program writes.
     *
     * @param driver json-file, local, journald, none; empty for what Docker does by itself
     * @param most   how big one file may grow, empty for no limit
     * @param files  how many of them are kept
     */
    public record Log(String driver, String most, String files) {
        public boolean off() {
            return driver.equals("none");
        }
    }

    /**
     * How Docker knows that it is well.
     *
     * @param test    the command, as one line; empty when it was asked not to look
     * @param every   such as 30s, empty for what Docker does by itself
     * @param retries 0 for what Docker does by itself
     */
    public record Check(String test, String every, int retries, String start) {
        public boolean off() {
            return test.isEmpty();
        }
    }

    /** @param outside one that another stack or somebody made */
    public record Net(String name, boolean outside, boolean closed, Where where) {
    }

    public record Store(String name, boolean outside, Where where) {
    }

    /**
     * A variable the file takes from its .env or from where Compose runs.
     *
     * @param value    what gives it now, null for nothing
     * @param fallback what the file says to take then, null for nothing
     * @param services who uses it
     */
    public record Use(String name, String value, String fallback, List<String> services, Where where) {
        public Use {
            services = List.copyOf(services);
        }

        public boolean missing() {
            return value == null && fallback == null;
        }
    }

    public ComposeFile {
        services = List.copyOf(services);
        networks = List.copyOf(networks);
        volumes = List.copyOf(volumes);
        uses = List.copyOf(uses);
        includes = List.copyOf(includes);
    }

    public Service service(String wanted) {
        return services.stream().filter(one -> one.name().equals(wanted)).findFirst().orElse(null);
    }

    /** Those that are given a volume. */
    public List<Service> given(String volume) {
        return services.stream().filter(one -> one.gives().stream().anyMatch(give -> give.named() && give.source().equals(volume))).toList();
    }

    /** Those on a network. One that names none is on the usual one of the stack. */
    public List<Service> on(String network) {
        return services.stream().filter(one -> one.networks().contains(network)).toList();
    }
}
