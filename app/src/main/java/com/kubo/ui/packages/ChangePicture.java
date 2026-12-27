package com.kubo.ui.packages;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.packages.Forecast;
import com.kubo.model.packages.Job;
import com.kubo.model.packages.Offer;
import com.kubo.model.packages.Own;
import com.kubo.model.packages.Pack;
import com.kubo.model.packages.PackageBook;
import com.kubo.model.packages.PackageBook.Does;
import com.kubo.model.packages.PackageBook.Effect;
import com.kubo.model.packages.PackageLook;
import com.kubo.model.packages.Room;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.packages.PackageWords.Said;
import javafx.scene.paint.Color;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * What a change would do, before it is done: what comes, what leaves and what changes, the services that stop with it and those
 * it starts again, what is deleted.
 */
final class ChangePicture extends Columns {

    private static final int NAMED = 9;
    private static final int SERVICES = 6;
    private static final int PATHS = 6;
    private static final double WIDE = 360;

    private boolean whole;

    /**
     * @param look     what it keeps on the server, for what leaves; null when that was not read
     * @param settings its settings go with it
     */
    void show(PackageBook book, Job job, Forecast forecast, PackageLook look, boolean settings) {
        List<Row> rows = rows(book, job, forecast, look);
        List<Group> right = new ArrayList<>();
        List<Tie> ties = new ArrayList<>();
        boolean leaves = job.kind() == Job.Kind.REMOVE || job.kind() == Job.Kind.PURGE;
        Map<String, Integer> stops = stops(book, forecast);
        if (!stops.isEmpty()) {
            stops.keySet().forEach(unit -> ties.add(new Tie(unit, MapSigns.ALERT, Goes.WAITS, true)));
            right.add(new Group(t("stop with it"), MapSigns.ALERT, stops.entrySet().stream().map(one -> new End(one.getKey(),
                    one.getValue() == 0 ? "" : String.valueOf(one.getValue()), PackageWords.service(one.getKey()), MapSigns.ALERT, "",
                    MUTED, null)).toList(), "", null));
        }
        List<String> again = again(book, job, forecast).stream().filter(unit -> !stops.containsKey(unit)).toList();
        if (!again.isEmpty()) {
            List<String> shown = again.size() <= SERVICES + 1 ? again : again.subList(0, SERVICES);
            shown.forEach(unit -> ties.add(new Tie(unit, MapSigns.GREEN, Goes.WAITS, true)));
            right.add(new Group(t("start again by themselves"), MapSigns.DIM, shown.stream().map(unit -> new End(unit, book.port(unit) == 0
                    ? "" : String.valueOf(book.port(unit)), PackageWords.service(unit), MapSigns.GREEN, unit.equals("docker.service")
                    && book.report().containers() > 0 && !book.report().kept() ? t("its containers stop with it") : "", MapSigns.AMBER,
                    null)).toList(), shown.size() == again.size() ? "" : t("{0} more", again.size() - SERVICES), null));
        }
        if (look != null && (leaves || job.kind() == Job.Kind.SETTINGS)) {
            Group its = kept(look, settings || job.kind() == Job.Kind.SETTINGS);
            if (!its.ends().isEmpty()) {
                right.add(its);
                its.ends().forEach(end -> ties.add(new Tie(end.key(), end.ink(), Goes.WAITS, true)));
            }
        }
        Room.Disk disk = book.report().room().of("/usr") != null ? book.report().room().of("/usr") : book.report().room().of("/");
        long takes = forecast.cost().disk();
        if (disk != null && takes != 0) {
            right.add(Group.of(List.of(new End("@disk", "", t("the disk"), takes > 0 ? MapSigns.DIM : MapSigns.GREEN, PackageWords.disk(disk
                    .free(), takes), MUTED, null))));
            ties.add(new Tie("@disk", takes > 0 ? MapSigns.DIM : MapSigns.GREEN, Goes.WAITS, true));
        }
        boolean every = whole || rows.size() <= NAMED + 1;
        show(new Scene(title(book, job), leaves || job.kind() == Job.Kind.SETTINGS ? MapSigns.ALERT : MapSigns.CYAN, 0.5, rows.size() < 2 ? ""
                : String.valueOf(rows.size()), List.of(), false, room -> {
            List<Line> lines = new ArrayList<>();
            List<Row> shown = every ? rows : rows.subList(0, NAMED);
            for (int i = 0; i < shown.size(); i++) {
                Row row = shown.get(i);
                // All of it is felt together: the strands leave from what was asked for.
                lines.add(new Line(ROW, List.of(), i == 0 ? ties : List.of(), false, null, (gc, l, r, y, t) -> {
                    write(gc, row.sign(), l, y + ROW / 2, row.ink(), NAME);
                    row(gc, row.name(), row.asked() ? TEXT : MapSigns.DIM, row.said(), "", 0, l + 16, r, y);
                }));
            }
            if (!every) {
                lines.add(verbs(room, new Cure(t("{0} more", rows.size() - NAMED), () -> {
                    whole = true;
                    show(book, job, forecast, look, settings);
                })));
            }
            return lines;
        }, right, WIDE, null));
    }

    private static String title(PackageBook book, Job job) {
        return switch (job.kind()) {
            case INSTALL -> t("comes");
            case REMOVE, PURGE, SPARE -> t("leaves");
            case SETTINGS -> t("deleted");
            case BACK -> ChangeCard.back(book, job) ? t("goes back") : t("changes");
            case REPAIR -> t("finished");
            case AGAIN -> t("its files, as they came");
            default -> t("changes");
        };
    }

    // What changes

    /** @param sign "+" for what comes, "-" for what leaves, an arrow for what only changes its version */
    private record Row(String sign, String name, Color ink, boolean asked, Said said) {
    }

