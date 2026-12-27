package com.kubo.ui.databases.sql;

import com.kubo.databases.Db.Engine;
import com.kubo.databases.sql.Scheme;
import com.kubo.databases.sql.SqlHints;
import com.kubo.databases.sql.SqlHints.Wrong;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.i18n.Words;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** What Kubo knows of the queries that are being written. */
public final class SqlInsight implements Insight {

    private final Engine engine;
    private final Supplier<Scheme> scheme;
    /** Gets what is wrong and is to be put right in its place. */
    private final Consumer<Wrong> cure;
    private List<Fault> faults = List.of();
    private List<Wrong> refused = List.of();

    public SqlInsight(Engine engine, Supplier<Scheme> scheme, Consumer<Wrong> cure) {
        this.engine = engine;
        this.scheme = scheme;
        this.cure = cure;
    }

    /** @param refused what the database itself said of it, null when it said nothing yet */
    public void read(String text, Wrong refused) {
        List<Wrong> all = new ArrayList<>();
        if (refused != null) {
            all.add(refused);
        }
        this.refused = List.copyOf(all);
        for (Wrong one : SqlHints.wrong(engine, scheme.get(), text)) {
            if (refused == null || one.line() != refused.line()) {
                all.add(one);
            }
        }
        faults = all.stream().map(one -> new Fault(one.line(), one.grave(), one.words(),
                one.instead().isEmpty() ? "" : Words.t("{0}, put it", one.instead()), () ->
                cure.accept(one))).toList();
    }

    boolean refused() {
        return !refused.isEmpty();
    }

    @Override
    public YamlLook look() {
        return engine == Engine.POSTGRES ? YamlLook.POSTGRES : YamlLook.MYSQL;
    }

    @Override
    public Ask ask(String text, int caret) {
        return SqlHints.ask(engine, scheme.get(), text, caret);
    }

    @Override
    public Said said(String text, int caret) {
        return SqlHints.said(engine, scheme.get(), text, caret);
    }

    @Override
    public List<Fault> faults() {
        return faults;
    }
}
