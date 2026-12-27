package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.Ends;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisTalk;
import com.kubo.databases.redis.Value;
import com.kubo.databases.redis.Value.Entries;
import com.kubo.databases.redis.Value.Entry;
import com.kubo.databases.redis.Value.Fields;
import com.kubo.databases.redis.Value.Items;
import com.kubo.databases.redis.Value.Members;
import com.kubo.databases.redis.Value.Pair;
import com.kubo.databases.redis.Value.Rank;
import com.kubo.databases.redis.Value.Ranks;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.drawn.PartRows;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;

/** What there is to know and to change of one key, or of all those that are called alike. */
final class KeySide extends PartRows<KeySide.Part> {

    enum Part {
        /** The field, the item or the member that was clicked. */
        ENTRY, WHO, HOLDS, SIZE, READ, ENDS, NAME, COPY, FILE, DELETE
    }

    private final Work work;
    private String kept = "";

    KeySide(Work work) {
        this.work = work;
    }

    /** @param kept how Redis keeps it inside */
    void show(String kept) {
        this.kept = kept;
        boolean entry = work.picked() != -1;
        show(work.key() == null ? List.of(Part.WHO, Part.HOLDS, Part.SIZE, Part.READ, Part.ENDS, Part.FILE, Part.DELETE)
                : List.of(Part.ENTRY, Part.HOLDS,
                Part.SIZE, Part.READ, Part.ENDS, Part.WHO, Part.NAME, Part.COPY, Part.FILE, Part.DELETE), entry ? Part.ENTRY : null);
    }

    /** Another entry was clicked. */
    void entry() {
        show(null, work.picked() == -1 ? null : Part.ENTRY);
        refresh();
    }

    private boolean one() {
        return work.key() != null;
    }

    private Key.Kind kind() {
        return one() ? work.key().kind() : work.family().kind();
    }

    @Override
    protected Told told(Part part) {
        return switch (part) {
            case ENTRY -> new Told(called(), work.picked() == Work.FRESH ? t("new") : work.picked() < 0 ? t("click one") : said(), "", rows());
            case WHO -> new Told(t("used by"), users(), "", true);
            case HOLDS -> new Told(t("holds"), StickMap.kind(kind()) + (kept.isEmpty() ? "" : "  ·  " + kept), "", true);
            case SIZE -> new Told(t("takes"), one() ? Figures.bytes(work.key().bytes()) : Figures.bytes(work.room().bytes(work.family())) + "  ·  "
                    + t("{0} % of the keys", Math.round(100.0 * work.room().bytes(work.family()) / Math.max(1, work.room().known()))), "", true);
            case READ -> {
                long idle = one() ? work.key().idle() : work.family().idle();
                yield new Told(t("last read"), idle < 5 ? t("now") : t("{0} ago", DataWords.lasts(idle)), idle > 30 * 86_400L ? WARN : "", idle >= 0);
            }
            case ENDS -> new Told(Words.context("redis", "ends"), ends(), "", true);
            case NAME -> new Told(t("name"), work.key().name(), "", true);
            case COPY -> new Told(Words.context("data", "copy"), "", "", true);
            case FILE -> new Told(t("in a file"), "json", "", true);
            case DELETE -> new Told(t("delete"), one() ? "" : DataWords.keys(work.room().many(work.family())), "", true);
        };
    }

    private boolean rows() {
        return switch (kind()) {
            case HASH, LIST, SET, RANKED, STREAM -> true;
            default -> false;
        };
    }

    private String called() {
        return switch (kind()) {
            case HASH -> t("field");
            case LIST -> t("item");
            case STREAM -> t("entry");
            default -> t("member");
        };
    }

    private String said() {
        int at = work.picked();
        return switch (work.value()) {
            case Fields its when at < its.all().size() -> Value.shown(its.all().get(at).name());
            case Items its when at < its.all().size() -> String.valueOf(its.from() + at);
            case Members its when at < its.all().size() -> Value.shown(its.all().get(at));
            case Ranks its when at < its.all().size() -> Value.shown(its.all().get(at).member());
            case Entries its when at < its.all().size() -> its.all().get(at).id();
            default -> "";
        };
    }

    private String users() {
        LivePlan heard = work.heard();
        if (heard == null) {
            return t("nobody listened yet");
        }
        List<LivePlan.Tie> all = heard.of(work.family().pattern());
        return all.isEmpty() ? t("nobody, in {0} s", Math.round(heard.lasted()))
                : String.join(", ", all.stream().map(LivePlan.Tie::who).distinct().toList());
    }

    private String ends() {
        if (one()) {
            return work.key().stays() ? t("never") : t("in {0}", DataWords.lasts(work.key().left() / 1000));
        }
        long leaving = work.family().leaving();
        return leaving == 0 ? t("never") : leaving == work.family().keys().size() ? t("in about {0}", DataWords.lasts(work.family().left() / 1000))
                : t("{0} of {1} end", DataWords.brief(leaving), DataWords.brief(work.family().keys().size()));
    }

