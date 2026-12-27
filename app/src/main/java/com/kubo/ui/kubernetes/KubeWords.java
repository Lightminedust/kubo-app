package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.kubernetes.Kube;
import com.kubo.model.tasks.CronSchedule;
import com.kubo.ui.KuboCard;
import com.kubo.ui.scope.Format;
import javafx.scene.paint.Color;

import java.util.List;
import java.util.Locale;

/** How a cluster is said: the same words and colours in its drawing, its panel and its cards. */
final class KubeWords {

    private KubeWords() {
    }

    static Color colour(Kube.Health health) {
        return switch (health) {
            case RUNNING -> KuboCard.GREEN;
            case STARTING -> KuboCard.AMBER;
            case FAILING -> KuboCard.RED;
            case DONE -> KuboCard.GREY;
        };
    }

    static Color colour(Kube.Strand strand) {
        return strand.stopped() ? KuboCard.GREY : strand.workload().run() != null
                && strand.health() == Kube.Health.RUNNING && strand.workload().run().active() == 0 ? KuboCard.GREY
                : strand.pods().isEmpty() && strand.workload().healthy() ? KuboCard.GREY : colour(strand.health());
    }

    static String kind(String kind) {
        return switch (kind) {
            case "deployment", "statefulset", "daemonset", "cronjob", "job", "pod" -> kind;
            default -> kind.isEmpty() ? "pod" : kind;
        };
    }

    /** What a pod is doing, or why it does nothing. */
    static String state(Kube.Pod pod) {
        if (pod.leaving()) {
            return t("stopping");
        }
        return switch (pod.cause()) {
            case NONE -> pod.health() == Kube.Health.DONE ? Words.context("job", "done") : Words.context("pod", "runs");
            case STARTING -> t("starting");
            case NO_MEMORY -> t("no room: memory");
            case NO_CPU -> t("no room: processor");
            case NO_NODE -> t("no node takes it");
            case NO_VOLUME -> t("waits for its volume");
            case NO_IMAGE -> t("image not pulled");
            case CONFIG -> t("a secret or a setting is missing");
            case OUT_OF_MEMORY -> t("out of memory");
            case EXITS -> pod.last() == null || pod.last().code() < 0 ? t("it stops")
                    : t("stops with code {0}", pod.last().code());
            case NOT_READY -> t("not ready");
            case EVICTED -> t("evicted");
            case NODE_LOST -> t("its node is lost");
            case OTHER -> pod.reason().toLowerCase(Locale.ROOT);
        };
    }

    /** The pod that says most about how a workload does: one that fails, or one that starts. */
    static Kube.Pod worst(Kube.Strand strand) {
        return strand.pods().stream().filter(one -> one.health() == Kube.Health.FAILING).findFirst()
                .or(() -> strand.pods().stream().filter(one -> one.health() == Kube.Health.STARTING).findFirst())
                .orElse(null);
    }

    static String state(Kube.Strand strand) {
        Kube.Workload one = strand.workload();
        Kube.Pod worst = worst(strand);
        if (strand.stopped()) {
            return one.timer() ? t("paused") : t("stopped");
        }
        if (one.run() != null) {
            if (one.run().active() > 0 && worst == null) {
                return Words.context("pod", "runs");
            }
            if (one.run().failed() > 0) {
                return t("its last run failed");
            }
            if (worst != null) {
                return state(worst);
            }
            return one.timer() ? timer(one.run().schedule()) : Words.context("job", "done");
        }
        if (worst != null) {
            String said = state(worst);
            return worst.restarts() > 0 && worst.health() == Kube.Health.FAILING ? said + "  ·  ×" + worst.restarts()
                    : said;
        }
        if (one.ready() < one.desired()) {
            return t("{0} of {1} ready", one.ready(), one.desired());
        }
        if (one.kind().equals("daemonset")) {
            return t("one on each node");
        }
        return one.lasting() ? copies(one.desired()) : one.desired() == 0 ? Words.context("job", "done")
                : Words.context("pod", "runs");
    }

    static String copies(int count) {
        return count == 1 ? t("1 copy") : t("{0} copies", count);
    }

    static String pods(int count) {
        return count == 1 ? t("1 pod") : t("{0} pods", count);
    }

    static String restarts(int count) {
        return count == 1 ? t("1 restart") : t("{0} restarts", count);
    }

    /** A cron line in words, or as it is written when it cannot be put in words. */
    static String timer(String schedule) {
        try {
            return com.kubo.tasks.TaskWords.when(CronSchedule.parse(schedule));
        } catch (RuntimeException unread) {
            return schedule;
        }
    }

    /** "0.3 of 4" reads better than thousandths, except under one tenth of a processor. */
    static String cpu(long thousandths) {
        if (thousandths < 0) {
            return "";
        }
        String said = thousandths % 1000 == 0 ? String.valueOf(thousandths / 1000)
                : String.format(Locale.ROOT, thousandths < 100 ? "%.2f" : "%.1f", thousandths / 1000.0);
        return Words.french() ? said.replace('.', ',') : said;
    }

    static String percent(double share) {
        return Math.round(share * 100) + " %";
    }

    static Color level(double share) {
        return share >= 0.9 ? KuboCard.RED : share >= 0.75 ? KuboCard.AMBER : KuboCard.GREEN;
    }

    static String bytes(long value) {
        return Format.bytes(value);
    }

    /** An image without the registry it comes from, which is what is long and says least. */
    static String image(String image) {
        int slash = image.lastIndexOf('/');
        return slash < 0 ? image : image.substring(slash + 1);
    }

    static String images(List<String> images) {
        return String.join(", ", images.stream().map(KubeWords::image).toList());
    }

    /** The end of a pod's name, which is what tells it from its brothers. */
    static String tail(Kube.Pod pod) {
        int dash = pod.name().lastIndexOf('-');
        return dash < 0 ? pod.name() : pod.name().substring(dash + 1);
    }

    static String pressure(String type) {
        return switch (type) {
            case "MemoryPressure" -> t("short of memory");
            case "DiskPressure" -> t("short of disk");
            case "PIDPressure" -> t("too many processes");
            case "NetworkUnavailable" -> t("no network");
            default -> type;
        };
    }

    static String node(Kube.Node node) {
        return !node.ready() ? t("not ready") : node.closed() ? t("closed") : !node.pressures().isEmpty()
                ? pressure(node.pressures().get(0)) : node.roles().isEmpty() ? "" : node.roles();
    }

    static Color colour(Kube.Node node) {
        return !node.ready() ? KuboCard.RED : node.closed() || !node.pressures().isEmpty() ? KuboCard.AMBER
                : KuboCard.GREEN;
    }
}
