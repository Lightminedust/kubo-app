package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.RedisFacts;
import com.kubo.databases.redis.RedisWish.Rhythm;
import com.kubo.databases.redis.RedisWish;
import com.kubo.i18n.Words;
import com.kubo.ui.Figures;
import com.kubo.ui.Sheet.Cell;
import com.kubo.ui.Sheet.Segments;
import com.kubo.ui.Sheet;
import com.kubo.ui.databases.DataWords;
import com.kubo.ui.drawn.PartRows;
import com.kubo.ui.drawn.RibSlider;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import javafx.scene.Node;
import javafx.scene.control.TextField;

/** All that can be set of a Redis, one line for each. */
final class SetSide extends PartRows<SetSide.Part> {

    enum Part { LIMIT, FULL, COPIES, JOURNAL, PASSWORD, PEOPLE, SLOW, OTHERS }

    interface Set {
        Room room();

        RedisWish wish();

        /** @param key what is changed: the same one again takes the place of the change before */
        void set(String key, UnaryOperator<RedisWish> act);

        void rest();

        void clip(String text);
    }

    private static final List<String> POLICIES = List.of("noeviction", "allkeys-lru", "allkeys-lfu", "volatile-ttl", "volatile-lru", "volatile-lfu",
            "allkeys-random",
            "volatile-random");
    private static final List<String> TOLD = List.of("maxmemory", "maxmemory-policy", "save", "appendonly", "appendfsync", "maxclients", "timeout",
            "slowlog-log-slower-than", "requirepass", "databases");

    private final Set work;
    private String looked = "";

    SetSide(Set work) {
        this.work = work;
    }

    void show(Part part) {
        boolean first = empty();
        show(first ? List.of(Part.values()) : null, part != null || !first ? part : usual());
    }

    @Override
    protected Part usual() {
        return Part.LIMIT;
    }

    private RedisWish wish() {
        return work.wish();
    }

    @Override
    protected Told told(Part part) {
        RedisWish its = wish();
        return switch (part) {
            case LIMIT -> new Told(t("memory"), its.figure("maxmemory") > 0 ? t("{0} at most", Figures.bytes(its.figure("maxmemory")))
                    : t("no limit"),
                    its.figure("maxmemory") > 0 ? "" : WARN, true);
            case FULL -> new Told(t("once full"), DataWords.full(its.get("maxmemory-policy")), "", true);
            case COPIES -> new Told(Words.context("redis", "copies"), its.rhythm().isEmpty() ? t("never") : its.rhythm().size() == 1 ? t("after {0}",
                    DataWords.lasts(its.rhythm().get(0).seconds())) : t("{0} rhythms", its.rhythm().size()), its.forgetful() ? WARN : "", true);
            case JOURNAL -> new Told(t("journal"), !its.journal() ? t("no") : its.get("appendfsync").equals("always") ? t("at once")
                    : its.get("appendfsync")
                    .equals("no") ? t("when the server wants") : t("every second"), "", true);
            case PASSWORD -> new Told(t("password"), its.changed("requirepass") ? its.get("requirepass").isEmpty() ? t("no more") : t("a new one")
                    : work.room().facts().locked() ? t("there is one") : t("none"), "", true);
            case PEOPLE -> new Told(t("connections"), t("{0} at most", DataWords.many(its.figure("maxclients"))), "", true);
            case SLOW -> new Told(t("slow"), its.figure("slowlog-log-slower-than") < 0 ? t("not noted") : t("noted past {0} ms",
                    its.figure("slowlog-log-slower-than") / 1000.0), "", its.knows("slowlog-log-slower-than"));
            case OTHERS -> new Told(t("others"), String.valueOf(others().size()), "", true);
        };
    }

    private List<String> others() {
        return new TreeSet<>(work.room().facts().settings().keySet()).stream().filter(one -> !TOLD.contains(one)).toList();
    }

    @Override
    protected Node last() {
        return null;
    }

    @Override
    protected void rest() {
        work.rest();
    }

    @Override
    protected void forget() {
        looked = "";
    }

    private void once(String name, String value) {
        once(() -> {
            work.set("", wish -> wish.with(name, value));
            return true;
        });
    }