    private static List<Row> rows(PackageBook book, Job job, Forecast forecast, PackageLook look) {
        List<Row> rows = new ArrayList<>();
        Set<String> asked = new LinkedHashSet<>();
        job.names().forEach(name -> asked.add(name.replaceFirst("=.*$", "")));
        for (boolean first : List.of(true, false)) {
            for (String name : forecast.leaving()) {
                if (asked.contains(name) == first) {
                    rows.add(new Row("-", name, MapSigns.ALERT, first, first || job.kind() == Job.Kind.SPARE ? NOTHING : why(book, name, asked)));
                }
            }
            for (String name : forecast.older()) {
                if (asked.contains(name) == first) {
                    String to = job.names().stream().filter(one -> one.startsWith(name + "=")).findFirst().map(one -> one.substring(
                            name.length() + 1)).orElse("");
                    Pack pack = book.pack(name);
                    rows.add(new Row("→", name, MapSigns.AMBER, first, new Said(pack == null || to.isEmpty() ? "" : pack.version() + " → "
                            + to, MUTED)));
                }
            }
            for (String name : forecast.coming()) {
                if (asked.contains(name) == first) {
                    rows.add(new Row("+", name, MapSigns.GREEN, first, first ? new Said(look == null ? "" : look.sheet().version(), MUTED)
                            : new Said(t("comes along"), MUTED)));
                }
            }
        }
        // What corrects a flaw is why somebody is here.
        List<Row> newer = new ArrayList<>();
        for (String name : forecast.newer()) {
            Offer offer = book.report().plan().offers().stream().filter(one -> one.name().equals(name)).findFirst().orElse(null);
            boolean security = offer != null && offer.security();
            newer.add(security ? newer.stream().filter(row -> row.ink().equals(MapSigns.ALERT)).toList().size() : newer.size(), new Row("→",
                    name, security ? MapSigns.ALERT : MapSigns.CYAN, true, new Said(offer == null ? t("a newer version")
                    : PackageWords.versions(offer), MUTED)));
        }
        rows.addAll(newer);
        return rows;
    }

    /** The services that run and that this starts again without being asked. */
    private static List<String> again(PackageBook book, Job job, Forecast forecast) {
        return touched(book, job, forecast).stream().filter(effect -> effect.does() == Does.AGAIN).map(Effect::unit).toList();
    }

    /** The services that go on with what they have in memory, until somebody starts them again. */
    static List<String> keep(PackageBook book, Job job, Forecast forecast) {
        return touched(book, job, forecast).stream().filter(effect -> effect.does() == Does.KEEPS).map(Effect::unit).toList();
    }

    private static List<Effect> touched(PackageBook book, Job job, Forecast forecast) {
        List<String> names = new ArrayList<>(forecast.newer());
        names.addAll(forecast.older());
        if (job.kind() == Job.Kind.AGAIN) {
            names.addAll(job.names());
        }
        return book.changing(names);
    }

    /** Why it leaves too: it cannot do without what was asked, or nothing needs it once that is gone. */
    private static Said why(PackageBook book, String name, Set<String> asked) {
        Pack pack = book.pack(name);
        boolean needs = pack != null && asked.stream().map(book::pack).anyMatch(one -> one != null && book.needers(one).contains(pack));
        return needs ? new Said(Words.context("package", "cannot do without it"), MapSigns.AMBER) : new Said(t("needed by nothing then"), MUTED);
    }

    /** The services that run and come with what leaves, with their port. */
    static Map<String, Integer> stops(PackageBook book, Forecast forecast) {
        Map<String, Integer> stops = new TreeMap<>();
        for (String name : forecast.leaving()) {
            book.report().own().getOrDefault(name.replaceFirst(":.*$", ""), List.of()).stream().filter(Own::active).forEach(own ->
                    stops.put(own.unit(), book.port(own.unit())));
        }
        return stops;
    }

    /** Its settings, and what it wrote since it was installed: what goes with it, and what stays. */
    private static Group kept(PackageLook look, boolean settings) {
        Map<String, End> ends = new LinkedHashMap<>();
        Map<String, PackageLook.Kept> kept = new LinkedHashMap<>();
        look.kept().forEach(one -> kept.put(one.path(), one));
        for (PackageLook.Put put : look.settings()) {
            PackageLook.Kept its = kept.remove(put.path());
            ends.put(put.path(), path(put.path(), its == null ? -1 : its.kb(), settings));
        }
        kept.values().forEach(one -> ends.put(one.path(), path(one.path(), one.kb(), settings && one.goes())));
        List<End> all = new ArrayList<>(ends.values());
        // What is lost comes first.
        all.sort((a, b) -> Boolean.compare(b.ink().equals(MapSigns.ALERT), a.ink().equals(MapSigns.ALERT)));
        return new Group(t("its settings and what it wrote"), MUTED, all.subList(0, Math.min(PATHS, all.size())), all.size() <= PATHS ? ""
                : t("{0} more", all.size() - PATHS), null);
    }

    private static End path(String path, long kb, boolean goes) {
        String how = goes ? t("deleted") : t("stays");
        return new End("/" + path, "", path, goes ? MapSigns.ALERT : MapSigns.GREEN, kb < 0 ? how : Figures.bytes(kb << 10) + "  ·  " + how,
                goes ? MapSigns.ALERT : MUTED, null);
    }

    /** What is deleted with its settings and that somebody may have written. */
    static List<String> lost(PackageLook look) {
        Set<String> lost = new LinkedHashSet<>();
        look.settings().stream().filter(PackageLook.Put::folder).forEach(put -> lost.add(put.path()));
        look.kept().stream().filter(PackageLook.Kept::goes).forEach(one -> lost.add(one.path()));
        return List.copyOf(lost);
    }
}