    @Override
    protected Node last() {
        return null;
    }

    @Override
    protected void rest() {
        // Nothing is changed while it is typed: each change has its own word.
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case ENTRY -> work.picked() == -1 ? List.of() : entryRows();
            case WHO -> who();
            case HOLDS, SIZE, READ -> List.of();
            case ENDS -> times();
            case NAME -> List.of(created(work.key().name(), "key.name", "(?s).+", t("rename"), work::rename));
            case COPY -> List.of(created(work.key().name() + ":copy", "key.copy", "(?s).+", Words.context("verb", "copy"), work::copy));
            case FILE -> List.of(line(Sheet.link(t("save on this computer"), work::export)));
            case DELETE -> List.of(line(chip(one() ? t("delete it") : t("delete {0}", DataWords.keys(work.room().many(work.family()))),
                    com.kubo.ui.FineSigns.FAULT, 0,
                    work::delete)));
        };
    }

    private List<Node> who() {
        LivePlan heard = work.heard();
        List<Node> all = new ArrayList<>();
        if (heard != null) {
            for (LivePlan.Tie tie : heard.of(work.family().pattern())) {
                all.add(line(title(tie.who()), quiet(t("{0} read, {1} written", tie.reads(), tie.writes()))));
            }
        }
        all.add(line(Sheet.link(t("listen for 10 s"), work::listen)));
        return all;
    }

    private List<Node> times() {
        long now = one() ? work.key().stays() ? 0 : -1 : work.family().leaving() == 0 ? 0 : -1;
        Segments<Long> usual = new Segments<>(List.of(new Cell<>(3_600L, t("1 h")), new Cell<>(86_400L, t("1 day")),
                new Cell<>(604_800L, t("7 days")),
                new Cell<>(0L, t("never"))), now, 4, work::ends);
        return List.of(usual, created("90 s, 15 min, 2 h, 3 d", "key.ends", ".*\\d.*", t("set it"), typed -> {
            long seconds = Ends.read(typed);
            if (seconds > 0) {
                work.ends(seconds);
            }
        }));
    }

    // One of the entries

    private static byte[] utf(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    private TextArea typed(String id, byte[] bytes) {
        String text = Value.text(bytes);
        String shown = text == null ? Value.shown(bytes) : text;
        TextArea area = area(id, shown, (int) Math.min(12, shown.chars().filter(one -> one == '\n').count() + 1 + shown.length() / 44), null);
        area.setWrapText(true);
        // What is no text would not come back as it was.
        area.setEditable(text != null);
        return area;
    }

    private TextArea more(String prompt) {
        TextArea area = area("entry.new", "", 3, null);
        area.setPromptText(prompt);
        area.setWrapText(true);
        return area;
    }

    private Node acts(Button save, Runnable delete) {
        return delete == null ? line(gap(), save) : line(Sheet.link(t("delete"), delete), gap(), save);
    }

    private static Button save(String word, Runnable act) {
        return chip(word, MapSigns.GREEN, 0, act);
    }

    private List<Node> entryRows() {
        byte[] key = work.key().raw();
        int at = work.picked();
        boolean fresh = at == Work.FRESH;
        return switch (work.value()) {
            case Fields its -> field(key, fresh || at >= its.all().size() ? null : its.all().get(at), at);
            case Items its -> item(key, its, fresh || at >= its.all().size() ? null : its.all().get(at), at);
            case Members its -> member(key, fresh || at >= its.all().size() ? null : its.all().get(at), at);
            case Ranks its -> rank(key, fresh || at >= its.all().size() ? null : its.all().get(at), at);
            case Entries its -> entry(key, fresh || at >= its.all().size() ? null : its.all().get(at));
            default -> List.of();
        };
    }

    private List<Node> field(byte[] key, Pair its, int at) {
        if (its == null) {
            TextField name = field("entry.name", "", t("name"), 0, null);
            TextArea value = more(t("value"));
            return List.of(line(name), value, acts(save(t("add it"), () -> {
                wrong(name, name.getText().isEmpty());
                if (!name.getText().isEmpty()) {
                    work.change(Words.context("redis", "{0} added", name.getText()),
                            List.of(RedisTalk.about("HSET", key, name.getText(), value.getText())), -1);
                }
            }), null));
        }
        TextArea value = typed("entry.value", its.value());
        String name = Value.shown(its.name());
        return List.of(value, acts(save(t("save"), () -> work.change(t("{0} changed", name),
                List.of(RedisTalk.about("HSET", key, its.name(), utf(value.getText()))), at)),
                () -> work.change(t("{0} deleted", name), List.of(RedisTalk.about("HDEL", key, (Object) its.name())), -1)));
    }

    private List<Node> item(byte[] key, Items all, byte[] its, int at) {
        if (its == null) {
            TextArea value = more(t("value"));
            Button head = save(t("at the head"), () -> work.change(t("1 item added"), List.of(RedisTalk.about("LPUSH", key, value.getText())), -1));
            Button tail = save(t("at the tail"), () -> work.change(t("1 item added"), List.of(RedisTalk.about("RPUSH", key, value.getText())), -1));
            return List.of(value, line(gap(), head, tail));
        }
        TextArea value = typed("entry.value", its);
        long place = all.from() + at;
        // An item has no name: it is marked, then taken out by its mark, in one go.
        byte[] mark = utf("kubo:gone:" + System.nanoTime());
        return List.of(value, acts(save(t("save"), () -> work.change(t("item {0} changed", place),
                List.of(RedisTalk.about("LSET", key, place, utf(value.getText()))), at)),
                () -> work.change(t("item {0} deleted", place), List.of(RedisTalk.about("LSET", key, place, mark),
                RedisTalk.about("LREM", key, 1, mark)), -1)));
    }

    private List<Node> member(byte[] key, byte[] its, int at) {
        if (its == null) {
            TextArea value = more(t("one on each line"));
            return List.of(value, acts(save(t("add it"), () -> {
                Object[] all = Arrays.stream(value.getText().split("\\R")).filter(one -> !one.isEmpty()).toArray();
                if (all.length > 0) {
                    work.change(all.length == 1 ? Words.context("redis", "{0} added", all[0]) : t("{0} members added", all.length),
                            List.of(RedisTalk.about("SADD", key, all)), -1);
                }
            }), null));
        }
        TextArea value = typed("entry.value", its);
        String name = Value.shown(its);
        return List.of(value, acts(save(t("save"), () -> work.change(t("{0} changed", name), List.of(RedisTalk.about("SREM", key, (Object) its),
                RedisTalk.about("SADD", key, value.getText())), -1)), () -> work.change(t("{0} deleted", name),
                List.of(RedisTalk.about("SREM", key, (Object) its)), -1)));
    }

    private List<Node> rank(byte[] key, Rank its, int at) {
        TextField score = field("entry.score", its == null ? "" : RedisTalk.figure(its.score()), "0", 110, null);
        TextArea value = its == null ? more(t("member")) : typed("entry.value", its.member());
        String name = its == null ? "" : Value.shown(its.member());
        Runnable save = () -> {
            String typed = score.getText().strip().replace(',', '.');
            boolean right = typed.matches("[+-]?(\\d+(\\.\\d+)?([eE][+-]?\\d+)?|inf)");
            wrong(score, !right);
            if (!right || value.getText().isEmpty()) {
                return;
            }
            byte[] member = its != null && !value.isEditable() ? its.member() : utf(value.getText());
            List<List<byte[]>> all = new ArrayList<>();
            if (its != null && !Arrays.equals(member, its.member())) {
                all.add(RedisTalk.about("ZREM", key, (Object) its.member()));
            }
            all.add(RedisTalk.about("ZADD", key, typed, member));
            work.change(its == null ? Words.context("redis", "{0} added", value.getText()) : t("{0} changed", name), all, -1);
        };
        Node line = line(title(t("score")), score);
        return its == null ? List.of(line, value, acts(save(t("add it"), save), null)) : List.of(line, value, acts(save(t("save"), save),
                () -> work.change(t("{0} deleted", name), List.of(RedisTalk.about("ZREM", key, (Object) its.member())), -1)));
    }

    private List<Node> entry(byte[] key, Entry its) {
        if (its == null) {
            TextArea value = more(t("a name and its value on each line"));
            return List.of(value, acts(save(t("add it"), () -> {
                List<Object> all = new ArrayList<>(List.of("*"));
                for (String line : value.getText().split("\\R")) {
                    String[] pair = line.strip().split("\\s*[:=]\\s*|\\s+", 2);
                    if (pair.length == 2) {
                        all.addAll(List.of(pair[0], pair[1]));
                    }
                }
                if (all.size() > 1) {
                    work.change(t("1 entry added"), List.of(RedisTalk.about("XADD", key, all.toArray())), -1);
                }
            }), null));
        }
        List<Node> nodes = new ArrayList<>();
        for (Pair pair : its.fields()) {
            TextArea value = typed("entry." + Value.shown(pair.name()), pair.value());
            // What was added to a stream never changes.
            value.setEditable(false);
            nodes.add(quiet(Value.shown(pair.name())));
            nodes.add(value);
        }
        nodes.add(line(Sheet.link(t("delete"), () -> work.change(t("1 entry deleted"), List.of(RedisTalk.about("XDEL", key, its.id())), -1))));
        return nodes;
    }
}
