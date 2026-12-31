package com.kubo.here.system;

import java.util.List;

/**
 * What runs behind on this computer, in the words of systemd.
 *
 * @param unit    what a script calls it, such as {@code Spooler.service}
 * @param enabled as {@code systemctl is-enabled} says it
 * @param preset  true when it is made to start with this computer
 * @param exit    what it left when it fell, 0 otherwise
 * @param alone   true when its process does nothing else
 * @param path    its program, as a script names it, or empty when it is not known
 * @param line    how it is started
 */
public record Unit(String unit, String says, String active, String sub, String enabled, boolean preset, boolean once, String again, boolean failed, int exit,
                   long pid, boolean alone, String path, String line, String user, List<String> needs) {

    public boolean masked() {
        return enabled.equals("masked");
    }
}
