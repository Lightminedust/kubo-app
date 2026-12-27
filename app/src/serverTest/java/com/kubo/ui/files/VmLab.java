package com.kubo.ui.files;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * A throwaway server with libvirt and a few real machines, on this computer's Docker: "kubo-kvm", reached over SSH,
 * where only root may ask libvirt. Its machines boot a tiny Linux without the help of the processor.
 */
public final class VmLab {

    public static final int PORT = 2323;
    public static final String SERVER = "kubo-kvm";
    private static final String IMAGE = "kubo-vm-test";

    private final Path folder;

    /** @param folder the one with the Dockerfile and machines.sh */
    public VmLab(Path folder) {
        this.folder = folder;
    }

    public void up() throws Exception {
        if (DataLab.run(30, "docker", "images", "-q", IMAGE).isBlank()) {
            DataLab.must(900, "docker", "build", "-q", "-t", IMAGE, folder.toString());
        }
        DataLab.run(30, "docker", "network", "create", DataLab.NETWORK);
        DataLab.container(SERVER, "--hostname", "kvm-01", "--privileged", "-p", "127.0.0.1:" + PORT + ":22", IMAGE);
        DataLab.feed(Files.readString(folder.resolve("machines.sh")), "docker", "exec", "-i", SERVER, "sh");
    }

    public void down() {
        DataLab.run(60, "docker", "rm", "-f", "-v", SERVER);
    }

    public static String virsh(String command) {
        return DataLab.run(60, "docker", "exec", SERVER, "sh", "-c", "LC_ALL=C virsh " + command);
    }
}
