package com.kubo.bridge;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

/**
 * Makes a WireGuard bridge between two servers, one step after the other, each said as it ends: both servers read,
 * wireguard-tools installed where it is missing, a key pair made on each, the confs and firewalls written, both
 * interfaces up, then the bridge tried from each side. A step that fails takes back what was done on both servers.
 * Blocks: call it off the UI thread.
 */
public final class BridgeMaker {

    /** What is done, in order. */
    public enum Step { READ, INSTALL, KEYS, WRITE, UP, ANSWER, PORTS, GUARD, UNDO }

    /**
     * One server of the bridge.
     *
     * @param fallback where the other server reaches it when they share no network, such as its SSH host
     * @param offers   the TCP ports the other server may reach on it through the bridge
     */
    public record Side(String name, BridgeService service, String fallback, List<Integer> offers) {

        public Side {
            offers = List.copyOf(offers);
        }
    }

    /** Told as each step ends, on the thread that makes the bridge. */
    public interface Progress {
        /**
         * @param side   the server the step ran on, or empty for both
         * @param ok     false when the step failed
         * @param detail what it found, such as the ping's time
         */
        void step(Step step, String side, boolean ok, String detail);
    }

    /** The bridge made, and how it answered from each side. */
    public record Made(BridgePlan plan, BridgeService.Check fromA, BridgeService.Check fromB) {
    }

    private BridgeMaker() {
    }

    public static Made make(Side a, Side b, Progress progress) {
        BridgeRead readA = read(a, progress);
        BridgeRead readB = read(b, progress);
        installIfMissing(a, readA, progress);
        installIfMissing(b, readB, progress);
        BridgePlan plan = BridgePlan.plan(a.name(), readA, a.fallback(), a.offers(), b.name(), readB, b.fallback(),
                b.offers());
        if (plan == null) {
            progress.step(Step.KEYS, "", false, "no free wg-kubo number");
            throw new IllegalStateException(com.kubo.i18n.Words.t("no free wg-kubo number on both servers"));
        }
        String iface = plan.iface();
        try {
            String keyA = a.service().key(iface);
            progress.step(Step.KEYS, a.name(), true, iface);
            String keyB = b.service().key(iface);
            progress.step(Step.KEYS, b.name(), true, iface);
            String made = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString();
            a.service().write(plan, true, keyB, made);
            progress.step(Step.WRITE, a.name(), true, plan.a().tunnel() + "/30");
            b.service().write(plan, false, keyA, made);
            progress.step(Step.WRITE, b.name(), true, plan.b().tunnel() + "/30");
            a.service().up(iface, plan.b().address(), plan.a().listen(), plan.a().offers(), plan.b().tunnel());
            progress.step(Step.UP, a.name(), true, "udp " + plan.a().listen());
            b.service().up(iface, plan.a().address(), plan.b().listen(), plan.b().offers(), plan.a().tunnel());
            progress.step(Step.UP, b.name(), true, "udp " + plan.b().listen());
            BridgeService.Check fromA = a.service().check(iface, plan.b().tunnel(), plan.b().offers(),
                    shut(plan.b().offers()));
            BridgeService.Check fromB = b.service().check(iface, plan.a().tunnel(), plan.a().offers(),
                    shut(plan.a().offers()));
            boolean answers = fromA.answers() && fromB.answers();
            progress.step(Step.ANSWER, "", answers, fromA.answers() ? fromA.ping() + " ms" : "");
            if (!answers) {
                throw new IllegalStateException(com.kubo.i18n.Words.t(
                        "the two servers do not answer each other through the bridge"));
            }
            report(Step.PORTS, a.name(), fromA, b.name(), fromB, progress);
            return new Made(plan, fromA, fromB);
        } catch (RuntimeException failed) {
            undo(iface, List.of(a, b), progress);
            throw failed;
        }
    }

    /** Takes the bridge away on both servers; true when nothing of it is left on either. */
    public static boolean remove(String iface, List<Side> sides, Progress progress) {
        boolean all = true;
        for (Side side : sides) {
            boolean gone;
            try {
                gone = side.service().remove(iface);
            } catch (RuntimeException e) {
                gone = false;
            }
            progress.step(Step.UNDO, side.name(), gone, iface);
            all &= gone;
        }
        return all;
    }

    private static void undo(String iface, List<Side> sides, Progress progress) {
        remove(iface, sides, progress);
    }

    private static BridgeRead read(Side side, Progress progress) {
        BridgeRead read;
        try {
            read = side.service().read();
        } catch (RuntimeException e) {
            progress.step(Step.READ, side.name(), false, e.getMessage());
            throw e;
        }
        progress.step(Step.READ, side.name(), true, read.ufwActive() ? "ufw" : "");
        if (!read.module()) {
            progress.step(Step.INSTALL, side.name(), false, "no wireguard in this kernel");
            throw new IllegalStateException(side.name() + ": no wireguard in this kernel");
        }
        return read;
    }

    private static void installIfMissing(Side side, BridgeRead read, Progress progress) {
        if (read.wg() && read.nft()) {
            return;
        }
        boolean installed = side.service().install();
        progress.step(Step.INSTALL, side.name(), installed, read.packager());
        if (!installed) {
            throw new IllegalStateException(side.name() + ": wireguard-tools could not be installed");
        }
    }

    /** The SSH port, unless offered: it must not answer through the bridge. */
    private static List<Integer> shut(List<Integer> offers) {
        List<Integer> shut = new ArrayList<>();
        if (!offers.contains(22)) {
            shut.add(22);
        }
        return shut;
    }

    private static void report(Step step, String nameA, BridgeService.Check fromA, String nameB,
                               BridgeService.Check fromB, Progress progress) {
        fromA.open().forEach((port, open) -> progress.step(step, nameB, open, String.valueOf(port)));
        fromB.open().forEach((port, open) -> progress.step(step, nameA, open, String.valueOf(port)));
        fromA.guarded().forEach((port, open) -> progress.step(Step.GUARD, nameB, !open, String.valueOf(port)));
        fromB.guarded().forEach((port, open) -> progress.step(Step.GUARD, nameA, !open, String.valueOf(port)));
    }
}
