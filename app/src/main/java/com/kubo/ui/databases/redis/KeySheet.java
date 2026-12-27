package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.databases.redis.Ends;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisTalk;
import com.kubo.databases.redis.Value;
import com.kubo.databases.redis.Value.Entry;
import com.kubo.databases.redis.Value.Pair;
import com.kubo.databases.redis.Value.Rank;
import com.kubo.ui.Sheet;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import javafx.application.Platform;
import javafx.scene.control.TextArea;

/** A key that is not there yet: its name, what it holds, and how long it stays. */
final class KeySheet extends Sheet {

    private final Field name;
    private final Field ends = Field.text(null, t("never, or 2 h, 3 d"), "");
    private final TextArea holds = new TextArea();
    private final Segments<Key.Kind> kind;
    private final BiConsumer<String, List<List<byte[]>>> make;

    /**
     * @param before how the others are called, for one of the same family
     * @param json   whether this Redis knows documents
     * @param make   its name, and what makes it
     */
    KeySheet(String before, Key.Kind usual, boolean json, Runnable close, BiConsumer<String, List<List<byte[]>>> make) {
        super(t("new key"), close);
        this.make = make;
        name = Field.text(null, "session:42", before.contains("*") ? before.substring(0, before.indexOf('*')) : before);
        section(t("name"), name);
        List<Cell<Key.Kind>> cells = new ArrayList<>();
        for (Key.Kind one : List.of(Key.Kind.TEXT, Key.Kind.HASH, Key.Kind.LIST, Key.Kind.SET, Key.Kind.RANKED, Key.Kind.STREAM)) {
            cells.add(new Cell<>(one, StickMap.kind(one)));
        }
        if (json) {
            cells.add(new Cell<>(Key.Kind.JSON, "json"));
        }
        kind = new Segments<>(cells, usual == Key.Kind.OTHER || usual == Key.Kind.JSON && !json ? Key.Kind.TEXT : usual, 4, value -> prompt());
        section(t("holds"), kind);
        holds.getStyleClass().add("kfield");
        holds.setPrefRowCount(6);
        section(t("with"), holds);
        section(t("ends in"), ends);
        primary(t("create"), this::go);
        prompt();
        Platform.runLater(() -> {
            name.input().requestFocus();
            name.input().end();
        });
    }

    private void prompt() {
        holds.setPromptText(switch (kind.chosen()) {
            case HASH -> "name = Nell\nplan = pro";
            case LIST, SET -> t("one on each line");
            case RANKED -> "120 nell\n96 alex";
            case STREAM -> "order = 8801\ntotal = 42";
            case JSON -> "{\"name\": \"Nell\"}";
            default -> t("value");
        });
    }

    private void go() {
        String called = name.text().strip();
        String typed = ends.text().strip();
        long seconds = typed.isEmpty() ? 0 : Ends.read(typed);
        if (called.isEmpty()) {
            name.say(t("it needs a name"), false);
            return;
        }
        if (seconds < 0) {
            ends.say(t("90 s, 15 min, 2 h or 3 d"), false);
            return;
        }
        Value value;
        try {
            value = read(kind.chosen(), holds.getText());
        } catch (IllegalArgumentException wrong) {
            say(Tone.PROBLEM, wrong.getMessage());
            return;
        }
        byte[] key = called.getBytes(StandardCharsets.UTF_8);
        List<List<byte[]>> all = new ArrayList<>(RedisTalk.making(key, value));
        if (seconds > 0) {
            all.add(RedisTalk.about("EXPIRE", key, seconds));
        }
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        make.accept(called, all);
    }

    /** It did not go. */
    void failed(String why) {
        primaryButton().setDisable(false);
        say(Tone.PROBLEM, why);
    }

    /** What somebody typed as what a key of this kind holds. */
    static Value read(Key.Kind kind, String text) {
        List<String> lines = text.lines().map(String::strip).filter(one -> !one.isEmpty()).toList();
        if (lines.isEmpty() && kind != Key.Kind.TEXT) {
            throw new IllegalArgumentException(t("it cannot be empty"));
        }
        return switch (kind) {
            case HASH -> new Value.Fields(pairs(lines), lines.size(), "0");
            case LIST -> new Value.Items(lines.stream().map(KeySheet::utf).toList(), 0, lines.size());
            case SET -> new Value.Members(lines.stream().map(KeySheet::utf).toList(), lines.size(), "0");
            case RANKED -> new Value.Ranks(lines.stream().map(one -> {
                String[] both = one.split("\\s+", 2);
                if (both.length < 2 || !both[0].matches("-?\\d+(\\.\\d+)?")) {
                    throw new IllegalArgumentException(t("a score, then a member: {0}", one));
                }
                return new Rank(utf(both[1]), Double.parseDouble(both[0]));
            }).toList(), 0, lines.size());
            case STREAM -> new Value.Entries(List.of(new Entry("*", pairs(lines))), 1, List.of());
            case JSON -> {
                try {
                    yield new Value.Json(new ObjectMapper().readTree(text).toString());
                } catch (JsonProcessingException wrong) {
                    throw new IllegalArgumentException(t("line {0}: this is not json",
                            wrong.getLocation() == null ? 1 : wrong.getLocation().getLineNr()));
                }
            }
            default -> new Value.Text(utf(text));
        };
    }

    private static List<Pair> pairs(List<String> lines) {
        return lines.stream().map(one -> {
            String[] both = one.split("\\s*=\\s*|\\s*:\\s+|\\s+", 2);
            if (both.length < 2) {
                throw new IllegalArgumentException(t("a name, then its value: {0}", one));
            }
            return new Pair(utf(both[0]), utf(both[1]));
        }).toList();
    }

    private static byte[] utf(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
