package com.kubo.kubernetes;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * What files of Kubernetes describe: each object, with what it has to do with the others.
 *
 * @param things in the order of the files
 * @param broken why a file cannot be read, null when all of them can
 */
public record Manifest(List<Thing> things, Broken broken) {

    public static final Manifest EMPTY = new Manifest(List.of(), null);

    /** What an object is for. */
    public enum Role {
        /** It runs containers. */
        WORK,
        /** It leads to those that run. */
        SERVICE,
        /** It lets people in from outside. */
        DOOR,
        CONFIG, SECRET,
        /** Room asked for on a disk. */
        CLAIM,
        /** It changes how many run. */
        SCALER,
        OTHER
    }

    /** @param line counted from 1, 0 when it is not known */
    public record Broken(int file, int line, String why) {
    }

    /**
     * Where an object is written.
     *
     * @param file     which of the files
     * @param document which of the texts of it, parted by three dashes
     * @param line     its first line, counted from 1
     * @param end      its last one
     */
    public record Where(int file, int document, int line, int end) {
    }

    /**
     * One object.
     *
     * @param kind   such as {@code Deployment}
     * @param space  its namespace, empty for the usual one
     * @param raw    all that is written of it
     */
    public record Thing(Role role, String kind, String api, String name, String space, Map<String, Object> raw, Where where, Work work,
            Service service,
                        Door door) {

        /** Whether two of them can call each other by name. */
        public boolean near(Thing other) {
            return space.isEmpty() || other.space.isEmpty() || space.equals(other.space);
        }
    }

    /**
     * Something that runs.
     *
     * @param copies   how many of it there are, -1 for one on each machine, 0 when it is stopped
     * @param labels   what others know its pods by
     * @param chosen   the labels it knows its own pods by
     * @param schedule when it runs, empty for all the time
     */
    public record Work(int copies, Map<String, String> labels, Map<String, String> chosen, List<Container> containers, List<Take> takes,
            String schedule) {
        public Work {
            labels = Map.copyOf(labels);
            chosen = Map.copyOf(chosen);
            containers = List.copyOf(containers);
            takes = List.copyOf(takes);
        }
    }

    /**
     * @param index  its place in the list it is written in
     * @param first  whether it runs before the others and ends
     * @param memory the most it may take in bytes, 0 for no limit
     * @param cores  the same in cores
     * @param asked  the memory kept for it, 0 when none is
     * @param ready  how anybody knows it can be called, empty when nobody does
     * @param alive  how anybody knows it has to be started again, empty when nobody does
     */
    public record Container(int index, boolean first, String name, String image, List<Port> ports, long memory, double cores, long asked,
            double askedCores,
                            String ready, String alive, List<Variable> variables, List<Mount> mounts, boolean everyRight) {
        public Container {
            ports = List.copyOf(ports);
            variables = List.copyOf(variables);
            mounts = List.copyOf(mounts);
        }
    }

    public record Port(String name, int number, String protocol) {
    }

    /** @param value null when it is taken from another object, which {@code from} says */
    public record Variable(String name, String value, String from) {
    }

    /** @param at the folder the container finds it in */
    public record Mount(String volume, String at, boolean readOnly) {
    }

    /**
     * What something that runs takes from another object.
     *
     * @param role     CONFIG, SECRET or CLAIM; OTHER for a folder of the machine
     * @param key      the one of its values that is asked for, empty for all of it
     * @param optional whether it starts without it too
     */
    public record Take(Role role, String name, String key, String at, boolean optional) {
    }

    /** @param type such as {@code ClusterIP}; @param chosen the labels of those it leads to, empty when it names none */
    public record Service(String type, Map<String, String> chosen, List<Way> ways, boolean headless) {
        public Service {
            chosen = Map.copyOf(chosen);
            ways = List.copyOf(ways);
        }

        /** Whether it is reached from outside of the cluster. */
        public boolean open() {
            return type.equals("NodePort") || type.equals("LoadBalancer");
        }
    }

    /**
     * A port of a service.
     *
     * @param target the port of the container it leads to: a number, or the name of one
     * @param node   the port of every machine that leads to it, 0 for none
     */
    public record Way(int index, String name, int port, String target, int node) {
    }

    /** @param secrets the certificates it shows, by the name of the secret that holds them */
    public record Door(List<Rule> rules, List<String> secrets) {
        public Door {
            rules = List.copyOf(rules);
            secrets = List.copyOf(secrets);
        }
    }

    /**
     * What a door does with an address.
     *
     * @param host    empty for any
     * @param service the name of the service it leads to
     * @param port    a number, or the name of one
     * @param at      where it is written: the place of the rule and of its path, -1 for what is left of the others
     */
    public record Rule(String host, String path, String service, String port, int[] at) {
    }

    /** What leads from one to the other. @param what the port, the key or the folder it goes by */
    public record Tie(Thing from, Thing to, String what) {
    }

    public Manifest {
        things = List.copyOf(things);
    }

    public List<Thing> of(Role role) {
        return things.stream().filter(one -> one.role() == role).toList();
    }

    /** The one of a kind and a name that another one means, or null. */
    public Thing named(Role role, String name, Thing by) {
        return things.stream().filter(one -> one.role() == role && one.name().equals(name) && one.near(by)).findFirst().orElse(null);
    }

    /** Those a service leads to. */
    public List<Thing> behind(Thing service) {
        Map<String, String> chosen = service.service() == null ? Map.of() : service.service().chosen();
        return chosen.isEmpty() ? List.of() : of(Role.WORK).stream().filter(one -> one.near(service) && fits(chosen, one.work().labels())).toList();
    }

    /** The services that lead to something that runs. */
    public List<Thing> before(Thing work) {
        return of(Role.SERVICE).stream().filter(one -> behind(one).contains(work)).toList();
    }

    static boolean fits(Map<String, String> chosen, Map<String, String> labels) {
        return chosen.entrySet().stream().allMatch(one -> one.getValue().equals(labels.get(one.getKey())));
    }

    /** The services that something that runs names in its variables: whom it calls. */
    public List<Thing> calls(Thing work) {
        Set<Thing> all = new java.util.LinkedHashSet<>();
        for (Container one : work.work().containers()) {
            for (Variable variable : one.variables()) {
                if (variable.value() == null) {
                    continue;
                }
                for (Thing service : of(Role.SERVICE)) {
                    String name = java.util.regex.Pattern.quote(service.name());
                    if (service.near(work) && variable.value().matches("(?s)(.*[/@,;\\s])?" + name + "(\\.[a-z0-9.-]+)?(:\\d+.*|/.*)?")
                            && (variable.value().contains(":") || variable.name()
                            .matches("(?i).*(host|url|addr|server|endpoint|upstream|service).*"))) {
                        all.add(service);
                    }
                }
            }
        }
        all.removeIf(one -> behind(one).contains(work));
        return new ArrayList<>(all);
    }
}
