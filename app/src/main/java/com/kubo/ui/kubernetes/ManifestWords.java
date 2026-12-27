package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.kubernetes.Manifest;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Take;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Work;
import com.kubo.kubernetes.ManifestCheck.Flaw;
import com.kubo.model.docker.Box;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import com.kubo.ui.scope.Format;
import java.util.List;
import java.util.Locale;
import javafx.scene.paint.Color;

/** What is said of a file of Kubernetes: its objects, what is wrong with them and what puts it right, in a few words. */
final class ManifestWords {

    private ManifestWords() {
    }

    static Color ink(Flaw flaw) {
        return flaw.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    static String said(Flaw flaw) {
        String what = flaw.what();
        return switch (flaw.kind()) {
            case BROKEN -> flaw.line() > 0 ? t("line {0} cannot be read", flaw.line()) : t("the file cannot be read");
            case NO_NAME -> t("{0} has no name", what);
            case TWICE -> t("{0} twice", what);
            case UNKNOWN_KEY -> t("{0} is unknown", what);
            case OLD_API -> t("not read since kubernetes {0}", what);
            case LABELS -> t("does not know its own pods");
            case NOBODY -> t("leads to nobody");
            case NO_SERVICE -> flaw.grave() ? t("{0} does not exist", what) : t("{0} is not in these files", what);
            case NO_PORT -> t("the service has no port {0}", what);
            case NO_TARGET -> t("nobody listens on {0}", what);
            case NO_KEY -> t("{1} has no {0}", what, flaw.other());
            case NOT_ENCODED -> t("{0} is not encoded", what);
            case NO_IMAGE -> t("no image");
            case EVERY_RIGHT -> t("every right on the machine");
            case MACHINE_FOLDER -> t("tied to one machine");
            case SECRET -> t("{0} is written in the file", what);
            case NO_VERSION -> t("its version is not fixed");
            case NO_PROBE -> t("called before it is ready");
            case NO_LIMIT -> t("memory without a limit");
        };
    }

    /** What puts it right, null when somebody has to choose. */
    static String cure(Flaw flaw) {
        if (flaw.cure() == null) {
            return null;
        }
        return switch (flaw.kind()) {
            case OLD_API, NO_SERVICE, UNKNOWN_KEY -> t("write {0}", flaw.other());
            case NO_PORT, NO_TARGET -> t("use {0}", flaw.other());
            case NOBODY -> t("lead to {0}", flaw.other());
            case LABELS -> t("same labels");
            case NOT_ENCODED -> t("into stringData");
            case EVERY_RIGHT -> t("take it back");
            case NO_PROBE -> t("ask its port");
            default -> t("put it right");
        };
    }

    /** What an object is, as people call it. */
    static String kind(Thing one) {
        return switch (one.kind()) {
            case "PersistentVolumeClaim" -> "claim";
            case "HorizontalPodAutoscaler" -> "autoscaler";
            case "ConfigMap" -> "config";
            default -> one.kind().toLowerCase(Locale.ROOT);
        };
    }

    static String name(Thing one) {
        return one.name().isEmpty() ? one.kind() : one.name();
    }

    static String image(String image) {
        return image.isEmpty() ? t("no image") : Box.bare(image).substring(registry(Box.bare(image)));
    }

    /** Where the name of an image begins, once the address of its registry is left out. */
    private static int registry(String image) {
        int slash = image.indexOf('/');
        return slash > 0 && (image.substring(0, slash).contains(".") || image.substring(0, slash).contains(":")) ? slash + 1 : 0;
    }

    static String version(String image) {
        return image.isEmpty() ? "" : Box.tag(image);
    }

    static String copies(Thing one, Manifest all) {
        Work work = one.work();
        if (one.kind().equals("CronJob")) {
            return KubeWords.timer(work.schedule());
        }
        if (one.kind().equals("Job")) {
            return t("once");
        }
        if (one.kind().equals("Pod")) {
            return "";
        }
        int[] between = between(one, all);
        return between != null ? t("{0} to {1} copies", between[0], between[1]) : work.copies() < 0 ? t("one on each node") : work.copies() == 0
                ? Words.context("container", "stopped") : KubeWords.copies(work.copies());
    }

    /** How few and how many of it an autoscaler lets there be, null when none looks after it. */
    static int[] between(Thing one, Manifest all) {
        Thing scaler = scaler(one, all);
        return scaler == null ? null : new int[]{figure(scaler, "minReplicas", 1), figure(scaler, "maxReplicas", 1)};
    }

    static Thing scaler(Thing one, Manifest all) {
        return all.of(Role.SCALER).stream().filter(its -> its.near(one) && target(its).equals(one.name())).findFirst().orElse(null);
    }

    /** Whom an autoscaler looks after. */
    static String target(Thing scaler) {
        return under(scaler, "scaleTargetRef") instanceof java.util.Map<?, ?> its && its.get("name") != null ? String.valueOf(its.get("name")) : "";
    }

    static int figure(Thing one, String key, int usual) {
        return under(one, key) instanceof Number its ? its.intValue() : usual;
    }

    private static Object under(Thing one, String key) {
        return one.raw().get("spec") instanceof java.util.Map<?, ?> spec ? spec.get(key) : null;
    }

    /** Where it finds what it is given: a folder, one variable, or all of it as variables. */
    static String place(List<Take> takes) {
        List<String> folders = takes.stream().map(Take::at).filter(one -> !one.isEmpty()).toList();
        List<String> keys = takes.stream().map(Take::key).filter(one -> !one.isEmpty()).distinct().toList();
        if (!folders.isEmpty()) {
            return folders.get(0);
        }
        return keys.isEmpty() ? takes.get(0).role() == Role.CLAIM ? "" : Words.context("config", "whole") : keys.size() == 1 ? keys.get(0)
                : t("{0} values", keys.size());
    }

    /** The room a claim asks for, empty when it is not said. */
    static String room(Thing claim) {
        long bytes = claim == null ? 0 : com.kubo.kubernetes.ManifestRead.room(claim);
        return bytes <= 0 ? "" : size(bytes);
    }

    static String size(long bytes) {
        return Format.bytes(bytes);
    }

    /** How a service is reached. */
    static String type(String type) {
        return switch (type) {
            case "NodePort" -> t("a port of each machine");
            case "LoadBalancer" -> t("an address of its own");
            case "ExternalName" -> t("another name");
            default -> t("inside the cluster");
        };
    }
}
