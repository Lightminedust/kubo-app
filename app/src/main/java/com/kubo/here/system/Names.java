package com.kubo.here.system;

import com.kubo.here.Here;
import com.kubo.here.sh.Bytes;
import com.kubo.here.sh.Call;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/** What this computer is called, and what it is made of. */
public final class Names {

    private final Readings system;

    public Names(Readings system) {
        this.system = system;
    }

    public int hostname(Call call) throws IOException, InterruptedException {
        if (call.args().contains("-I")) {
            List<String> all = new ArrayList<>();
            for (Card card : system.cards()) {
                if (card.up() && !card.loopback()) {
                    card.addresses().stream().map(one -> one.replaceFirst("/.*", "")).filter(one -> !one.startsWith("fe80:")).forEach(all::add);
                }
            }
            call.line(String.join(" ", all) + " ");
            return 0;
        }
        call.line(Bytes.in(Here.name()));
        return 0;
    }

    public int uname(Call call) throws IOException, InterruptedException {
        String machine = System.getProperty("os.arch").equals("amd64") ? "x86_64" : System.getProperty("os.arch");
        if (call.name().equals("arch")) {
            call.line(machine);
            return 0;
        }
        String asked = String.join("", call.args()).replace("-", "");
        boolean all = asked.contains("a");
        List<String> said = new ArrayList<>();
        if (all || asked.isEmpty() || asked.contains("s")) {
            said.add(system.machine("kernel"));
        }
        if (all || asked.contains("n")) {
            said.add(Bytes.in(Here.name()));
        }
        if (all || asked.contains("r")) {
            said.add(system.machine("version"));
        }
        if (all || asked.contains("v")) {
            said.add(system.machine("release"));
        }
        if (all || asked.contains("m") || asked.contains("p") || asked.contains("i")) {
            said.add(machine);
        }
        call.line(String.join(" ", said));
        return 0;
    }

    public int nproc(Call call) throws IOException {
        call.line(Integer.toString(Runtime.getRuntime().availableProcessors()));
        return 0;
    }

    public int getconf(Call call) throws IOException {
        String asked = call.args().isEmpty() ? "" : call.args().get(0);
        String said = switch (asked) {
            case "_NPROCESSORS_ONLN", "_NPROCESSORS_CONF", "NPROCESSORS_ONLN" -> Integer.toString(Runtime.getRuntime().availableProcessors());
            case "PAGESIZE", "PAGE_SIZE" -> "4096";
            case "CLK_TCK" -> "100";
            case "LONG_BIT" -> "64";
            default -> null;
        };
        if (said == null) {
            call.complain("Unrecognized variable `" + asked + "'");
            return 2;
        }
        call.line(said);
        return 0;
    }

    /** Whether it is itself in another machine: what its maker is called says it. */
    public int virtual(Call call) throws IOException, InterruptedException {
        String maker = (system.machine("maker") + " " + system.machine("model")).toLowerCase(java.util.Locale.ROOT);
        String said = maker.contains("vmware") ? "vmware" : maker.contains("virtualbox") || maker.contains("innotek") ? "oracle"
                : maker.contains("qemu") ? "qemu" : maker.contains("virtual machine") ? "microsoft" : maker.contains("virtualmac") ? "apple" : "none";
        boolean box = call.args().contains("--container") || call.args().contains("-c") || call.args().contains("-cq");
        if (!call.args().contains("-q") && !call.args().contains("-cq")) {
            call.line(box ? "none" : said);
        }
        return box || said.equals("none") ? 1 : 0;
    }
}
