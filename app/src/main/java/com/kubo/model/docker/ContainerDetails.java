package com.kubo.model.docker;

import java.util.List;

/**
 * The fuller picture of one container, read on demand with {@code docker inspect}.
 *
 * @param command       the entrypoint and command it runs
 * @param restartPolicy how Docker restarts it ("no", "always", "unless-stopped"…)
 * @param created       when it was created, as Docker prints it
 * @param env           its environment variables, secrets flagged for masking
 * @param inside        how it has been doing and what it is allowed
 */
public record ContainerDetails(String id, String name, String image, ContainerState state, String command,
                               String restartPolicy, String created, List<PortMapping> ports, List<Mount> mounts,
                               List<EnvVar> env, ContainerInside inside) {

    public ContainerDetails(String id, String name, String image, ContainerState state, String command,
                            String restartPolicy, String created, List<PortMapping> ports, List<Mount> mounts,
                            List<EnvVar> env) {
        this(id, name, image, state, command, restartPolicy, created, ports, mounts, env, ContainerInside.UNKNOWN);
    }

    public ContainerDetails {
        ports = List.copyOf(ports == null ? List.of() : ports);
        mounts = List.copyOf(mounts == null ? List.of() : mounts);
        env = List.copyOf(env == null ? List.of() : env);
        inside = inside == null ? ContainerInside.UNKNOWN : inside;
    }

    /** True when Docker starts it again by itself after the server did. */
    public boolean comesBack() {
        return restartPolicy.equals("always") || restartPolicy.equals("unless-stopped");
    }

    /** True when it holds Docker's own socket: whoever is inside commands every container, and so the server. */
    public boolean holdsDocker() {
        return mounts.stream().anyMatch(mount -> mount.source().endsWith("/docker.sock"));
    }

    public int envCount() {
        return env.size();
    }
}