    @Override
    protected List<Node> inside(Part part) {
        return switch (part) {
            case LIMIT -> limit();
            case FULL -> List.of(new Segments<>(POLICIES.stream().map(one -> new Cell<>(one, one, DataWords.full(one))).toList(),
                    wish().get("maxmemory-policy"), 2,
                    value -> once("maxmemory-policy", value)));
            case COPIES -> copies();
            case JOURNAL -> List.of(new Segments<>(List.of(new Cell<>("", t("no")),
                    new Cell<>("everysec", t("every second"), t("one second at most is lost")),
                    new Cell<>("always", t("at once"), t("nothing is lost, and it is slower"))), !wish().journal() ? "" : wish().get("appendfsync"),
                            3, value -> once(() -> {
                work.set("", wish -> value.isEmpty() ? wish.with("appendonly", "no") : wish.with("appendonly", "yes").with("appendfsync", value));
                return true;
            })));
            case PASSWORD -> password();
            case PEOPLE -> people();
            case SLOW -> List.of(new Segments<>(List.of(new Cell<>("1000", "1 ms"), new Cell<>("10000", "10 ms"), new Cell<>("100000", "100 ms"),
                    new Cell<>("-1", t("never"))), wish().get("slowlog-log-slower-than"), 4, value -> once("slowlog-log-slower-than", value)));
            case OTHERS -> othersToo();
        };
    }

    private List<Node> limit() {
        RedisFacts facts = work.room().facts();
        long server = facts.figure("total_system_memory");
        List<Double> steps = new ArrayList<>();
        for (long size = 64L << 20; size < server; size *= 2) {
            // Less than it holds already would throw keys away at once.
            if (size >= facts.used()) {
                steps.add((double) size);
            }
            if (size >= 1L << 30 && size * 3 / 2 < server && size * 3 / 2 >= facts.used()) {
                steps.add(size * 1.5);
            }
        }
        List<Node> nodes = new ArrayList<>();
        long now = wish().figure("maxmemory");
        nodes.add(new RibSlider(steps, now, facts.used(), size -> size <= 0 ? t("no limit") : Figures.bytes((long) size), size ->
                work.set("maxmemory", wish -> wish.with("maxmemory", String.valueOf((long) size)))));
        TextField field = field("limit", now > 0 ? now % (1L << 20) == 0 ? (now >> 20) + " MB" : Figures.bytes(now) : "", "256 MB", 110, null);
        field.textProperty().addListener((observable, before, text) -> {
            long size = text.isBlank() ? 0 : RedisWish.size(text);
            wrong(field, size < 0);
            if (size >= 0) {
                work.set("maxmemory", wish -> wish.with("maxmemory", String.valueOf(size)));
            }
        });
        nodes.add(line(title(t("at most")), field));
        return nodes;
    }

    private List<Node> copies() {
        List<Node> nodes = new ArrayList<>();
        String now = String.join(" ", wish().rhythm().stream().map(one -> one.seconds() + " " + one.changes()).toList());
        String usual = "3600 1 300 100 60 10000";
        List<Cell<String>> cells = new ArrayList<>(List.of(new Cell<>("", t("never")), new Cell<>("3600 1", t("every hour")),
                new Cell<>("300 1", t("every 5 min")),
                new Cell<>(usual, t("as usual"))));
        nodes.add(new Segments<>(cells, now, 2, value -> once("save", value)));
        List<Rhythm> all = wish().rhythm();
        for (int i = 0; i < all.size(); i++) {
            int at = i;
            TextField seconds = field("save.s" + i, String.valueOf(all.get(i).seconds()), "300", 70, null);
            TextField changes = field("save.c" + i, String.valueOf(all.get(i).changes()), "1", 70, null);
            Runnable typed = () -> {
                int s = number(seconds.getText(), 10_000_000);
                int c = number(changes.getText(), 100_000_000);
                wrong(seconds, s <= 0);
                wrong(changes, c <= 0);
                if (s > 0 && c > 0) {
                    List<Rhythm> next = new ArrayList<>(wish().rhythm());
                    if (at < next.size()) {
                        next.set(at, new Rhythm(s, c));
                        work.set("save", wish -> wish.with("save", said(next)));
                    }
                }
            };
            seconds.textProperty().addListener((observable, before, text) -> typed.run());
            changes.textProperty().addListener((observable, before, text) -> typed.run());
            nodes.add(line(quiet(t("after")), seconds, quiet(t("s, if")), changes, quiet(t("changes")), gap(), cross(() -> {
                List<Rhythm> next = new ArrayList<>(wish().rhythm());
                next.remove(at);
                once("save", said(next));
            })));
        }
        nodes.add(more(t("one more"), () -> {
            List<Rhythm> next = new ArrayList<>(wish().rhythm());
            next.add(new Rhythm(900, 1));
            once("save", said(next));
        }));
        return nodes;
    }

