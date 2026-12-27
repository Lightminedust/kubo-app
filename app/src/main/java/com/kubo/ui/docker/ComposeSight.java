package com.kubo.ui.docker;

import com.kubo.conf.LineDiff;
import com.kubo.docker.Book;
import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.docker.ComposeHints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.docker.Draft;
import com.kubo.model.docker.ComposeFile;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** What the workshop knows of one of its files while it is written by hand. */
public final class ComposeSight implements Insight {

    /** What is asked of whoever holds the files. */
    public interface Holder {
        Draft draft();

        /** What the files said the last time they could be read. */
        ComposeFile known();

        /** What is wrong with them as they are now. */
        List<Flaw> wrong();

        void cure(Flaw flaw);

        /** All the versions of an image. */
        void versions(String image, Consumer<List<String>> got, Consumer<String> missed);
    }

    private final Holder holder;
    private final int file;
    private final Map<String, List<String>> versions = new HashMap<>();

    public ComposeSight(Holder holder, int file) {
        this.holder = holder;
        this.file = file;
    }

    @Override
    public YamlLook look() {
        return YamlLook.COMPOSE;
    }

    @Override
    public Ask ask(String text, int caret) {
        return ComposeHints.compose(text, caret, holder.known(), holder.draft().values().keySet(), versions::get);
    }

    @Override
    public Said said(String text, int caret) {
        return ComposeHints.said(Book.compose(), text, caret);
    }

    @Override
    public List<Fault> faults() {
        return holder.wrong().stream().filter(one -> one.where().file() == file && one.where().line() > 0).map(one -> {
            String cure = BenchWords.cure(one);
            return new Fault(one.where().line(), one.grave(), BenchWords.said(one), cure == null ? "" : cure, () -> holder.cure(one));
        }).toList();
    }

    @Override
    public Set<Integer> changed() {
        String was = holder.draft().read().get(file).content();
        String now = holder.draft().text(file);
        Set<Integer> all = new HashSet<>();
        if (!was.equals(now)) {
            LineDiff.of(was, now).stream().filter(one -> one.change() == LineDiff.Change.IN).forEach(one -> all.add(one.number()));
        }
        return all;
    }

    @Override
    public void versions(String image, Runnable told) {
        holder.versions(image, found -> {
            versions.put(image, found);
            told.run();
        }, missed -> {
            versions.put(image, List.of());
            told.run();
        });
    }
}
