package com.kubo.ui.kubernetes;

import com.kubo.docker.FileKind;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.docker.YamlPen;
import com.kubo.kubernetes.Manifest;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.ManifestCheck;
import com.kubo.kubernetes.ManifestCheck.Flaw;
import com.kubo.kubernetes.ManifestEdit;
import com.kubo.kubernetes.ManifestHints;
import com.kubo.kubernetes.ManifestRead;
import com.kubo.ui.drawn.DrawnPage;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.drawn.Versions;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import com.kubo.ui.kubernetes.ManifestMap.View;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * A file of Kubernetes in the editor of files: what it makes drawn, with what the other files of its folder have to do with it, and
 * beside the drawing all that can be changed.
 */
public final class ManifestPage extends DrawnPage implements ManifestSide.Work, Insight {

    /** A folder with more of them than that is not one people wrote by hand. */
    private static final int MOST = 24;
    /** This file is always the first one. */
    private static final int OWN = 0;

    private final ManifestMap map = new ManifestMap();
    private final ManifestSide side = new ManifestSide(this);
    /** The other files of the folder that are of Kubernetes too. */
    private final List<String> paths = new ArrayList<>();
    private final List<String> texts = new ArrayList<>();
    private final Map<String, List<String>> versions = new HashMap<>();
    private View view = new View(Manifest.EMPTY, OWN, List.of(""), List.of());
    /** What is wrong with the text as it is now, which may be more than the drawing tells: it is of the last one that could be read. */
    private List<Flaw> wrong = List.of();
    /** The object that is looked at, null for the whole file. */
    private Thing thing;

    public ManifestPage(Editor editor, String path, String text) {
        super(editor, path, text);
        map.setHands(this);
        open(map);
        editor.names(names -> beside(names.stream().filter(one -> one.matches("(?i).+\\.ya?ml") && !one.equals(name())).sorted().limit(MOST)
                .toList()));
    }

    private void beside(List<String> left) {
        if (left.isEmpty()) {
            if (!paths.isEmpty()) {
                again();
            }
            return;
        }
        String one = path.substring(0, path.lastIndexOf('/') + 1) + left.get(0);
        editor.read(one, got -> {
            if (!got.failed() && FileKind.of(one, got.text()) == FileKind.KUBERNETES && ManifestRead.of(List.of(got.text())).broken() == null) {
                paths.add(one);
                texts.add(got.text());
            }
            beside(left.subList(1, left.size()));
        });
    }

    @Override
    protected String read(String text) {
        List<String> all = new ArrayList<>(List.of(text));
        all.addAll(texts);
        List<String> from = new ArrayList<>(List.of(path));
        from.addAll(paths);
        Manifest next = ManifestRead.of(all);
        wrong = ManifestCheck.of(next, all);
        if (next.broken() != null && next.broken().file() == OWN) {
            return ManifestWords.said(wrong.get(0));
        }
        view = new View(next, OWN, from, wrong);
        thing = thing == null ? null : now(next, thing);
        return null;
    }

    /** The same object in what was read since: another name does not make it another one. */
    private static Thing now(Manifest next, Thing thing) {
        List<Thing> there = next.things().stream().filter(one -> one.where().file() == thing.where().file() && one.kind().equals(thing.kind()))
                .toList();
        return there.stream().filter(one -> one.name().equals(thing.name()) && one.space().equals(thing.space())).findFirst()
                .or(() -> there.stream().filter(one -> one.name().equals(thing.name())).findFirst())
                .or(() -> there.stream().filter(one -> one.where().document() == thing.where().document()).findFirst()).orElse(null);
    }

    @Override
    protected void draw() {
        map.show(view, thing);
        head();
        if (thing == null) {
            side.show(null, null, null);
        } else {
            side.now(thing);
        }
    }

    private void head() {
        title(thing == null ? name() : name() + " / " + ManifestWords.name(thing));
    }

