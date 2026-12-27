package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeRead;
import com.kubo.docker.Draft;
import com.kubo.docker.EngineFile;
import com.kubo.docker.FileKind;
import com.kubo.docker.Jobs;
import com.kubo.docker.Registry;
import com.kubo.docker.Shelf;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.Yard;
import com.kubo.model.files.FileText;
import com.kubo.ui.drawn.Versions;
import com.kubo.ui.files.FilePage;
import com.kubo.ui.files.Insight;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javafx.scene.Node;
import javafx.scene.layout.StackPane;

/**
 * The workshop of a Compose file in the editor of files. It works on the text the editor holds, and on what Compose reads with it:
 * the file it completes or that completes it, and their .env.
 */
final class ComposePage implements FilePage, Bench.Host {

    private final Editor editor;
    private final String path;
    private final String folder;
    private final StackPane node = new StackPane();
    /** What was read of the server beside the file, by its path. */
    private final Map<String, FileText> read = new HashMap<>();
    /** The place of the file among those Compose reads. */
    private int own;
    private Bench bench;
    private Insight insight;
    /** What Docker does with a log nobody says anything of. */
    private ComposeFile.Log usual;

    ComposePage(Editor editor, String path, String text) {
        this.editor = editor;
        this.path = path;
        folder = path.substring(0, Math.max(0, path.lastIndexOf('/')));
        made(List.of(new Jobs.Text(path, text)), new Jobs.Text(folder + "/.env", null), false);
        editor.names(names -> beside(names, text));
        editor.read(EngineFile.PATH, got -> {
            usual = got.failed() ? null : EngineFile.of(got.text()).log();
            bench.usual(usual);
        });
    }

    private void made(List<Jobs.Text> files, Jobs.Text env, boolean shut) {
        own = files.stream().map(Jobs.Text::path).toList().indexOf(path);
        String name = folder.substring(folder.lastIndexOf('/') + 1);
        bench = new Bench(this, name.isEmpty() ? path : name, new Draft(files, env, shut).usual(usual));
        insight = new ComposeSight(bench, own);
        node.getChildren().setAll(bench);
    }

    /** What Compose reads with the file is read too: a name it gives is no mistake because another file holds it. */
    private void beside(List<String> names, String text) {
        ComposeFile file = ComposeRead.of(text, Map.of());
        boolean whole = file.services().stream().noneMatch(one -> one.image().isEmpty() && one.build().isEmpty());
        List<String> all = new ArrayList<>(FileKind.with(path.substring(path.lastIndexOf('/') + 1), whole, names).stream()
                .map(one -> folder + "/" + one).toList());
        if (names.contains(".env")) {
            all.add(folder + "/.env");
        }
        all.remove(path);
        next(all, text);
    }

    private void next(List<String> left, String text) {
        if (!left.isEmpty()) {
            String one = left.get(0);
            editor.read(one, got -> {
                read.put(one, got);
                next(left.subList(1, left.size()), text);
            });
            return;
        }
        if (read.isEmpty()) {
            return;
        }
        String env = folder + "/.env";
        List<Jobs.Text> files = new ArrayList<>();
        read.forEach((its, got) -> {
            if (!its.equals(env) && !got.failed()) {
                files.add(new Jobs.Text(its, got.text()));
            }
        });
        // The one that completes the others comes after them.
        files.add(files.stream().anyMatch(one -> one.path().contains(".override.")) ? 0 : files.size(), new Jobs.Text(path, text));
        FileText its = read.get(env);
        String now = bench.draft().text(own);
        made(files, new Jobs.Text(env, its == null || its.failed() ? null : its.text()), its != null && its.failed());
        // Somebody may have typed while they were read.
        bench.outside(own, now);
        editor.changed();
    }

    // For the editor

    @Override
    public Node node() {
        return node;
    }

    @Override
    public Insight insight() {
        return insight;
    }

    @Override
    public boolean back() {
        return bench.back();
    }

    @Override
    public void text(String text) {
        bench.outside(own, text);
    }

    @Override
    public List<Beside> beside() {
        return bench.draft().written().stream().filter(one -> !one.path().equals(path))
                .map(one -> new Beside(one.path(), one.content(), read.get(one.path()), one.path().endsWith("/.env"))).toList();
    }

    @Override
    public void written(FileText now) {
        read.put(now.path(), now);
        bench.draft().kept(now.path());
    }

    @Override
    public void saved() {
        bench.kept();
    }

    // For the workshop

    @Override
    public Yard yard() {
        return Yard.EMPTY;
    }

    @Override
    public Map<String, String> newer(Draft draft) {
        return Map.of();
    }

    @Override
    public double[] busy(String service) {
        return new double[0];
    }

    @Override
    public void tags(String image, Consumer<List<String>> got, Consumer<String> missed) {
        Versions.some(image, got, missed);
    }

    @Override
    public void versions(String image, Consumer<List<String>> got, Consumer<String> missed) {
        Versions.all(image, got, missed);
    }

    @Override
    public void add(Bench bench) {
        editor.show(new AddSheet(bench, (image, got, missed) -> Versions.ask(() -> new Shelf(new Registry()).inside(image), got, missed),
                editor::hide));
    }

    @Override
    public Bench.Texts texts() {
        return (file, line) -> {
            if (file == own) {
                editor.text(line);
            } else {
                bench.tell(t("told in {0}", bench.draft().paths().get(file)));
            }
        };
    }

    @Override
    public String outside() {
        return editor.docker(folder) == null ? null : t("in docker");
    }

    @Override
    public void leave() {
        editor.docker(folder).run();
    }

    @Override
    public boolean locked() {
        return !editor.writable();
    }

    @Override
    public String verb() {
        return t("save");
    }

    @Override
    public void changed(Draft draft) {
        editor.write(draft.text(own));
        editor.changed();
    }

    @Override
    public void apply(Bench bench) {
        editor.save();
    }

    @Override
    public void out() {
        editor.text(0);
    }
}
