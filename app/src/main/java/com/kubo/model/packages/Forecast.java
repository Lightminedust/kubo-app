package com.kubo.model.packages;

import com.kubo.model.packages.AptLists.Of;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * What apt says it would do, before it is allowed to do any of it.
 *
 * @param coming  what is not there yet
 * @param leaving what would not be there any more
 * @param newer   what would go to a newer version
 * @param older   what would go back to a former one
 * @param problem why it would do nothing, in its own words; empty when it would
 */
public record Forecast(List<String> coming, List<String> leaving, List<String> newer, List<String> older, AptCost cost,
                       String problem) {

    /** What this server is reached through. */
    private static final Set<String> WAY_IN = Set.of("openssh-server", "openssh-sftp-server", "ssh");
    /** What it does not start or run without. */
    private static final Set<String> SYSTEM = Set.of("systemd", "systemd-sysv", "init", "sysvinit-core", "libc6", "libc-bin", "dpkg",
            "apt", "bash", "coreutils", "sudo", "linux-image-amd64", "linux-image-arm64", "linux-image-generic", "linux-image-virtual",
            "grub-common", "grub-pc", "grub-efi-amd64", "grub-efi-arm64");

    public Forecast {
        coming = List.copyOf(coming);
        leaving = List.copyOf(leaving);
        newer = List.copyOf(newer);
        older = List.copyOf(older);
    }

    /** What apt prints when it is asked for the addresses of what it would fetch, and does nothing. */
    public static Forecast read(String output) {
        List<String> lines = output == null ? List.of() : output.lines().toList();
        AptLists named = AptLists.read(lines);
        List<String> problems = new ArrayList<>();
        lines.stream().filter(line -> line.startsWith("E: ")).map(line -> line.substring(3).strip()).forEach(problems::add);
        List<String> unmet = unmet(lines);
        if (!unmet.isEmpty() && !problems.isEmpty()) {
            // Its last word is only that it cannot: what is missing, and to whom, stands before it.
            problems.clear();
            problems.addAll(unmet);
        }
        return new Forecast(named.get(Of.NEW), named.get(Of.REMOVED), named.get(Of.UPGRADED), named.get(Of.DOWNGRADED),
                AptCost.read(lines), String.join("\n", problems));
    }

    /** What is needed and cannot be had, a line for each. */
    private static List<String> unmet(List<String> lines) {
        int at = lines.indexOf("The following packages have unmet dependencies:");
        return at < 0 ? List.of() : lines.subList(at + 1, lines.size()).stream().takeWhile(line -> line.startsWith(" "))
                .map(line -> line.strip().replaceAll("\\s+", " ")).toList();
    }

    public boolean refused() {
        return !problem.isEmpty();
    }

    /** Everything is already as it was asked. */
    public boolean nothing() {
        return coming.isEmpty() && leaving.isEmpty() && newer.isEmpty() && older.isEmpty();
    }

    /** What would leave and is what this server is reached through: the next connection would be refused. */
    public List<String> closing() {
        return leaving.stream().filter(name -> WAY_IN.contains(plain(name))).toList();
    }

    /**
     * What would leave and that the server does not start or run without.
     *
     * @param kernel the one that runs: a former one may leave, that one may not. Any of them counts when it is not known
     */
    public List<String> breaking(String kernel) {
        return leaving.stream().filter(name -> {
            String release = Kernels.release(plain(name));
            return SYSTEM.contains(plain(name)) || release != null && (kernel.isEmpty() || release.equals(kernel));
        }).toList();
    }

    private static String plain(String name) {
        return name.replaceFirst(":.*$", "");
    }
}