    @Override
    protected boolean away() {
        return thing != null || side.moved();
    }

    @Override
    protected void retreat() {
        if (thing != null) {
            open(null, null, null);
        } else {
            side.usually();
        }
    }

    @Override
    protected PartRows<?> side() {
        return side;
    }

    // What is looked at

    @Override
    public View view() {
        return view;
    }

    @Override
    public void open(Thing thing, Part part, Object which) {
        rest();
        this.thing = thing;
        head();
        map.show(view, thing);
        side.show(thing, part, which);
    }

    @Override
    public void file(Part part) {
        open(null, part, null);
    }

    @Override
    public void text() {
        rest();
        editor.text(thing == null || thing.where().file() != OWN ? 0 : thing.where().line());
    }

    // What is changed

    @Override
    public boolean change(String key, Act act) {
        return rewrite(key, text -> {
            ManifestEdit pen = new ManifestEdit(view.all(), OWN, text);
            act.on(pen);
            return pen.text();
        });
    }

    @Override
    public void add(String text) {
        rest();
        int before = (int) view.all().things().stream().filter(view::mine).count();
        if (rewrite("", old -> ManifestEdit.with(old, text))) {
            List<Thing> mine = view.all().things().stream().filter(view::mine).toList();
            if (mine.size() > before) {
                open(mine.get(before), null, null);
            }
        }
    }

    @Override
    public void drop(Thing one) {
        rest();
        if (rewrite("", text -> ManifestEdit.without(text, one))) {
            open(null, null, null);
        }
    }

    @Override
    public void cure(Flaw flaw) {
        if (flaw.cure() != null) {
            rest();
            rewrite("", text -> {
                YamlPen pen = YamlPen.of(text);
                flaw.cure().on(pen);
                return pen.text();
            });
            return;
        }
        Thing its = flaw.thing();
        switch (flaw.kind()) {
            case NO_VERSION, NO_IMAGE -> open(its, Part.IMAGE, null);
            case SECRET, NO_KEY -> open(its, Part.VARIABLES, flaw.what());
            case NO_LIMIT -> open(its, Part.MEMORY, null);
            case NO_SERVICE, NO_PORT -> open(its, Part.RULES, null);
            case NOBODY -> open(its, Part.LEADS, null);
            case NO_TARGET -> open(its, Part.WAYS, null);
            default -> editor.text(flaw.line());
        }
    }

    @Override
    public void tags(String image, Consumer<List<String>> got, Consumer<String> missed) {
        Versions.some(image, got, missed);
    }

    // While it is written by hand

    @Override
    public Insight insight() {
        return this;
    }

    @Override
    public YamlLook look() {
        return YamlLook.KUBERNETES;
    }

    @Override
    public Ask ask(String text, int caret) {
        return ManifestHints.of(text, caret, view.all(), versions::get);
    }

    @Override
    public Said said(String text, int caret) {
        return ManifestHints.said(text, caret);
    }

    @Override
    public List<Fault> faults() {
        return wrong.stream().filter(one -> one.file() == OWN && one.line() > 0).map(one -> {
            String cure = ManifestWords.cure(one);
            return new Fault(one.line(), one.grave(), ManifestWords.said(one), cure == null ? "" : cure, () -> cure(one));
        }).toList();
    }

    @Override
    public Set<Integer> changed() {
        return lines();
    }

    @Override
    public void versions(String image, Runnable told) {
        Versions.all(image, found -> {
            versions.put(image, found);
            told.run();
        }, missed -> {
            versions.put(image, List.of());
            told.run();
        });
    }

    /** For the pictures: one of its objects, with one of its lines open. */
    public void look(String kind, String name, String part) {
        open(view.all().things().stream().filter(one -> one.kind().equals(kind) && one.name().equals(name)).findFirst().orElse(null),
                part.isEmpty() ? null : Part.valueOf(part), null);
    }
}
