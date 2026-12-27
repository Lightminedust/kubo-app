package com.kubo.model.packages;

import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * One package dpkg knows on this server.
 *
 * @param name    as apt says it: with its architecture only when that is not the one of the server
 * @param kb      what it takes on the disk
 * @param status  what dpkg says of it, "ii" for one that is there and whole
 * @param source  what it is built from, the same for all the packages of one program
 * @param needs   what it cannot do without, each with what can stand for it
 * @param likes   what comes with it unless it is refused
 * @param about   what it is, in a few words of its own
 * @param written when its files were last written, null when that was not read
 * @param asked   somebody or the installation asked for it; false for what came because something else needs it
 * @param local   no source of this server offers the version that is here: nobody updates it
 */
public record Pack(String name, String version, long kb, String section, String priority, boolean essential, String status,
                   String source, List<List<String>> needs, List<List<String>> likes, List<String> provides, String about,
                   Instant written, boolean asked, boolean local) {

    private static final Set<String> CORE = Set.of("required", "important", "standard");

    public Pack {
        needs = List.copyOf(needs);
        likes = List.copyOf(likes);
        provides = List.copyOf(provides);
    }

    /** Its files are there, whole or not. */
    public boolean here() {
        return status.length() > 1 && "iUFHWt".indexOf(status.charAt(1)) >= 0;
    }

    /** It was being installed and that stopped half way: dpkg wants to finish before anything else. */
    public boolean half() {
        return here() && (status.charAt(1) != 'i' && status.charAt(1) != 't' && status.charAt(1) != 'W' || status.endsWith("R"));
    }

    /** It was removed, and its settings were left. */
    public boolean leftover() {
        return status.length() > 1 && status.charAt(1) == 'c';
    }

    /** Somebody said it is to stay at the version it has. */
    public boolean held() {
        return status.startsWith("h");
    }

    /** The system stands on it: nobody chose it as a program. */
    public boolean core() {
        String plain = plain();
        return essential || CORE.contains(priority) || section.endsWith("metapackages") || section.endsWith("kernel") || kernel()
                || plain.matches("(grub|shim|firmware|cloud|systemd|ubuntu|debian|task|tasksel|language-pack|linux|live|casper|"
                + "raspi|raspberrypi|rpi|init|user-setup|installation|discover|laptop|os-prober|keyboard|console|locales|"
                + "base|apt|dpkg|snapd|netplan|initramfs|dracut|kbd|efibootmgr|mokutil|mdadm|lvm2|cryptsetup|dmsetup|"
                + "popularity-contest|landscape|pollinate|update-manager|update-notifier|command-not-found|byobu|motd)([-.0-9+].*)?")
                || plain.endsWith("-firmware") || plain.endsWith("-microcode") || plain.endsWith("-archive-keyring")
                || plain.endsWith("-keyring");
    }

    /** A kernel, or what goes with one. */
    public boolean kernel() {
        return Kernels.partOf(plain(), source);
    }

    /** Its name without an architecture. */
    public String plain() {
        int colon = name.indexOf(':');
        return colon < 0 ? name : name.substring(0, colon);
    }

    /** One of those nobody runs: a library, or what goes with a language. */
    public boolean library() {
        String plain = plain();
        return plain.startsWith("lib") && !plain.startsWith("libre") || section.endsWith("libs") || section.endsWith("oldlibs")
                || section.endsWith("libdevel") || section.endsWith("python") || section.endsWith("perl");
    }
}
