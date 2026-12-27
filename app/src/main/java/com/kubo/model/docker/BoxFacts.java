package com.kubo.model.docker;

import java.time.Instant;
import java.util.List;

/**
 * What Docker says of one container, read for all of them at once: how it has been doing, what it is allowed, what it keeps and
 * where its log goes. Its variables are only counted: they hold passwords, and are read when somebody opens them.
 *
 * @param pid       the process it runs, 0 when it does not run
 * @param image     the image as it was asked for, such as postgres:16.3
 * @param imageId   the id of the one it was really made from
 * @param version   the version its image says it is, for a tag such as "latest" that says none; empty when it says nothing
 * @param variables how many variables it has
 */
public record BoxFacts(String id, String name, int pid, String image, String imageId, String version, Place place, Life life,
                       Rights rights, List<Plug> plugs, List<Mount> mounts, List<PortMapping> ports, int variables, Log log) {

    /**
     * Where it comes from.
     *
     * @param project the stack, empty for one started by hand
     * @param folder  the folder of its Compose file
     * @param files   its Compose files
     * @param needs   the services its file says it waits for
     * @param job     run once by hand out of a stack, with compose run
     */
    public record Place(String project, String service, String folder, List<String> files, List<String> needs, boolean job) {
        public static final Place HAND = new Place("", "", "", List.of(), List.of(), false);

        public Place {
            files = List.copyOf(files);
            needs = List.copyOf(needs);
        }

        public String file() {
            return files.isEmpty() ? "" : files.get(0);
        }
    }

    /**
     * How it has been doing.
     *
     * @param created    when it was made, null when Docker did not say
     * @param started    when it last started, null when it never did
     * @param finished   when it last ended, null when it never did
     * @param failing    how many checks failed in a row
     * @param healthSaid what the last check that failed printed
     * @param policy     what Docker does when it ends: no, always, unless-stopped, on-failure
     */
    public record Life(Instant created, Instant started, Instant finished, int exitCode, boolean outOfMemory, String error, int restarts,
                       int failing, String healthSaid, String policy) {

        /** Whether it is there again once the server has started. */
        public boolean comesBack() {
            return policy.equals("always") || policy.equals("unless-stopped");
        }
    }

    /**
     * What it may take, and the walls it does not have.
     *
     * @param memory in bytes, 0 for no limit
     * @param cores  0 for no limit
     * @param mode   "host" when it has no network of its own, "container:…" when it shares that of another
     */
    public record Rights(long memory, double cores, boolean privileged, String mode, String user) {
        public boolean onHostNetwork() {
            return mode.equals("host");
        }
    }

    /**
     * A network it is on.
     *
     * @param address its address there, empty while it is stopped
     * @param six     the same in IPv6, empty for most
     * @param gateway the address the server has on it
     */
    public record Plug(String network, String address, String six, String gateway) {
    }

    /**
     * Where its log goes.
     *
     * @param driver what keeps it: json-file, local, journald, none
     * @param most   how big a file of it may grow, empty when nothing says
     * @param files  how many are kept, empty when nothing says
     * @param path   the file, empty when there is none of its own
     */
    public record Log(String driver, String most, String files, String path) {
        /** Whether nothing stops it from filling the disk. */
        public boolean endless() {
            return driver.equals("json-file") && (most.isEmpty() || most.equals("-1"));
        }
    }

    public BoxFacts {
        plugs = List.copyOf(plugs);
        mounts = List.copyOf(mounts);
        ports = List.copyOf(ports);
    }

    /** It can tell Docker what to do, which is all that root can. */
    public boolean commandsDocker() {
        return mounts.stream().anyMatch(mount -> mount.source().endsWith("/docker.sock"));
    }
}
