package com.kubo.ui.databases.mongo;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.mongo.MongoHints;
import com.kubo.databases.mongo.MongoHints.About;
import com.kubo.databases.mongo.MongoHints.Wrong;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** What Kubo knows of the document, or the commands, that are being written. */
final class MongoInsight implements Insight {

    private final Supplier<About> about;
    private final Consumer<Wrong> cure;
    private List<Fault> faults = List.of();

    MongoInsight(Supplier<About> about, Consumer<Wrong> cure) {
        this.about = about;
        this.cure = cure;
    }

    /** @param refused what the server said of it, null when it said nothing yet */
    void read(String text, Wrong refused) {
        List<Wrong> all = new ArrayList<>();
        if (refused != null) {
            all.add(refused);
        }
        MongoHints.wrong(about.get(), text).stream().filter(one -> refused == null || one.line() != refused.line()).forEach(all::add);
        faults = all.stream().map(one -> new Fault(one.line(), one.grave(), one.words(), one.instead().isEmpty() ? "" : t("{0}, put it",
                one.instead()), () -> cure.accept(one))).toList();
    }

    boolean grave() {
        return faults.stream().anyMatch(Fault::grave);
    }

    @Override
    public YamlLook look() {
        return YamlLook.MONGO;
    }

    @Override
    public Ask ask(String text, int caret) {
        return MongoHints.ask(about.get(), text, caret);
    }

    @Override
    public Said said(String text, int caret) {
        return MongoHints.said(text, caret);
    }

    @Override
    public List<Fault> faults() {
        return faults;
    }
}
