package com.kubo.ui.kubernetes;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.kubernetes.Manifest;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Rule;
import com.kubo.kubernetes.Manifest.Take;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.Manifest.Way;
import com.kubo.kubernetes.ManifestCheck;
import com.kubo.kubernetes.ManifestEdit;
import com.kubo.kubernetes.ManifestRead;
import com.kubo.ui.kubernetes.ManifestHands.Part;
import com.kubo.ui.kubernetes.ManifestMap.View;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** What each line of the settings of an object of Kubernetes is called, and what it is set to now. */
final class ManifestTold {

    private ManifestTold() {
    }

    /** @param one null for the whole file */
    static List<Part> parts(Thing one) {
        if (one == null) {
            return List.of(Part.FLAWS, Part.THINGS, Part.SPACE, Part.ADD);
        }
        List<Part> all = new ArrayList<>(List.of(Part.FLAWS));
        switch (one.role()) {
            case WORK -> {
                all.add(Part.IMAGE);
                if (one.kind().equals("CronJob")) {
                    all.add(Part.SCHEDULE);
                } else if (List.of("Deployment", "StatefulSet", "ReplicaSet").contains(one.kind())) {
                    all.add(Part.COPIES);
                }
                all.addAll(List.of(Part.PORTS, Part.VARIABLES, Part.GIVEN, Part.MEMORY, Part.CORES, Part.CHECKS));
            }
            case SERVICE -> all.addAll(List.of(Part.LEADS, Part.WAYS, Part.OPEN));
            case DOOR -> all.addAll(List.of(Part.RULES, Part.CERTIFICATES));
            case CONFIG, SECRET -> all.add(Part.VALUES);
            case CLAIM -> all.add(Part.ROOM);
            case SCALER -> all.add(Part.BETWEEN);
            default -> {
            }
        }
        return all;
    }

    static String name(Part part) {
        return switch (part) {
            case FLAWS -> t("to fix");
            case THINGS -> t("objects");
            case SPACE -> "namespace";
            case ADD -> t("add");
            case IMAGE -> t("image");
            case COPIES, BETWEEN -> Words.context("kube", "copies");
            case SCHEDULE -> Words.context("cron", "runs");
            case PORTS, WAYS -> t("ports");
            case VARIABLES -> t("variables");
            case GIVEN -> t("given to it");
            case MEMORY -> t("memory");
            case CORES -> t("cores");
            case CHECKS -> Words.context("container", "health");
            case LEADS -> t("leads to");
            case OPEN -> t("reached from");
            case RULES -> t("addresses");
            case CERTIFICATES -> t("certificate");
            case VALUES -> t("values");
            case ROOM -> t("size");
        };
    }

    static String of(View view, Thing one, Container its, Part part) {
        Manifest all = view.all();
        return switch (part) {
            case FLAWS -> flaws(one == null ? view.ofMine() : view.of(one));
            case THINGS -> String.valueOf(all.things().stream().filter(view::mine).count());
            case SPACE -> view.spaces().isEmpty() ? "default" : String.join(", ", view.spaces());
            case ADD -> "";
            case IMAGE -> its == null ? "" : ManifestWords.image(its.image()) + " " + ManifestWords.version(its.image());
            case COPIES -> ManifestWords.copies(one, all);
            case SCHEDULE -> KubeWords.timer(one.work().schedule());
            case PORTS -> its == null || its.ports().isEmpty() ? t("none")
                    : String.join(", ", its.ports().stream().map(port -> String.valueOf(port.number())).toList());
            case VARIABLES -> its == null || its.variables().isEmpty() ? Words.context("variables", "none") : String.valueOf(its.variables().size());
            case GIVEN -> given(one);
            case MEMORY -> its == null || its.memory() == 0 ? t("no limit") : t("{0} at most", ManifestWords.size(its.memory()));
            case CORES -> its == null || its.cores() == 0 ? t("no limit") : t("{0} at most", figure(its.cores()));
            case CHECKS -> its == null || its.ready().isEmpty() && its.alive().isEmpty() ? t("nothing") : its.ready().isEmpty() ? its.alive()
                    : its.ready();
            case LEADS -> leads(all, one);
            case WAYS -> one.service().ways().isEmpty() ? t("none") : String.join(", ",
                    one.service().ways().stream().map(ManifestTold::way).toList());
            case OPEN -> ManifestWords.type(one.service().type());
            case RULES -> one.door().rules().isEmpty() ? Words.context("variables", "none")
                    : String.join(", ", one.door().rules().stream().map(Rule::host).map(host -> host.isEmpty() ? t("any address") : host)
                    .distinct().toList());
            case CERTIFICATES -> one.door().secrets().isEmpty() ? t("none") : String.join(", ", one.door().secrets());
            case VALUES -> ManifestCheck.keys(one).isEmpty() ? Words.context("variables", "none") : String.join(", ", ManifestCheck.keys(one));
            case ROOM -> ManifestRead.room(one) == 0 ? "" : ManifestWords.size(ManifestRead.room(one));
            case BETWEEN -> Words.context("range", "{0} to {1}", ManifestWords.figure(one, "minReplicas", 1),
                    ManifestWords.figure(one, "maxReplicas", 1));
        };
    }

    private static String flaws(List<ManifestCheck.Flaw> all) {
        return all.size() == 1 ? ManifestWords.said(all.get(0)) : String.valueOf(all.size());
    }

    private static String given(Thing one) {
        List<String> all = one.work().takes().stream().map(Take::name).distinct().toList();
        return all.isEmpty() ? t("nothing") : String.join(", ", all);
    }

    private static String leads(Manifest all, Thing service) {
        List<Thing> behind = all.behind(service);
        return behind.isEmpty() ? service.service().chosen().isEmpty() ? t("chosen elsewhere") : t("nobody")
                : String.join(", ", behind.stream().map(Thing::name).toList());
    }

    static String way(Way way) {
        return way.target().equals(String.valueOf(way.port())) ? String.valueOf(way.port()) : way.port() + " → " + way.target();
    }

    static String figure(double cores) {
        String said = cores == Math.rint(cores) ? String.valueOf((int) cores) : String.format(Locale.ROOT, "%.2f", cores).replaceAll("0+$", "");
        return com.kubo.i18n.Words.french() ? said.replace('.', ',') : said;
    }

    /** What a config or a secret holds under a name, on one line; null for what is not text or takes several. */
    static String value(Thing one, String key) {
        String said = ManifestEdit.said(one, key);
        return said == null || said.strip().contains("\n") ? null : said;
    }

    /** Whether it can be changed from the drawing. */
    static boolean known(Thing one) {
        return one.role() != Role.OTHER;
    }
}
