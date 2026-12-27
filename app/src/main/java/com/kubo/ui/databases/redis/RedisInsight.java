package com.kubo.ui.databases.redis;

import com.kubo.databases.redis.RedisLines;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Said;
import com.kubo.ui.files.Insight;
import com.kubo.ui.files.YamlLook;
import java.util.List;
import java.util.function.Function;

/** What Kubo knows of the commands that are being written, with the names of the keys that are there. */
final class RedisInsight implements Insight {

    private final Function<String, List<String>> keys;
    private final Function<String, List<String>> fields;
    private List<Fault> faults = List.of();

    RedisInsight(Function<String, List<String>> keys, Function<String, List<String>> fields) {
        this.keys = keys;
        this.fields = fields;
    }

    void read(String text) {
        faults = RedisLines.wrong(text).stream().map(one -> new Fault(one.line(), one.grave(), one.words(), "", null)).toList();
    }

    @Override
    public YamlLook look() {
        return YamlLook.REDIS;
    }

    @Override
    public Ask ask(String text, int caret) {
        return RedisLines.ask(text, caret, keys, fields);
    }

    @Override
    public Said said(String text, int caret) {
        return RedisLines.said(text, caret);
    }

    @Override
    public List<Fault> faults() {
        return faults;
    }
}
