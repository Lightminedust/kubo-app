package com.kubo.model.users;

import java.util.List;

/**
 * The processes of one account, sampled twice a second apart so each one's share of a core is what it uses now,
 * not its average since it started.
 *
 * @param processes the processes, the busiest first
 * @param read      false when nothing came back
 */
public record Running(List<Process> processes, boolean read) {

    public static final Running NONE = new Running(List.of(), false);

    /**
     * One process.
     *
     * @param cpu      its share of one core over the second sampled, in percent
     * @param memoryKb its resident memory, in KiB
     * @param seconds  how long it has run
     * @param command  its command line
     */
    public record Process(int pid, double cpu, long memoryKb, long seconds, String command) {

        /** True for an SSH session's own process: ending it cuts whoever is on that session. */
        public boolean session() {
            return command.startsWith("sshd:") || command.startsWith("sshd-session:");
        }
    }

    public Running {
        processes = List.copyOf(processes);
    }

    public double cpu() {
        return processes.stream().mapToDouble(Process::cpu).sum();
    }

    public long memoryKb() {
        return processes.stream().mapToLong(Process::memoryKb).sum();
    }
}
