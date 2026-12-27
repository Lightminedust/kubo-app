package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.EnvText;
import com.kubo.docker.YamlPen;
import com.kubo.i18n.Words;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Need;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.ui.docker.BenchHands.Part;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Each part of the settings in a few words: what it is called and what it is set to. */
final class BenchTold {

    /** What has a line of its own in the settings of a container; the rest of its keys are under the last one. */
    static final Set<String> OWN = Set.of("image", "ports", "networks", "volumes", "environment", "mem_limit", "cpus", "restart", "logging",
            "healthcheck", "depends_on", "command", "user", "working_dir", "entrypoint", "<<", "extends");
    static final List<Part> OF_ONE = List.of(Part.FLAWS, Part.IMAGE, Part.PORTS, Part.NETWORKS, Part.DATA, Part.VARIABLES, Part.MEMORY, Part.CORES,
            Part.COMES, Part.LOG, Part.CHECK, Part.NEEDS, Part.RUNS, Part.OTHER);
    static final List<Part> OF_ALL = List.of(Part.FLAWS, Part.ENV, Part.NETS, Part.STORES);

    /** What Docker can be told of a container that no file describes. */
    private static final Set<Part> ALONE = Set.of(Part.FLAWS, Part.IMAGE, Part.PORTS, Part.DATA, Part.VARIABLES, Part.MEMORY, Part.CORES, Part.COMES,
            Part.LOG);

    private BenchTold() {
    }

    /** The parts of one of them, or of the whole stack. */
    static List<Part> parts(Board board, boolean one) {
        return !one ? OF_ALL : !board.alone() ? OF_ONE : OF_ONE.stream().filter(ALONE::contains).toList();
    }

    static String name(Part part) {
        return switch (part) {
            case FLAWS -> t("to fix");
            case IMAGE -> t("image");
            case PORTS -> t("ports");
            case NETWORKS, NETS -> t("networks");
            case DATA -> t("folders");
            case STORES -> t("volumes");
            case VARIABLES -> t("variables");
            case ENV -> ".env";
            case MEMORY -> t("memory");
            case CORES -> t("cores");
            case COMES -> t("starts again");
            case LOG -> Words.context("container", "log");
            case CHECK -> Words.context("container", "health");
            case NEEDS -> t("waits for");
            case RUNS -> Words.context("compose", "runs");
            case OTHER -> t("others");
            case FILE -> t("file");
        };
    }

    /** What a part of one of them is set to. */
    static String of(Board board, Service its, Part part) {
        return switch (part) {
            case FLAWS -> flaws(board.flaws(its.name()));
            case IMAGE -> (BenchWords.image(its) + " " + BenchWords.version(its)).strip();
            case PORTS -> its.ports().isEmpty() ? t("none") : its.ports().stream().map(BenchTold::port).collect(Collectors.joining(", "));
            case NETWORKS -> !its.mode().isEmpty() ? its.mode() : its.networks().isEmpty() ? t("none")
                    : its.networks().stream().map(BenchWords::net).collect(Collectors.joining(", "));
            case DATA -> its.gives().isEmpty() ? t("none") : its.gives().stream().map(BenchWords::source).collect(Collectors.joining(", "));
            case VARIABLES -> its.variables().isEmpty() ? Words.context("variables", "none") : String.valueOf(its.variables().size());
            case MEMORY -> its.memory() > 0 ? BoxWords.whole(its.memory()) : t("no limit");
            case CORES -> its.cores() > 0 ? BoxWords.cores(its.cores(), 2) : t("no limit");
            case COMES -> comes(its.policy());
            case LOG -> log(board.log(its));
            case CHECK -> check(its.check());
            case NEEDS -> its.needs().isEmpty() ? t("nobody") : its.needs().stream().map(Need::service).collect(Collectors.joining(", "));
            case RUNS -> its.command().isEmpty() ? t("what its image runs") : its.command();
            case OTHER -> {
                List<String> all = others(board, its.name());
                yield all.isEmpty() ? t("none") : String.join(", ", all);
            }
            default -> "";
        };
    }

    private static String flaws(List<Flaw> all) {
        return all.isEmpty() ? "" : all.size() == 1 ? BenchWords.said(all.get(0)) : String.valueOf(all.size());
    }

    private static String port(Port port) {
        String its = port.port() == 0 ? port.raw() : String.valueOf(port.port());
        return port.protocol().isEmpty() || port.protocol().equals("tcp") ? its : its + "/" + port.protocol();
    }

    static String comes(String policy) {
        return policy.isEmpty() || policy.equals("no") ? t("never") : policy.startsWith("on-failure") ? t("when it fails") : t("always");
    }

    static String log(Log log) {
        if (log == null || log.driver().isEmpty() && log.most().isEmpty()) {
            return t("no limit");
        }
        if (log.off()) {
            return t("not kept");
        }
        Double one = log.most().isEmpty() ? null : LimitSheet.size(log.most());
        if (one == null) {
            return log.driver().isEmpty() || log.driver().equals("json-file") ? t("no limit") : log.driver();
        }
        int files = log.files().matches("[1-9]\\d{0,3}") ? Integer.parseInt(log.files()) : 1;
        return t("{0} at most", BoxWords.whole((long) (one * files)));
    }

    private static String check(Check check) {
        return check == null || check.off() ? t("nobody checks it") : check.test();
    }

    static String of(Board board, Part part) {
        return switch (part) {
            case FLAWS -> flaws(board.flaws());
            case ENV -> {
                int missing = board.draft().missing().size();
                int many = board.draft().env() == null ? 0 : EnvText.of(board.draft().env()).entries().size();
                yield board.draft().shut() ? t("closed to this account") : missing > 0 ? t("{0} without a value", missing) : many == 0
                        ? Words.context("variables", "none") : String.valueOf(many);
            }
            case NETS -> board.networks().isEmpty() ? t("none") : board.networks().stream().map(one -> BenchWords.net(one.name()))
                    .collect(Collectors.joining(", "));
            case STORES -> board.file().volumes().isEmpty() ? t("none") : board.file().volumes().stream().map(ComposeFile.Store::name)
                    .collect(Collectors.joining(", "));
            default -> "";
        };
    }

    /** The keys of a service that have no line of their own, in the order of the file. */
    static List<String> others(Board board, String service) {
        for (int i = board.draft().paths().size() - 1; i >= 0; i--) {
            try {
                YamlPen pen = YamlPen.of(board.draft().text(i));
                if (pen.has("services", service)) {
                    return pen.keys("services", service).stream().filter(key -> !OWN.contains(key) && !key.startsWith("x-")).toList();
                }
            } catch (Refused e) {
                return List.of();
            }
        }
        return List.of();
    }
}