    private static String said(List<Rhythm> all) {
        return String.join(" ", all.stream().map(one -> one.seconds() + " " + one.changes()).toList());
    }

    private List<Node> password() {
        List<Node> nodes = new ArrayList<>();
        String now = wish().changed("requirepass") ? wish().get("requirepass") : "";
        nodes.add(line(value("password", "requirepass", now, !now.isEmpty(), t("a new password"), text ->
                work.set("requirepass", wish -> text.isEmpty()
                ? wish.without("requirepass") : wish.with("requirepass", text)))));
        List<Node> acts = new ArrayList<>(List.of(Sheet.link(Words.context("redis", "make one"), () -> once("requirepass", made()))));
        if (!now.isEmpty()) {
            acts.add(Sheet.link(com.kubo.i18n.Words.context("verb", "copy"), () -> work.clip(now)));
        }
        if (work.room().facts().locked()) {
            acts.add(Sheet.link(t("no password any more"), () -> once("requirepass", "")));
        }
        nodes.add(line(acts.toArray(new Node[0])));
        List<String> callers = work.room().callers().stream().map(DataWords::who).distinct().toList();
        if (wish().changed("requirepass") && !callers.isEmpty()) {
            Node told = fault(t("{0} will need it too", String.join(", ", callers)), false, "", () -> { });
            nodes.add(told);
        }
        return nodes;
    }

    private static String made() {
        String letters = "abcdefghijkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder all = new StringBuilder();
        for (int i = 0; i < 32; i++) {
            all.append(letters.charAt(random.nextInt(letters.length())));
        }
        return all.toString();
    }

    private List<Node> people() {
        TextField most = field("people", wish().get("maxclients"), "10000", 90, null);
        most.textProperty().addListener((observable, before, text) -> {
            int many = number(text, 1_000_000);
            wrong(most, many <= 0);
            if (many > 0) {
                work.set("maxclients", wish -> wish.with("maxclients", String.valueOf(many)));
            }
        });
        return List.of(line(title(t("at most")), most), quiet(t("one that says nothing is let go after")),
                new Segments<>(List.of(new Cell<>("0", t("never")),
                new Cell<>("300", t("5 min")), new Cell<>("3600", t("1 h"))), wish().get("timeout"), 3, value -> once("timeout", value)));
    }

    private List<Node> othersToo() {
        List<Node> nodes = new ArrayList<>();
        TextField find = field("find", looked, t("find a setting"), 0, null);
        nodes.add(line(find));
        javafx.scene.layout.VBox found = new javafx.scene.layout.VBox(6);
        Runnable fill = () -> {
            found.getChildren().clear();
            for (String one : others().stream().filter(its -> looked.isEmpty() ? wish().changed(its) : its.contains(looked)).limit(12).toList()) {
                TextField value = field("other." + one, wish().get(one), "", 120, text -> work.set(one, wish -> wish.with(one, text.strip())));
                javafx.scene.control.Label name = quiet(one);
                name.setMinWidth(0);
                found.getChildren().add(line(name, gap(), value));
            }
        };
        find.textProperty().addListener((observable, before, text) -> {
            looked = text.strip().toLowerCase(java.util.Locale.ROOT);
            fill.run();
        });
        fill.run();
        nodes.add(found);
        return nodes;
    }
}
