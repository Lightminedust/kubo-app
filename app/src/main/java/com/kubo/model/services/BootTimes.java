package com.kubo.model.services;

import java.time.Duration;

/**
 * How long the last start of the server took, one part after another. A part it does not have, or did not count, is zero.
 *
 * @param firmware what the machine did before it looked for a system
 * @param loader   what the system was chosen and loaded by
 * @param initrd   the small system that finds the disks
 * @param services everything systemd started, up to the last one it waited for
 */
public record BootTimes(Duration firmware, Duration loader, Duration kernel, Duration initrd, Duration services) {

    public Duration total() {
        return firmware.plus(loader).plus(kernel).plus(initrd).plus(services);
    }
}
