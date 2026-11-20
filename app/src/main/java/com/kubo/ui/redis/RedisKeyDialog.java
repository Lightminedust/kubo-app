package com.kubo.ui.redis;

import com.kubo.model.redis.RedisKey;
import com.kubo.model.redis.RedisType;
import com.kubo.model.redis.RedisValue;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

/** The typed form behind new key, import json and editing a collection's value. */
final class RedisKeyDialog extends KuboCard {

    record Request(String name, RedisType type, long ttlSeconds, RedisValue value) {
    }

    private final Choice<RedisType> type;
    private final Field name = Field.text("its name", "user:1002:session", "");
    private final Field ttl = Field.text("expires after, in seconds", "never", "");
    private final TextArea editor = new TextArea();
    private final Field editorField = new Field(null, editor);
    private final boolean replaceMode;
    private final Button submit;

    RedisKeyDialog(Request preset, BiConsumer<Request, java.util.function.Consumer<String>> onCreate,
                   Runnable onCancel) {
        this(preset, false, onCreate, onCancel);
    }

    RedisKeyDialog(Request preset, boolean replaceMode,
                   BiConsumer<Request, java.util.function.Consumer<String>> onCreate, Runnable onCancel) {
        super(Glyph.Kind.KEY, RED, replaceMode ? "change the value" : preset == null ? "new key" : "import json",
                replaceMode ? "the whole value is written again" : preset == null ? "a value of any kind redis keeps"
                        : "read what is in the file before it is written", onCancel);
        this.replaceMode = replaceMode;
        setPrefWidth(620);

        type = new Choice<>(List.of(
                new Option<>(RedisType.STRING, Glyph.Kind.FILE, "string", "text or json", Kinds.STRING),
                new Option<>(RedisType.HASH, Glyph.Kind.BOX, "hash", "named fields", Kinds.HASH),
                new Option<>(RedisType.LIST, Glyph.Kind.LOG, "list", "in order", Kinds.LIST),
                new Option<>(RedisType.SET, Glyph.Kind.PACKAGE, "set", "unique members", Kinds.SET),
                new Option<>(RedisType.ZSET, Glyph.Kind.PULSE, "sorted set", "members by score", Kinds.ZSET)),
                preset == null ? RedisType.STRING : preset.type(), this::updateHint);

        editor.setPrefSize(540, 200);
        editor.setWrapText(false);
        editor.getStyleClass().add("redis-create-editor");
        if (preset != null) {
            name.input().setText(preset.name());
            if (preset.ttlSeconds() >= 0) {
                ttl.input().setText(Long.toString(preset.ttlSeconds()));
            }
            editor.setText(format(preset.value()));
        }
        HBox names = new HBox(10, name, ttl);
        HBox.setHgrow(name, Priority.ALWAYS);
        ttl.setPrefWidth(190);
        section("the key", "a ttl of nothing keeps it until somebody deletes it.", names);
        section("its kind", null, type);
        section("its value", null, editorField);
        if (replaceMode) {
            name.input().setDisable(true);
            ttl.input().setDisable(true);
            type.setDisable(true);
        }
        updateHint(type.chosen());
        submit = primary(replaceMode ? "save the value" : "create the key", () -> submit(onCreate));
        Platform.runLater(() -> (replaceMode ? editor : name.input()).requestFocus());
    }

    /** The colours the keyspace gives each kind, so the tiles here match it. */
    private static final class Kinds {
        static final javafx.scene.paint.Color STRING = javafx.scene.paint.Color.web("#ff4fd8");
        static final javafx.scene.paint.Color HASH = javafx.scene.paint.Color.web("#35e0a1");
        static final javafx.scene.paint.Color LIST = javafx.scene.paint.Color.web("#7b83ff");
        static final javafx.scene.paint.Color SET = javafx.scene.paint.Color.web("#35e8ff");
        static final javafx.scene.paint.Color ZSET = javafx.scene.paint.Color.web("#ffb347");
    }

    private void submit(BiConsumer<Request, java.util.function.Consumer<String>> onCreate) {
        try {
            String key = name.text().strip();
            if (key.isEmpty()) {
                name.say("a name first", false);
                return;
            }
            long seconds = ttl.text().isBlank() ? RedisKey.PERSISTENT : Long.parseLong(ttl.text().strip());
            if (seconds == 0 || seconds < RedisKey.PERSISTENT) {
                ttl.say("more than 0, or nothing to keep it", false);
                return;
            }
            RedisValue value = parse(type.chosen(), editor.getText());
            setBusy(true);
            onCreate.accept(new Request(key, type.chosen(), seconds, value), error -> {
                setBusy(false);
                if (error != null) {
                    say(Tone.PROBLEM, error);
                }
            });
        } catch (NumberFormatException e) {
            ttl.say("a number of seconds", false);
        } catch (IllegalArgumentException e) {
            editorField.say(e.getMessage(), false);
        }
    }

    private static RedisValue parse(RedisType type, String text) {
        if (type == RedisType.STRING) {
            return RedisValue.string(text, false);
        }
        List<RedisValue.Entry> entries = new ArrayList<>();
        for (String raw : text.split("\\R")) {
            if (raw.isBlank()) {
                continue;
            }
            if (type == RedisType.HASH || type == RedisType.ZSET) {
                int split = raw.indexOf('=');
                if (split <= 0) {
                    throw new IllegalArgumentException(type == RedisType.HASH
                            ? "one field = value pair per line" : "one score = member pair per line");
                }
                String first = raw.substring(0, split).strip();
                String second = raw.substring(split + 1).strip();
                if (first.isEmpty() || second.isEmpty()) {
                    throw new IllegalArgumentException("both sides of = are needed");
                }
                entries.add(type == RedisType.HASH ? new RedisValue.Entry(first, second)
                        : new RedisValue.Entry(second, first));
            } else {
                entries.add(new RedisValue.Entry(raw, ""));
            }
        }
        if (entries.isEmpty()) {
            throw new IllegalArgumentException("at least one line");
        }
        if (type == RedisType.ZSET) {
            for (RedisValue.Entry entry : entries) {
                try {
                    Double.parseDouble(entry.second());
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("every score is a number");
                }
            }
        }
        return RedisValue.collection(type, entries, false);
    }

    private void updateHint(RedisType selected) {
        editor.setPromptText(switch (selected) {
            case STRING -> "text or json, kept exactly as it is";
            case HASH -> "field = value, one a line";
            case LIST -> "one item a line, in order";
            case SET -> "one member a line";
            case ZSET -> "score = member, one a line";
            default -> "";
        });
        editorField.say("", true);
    }

    private static String format(RedisValue value) {
        if (value.type() == RedisType.STRING) {
            return value.text();
        }
        return value.entries().stream().map(entry -> switch (value.type()) {
            case HASH -> entry.first() + " = " + entry.second();
            case ZSET -> entry.second() + " = " + entry.first();
            default -> entry.first();
        }).collect(java.util.stream.Collectors.joining("\n"));
    }

    private void setBusy(boolean busy) {
        submit.setDisable(busy);
        name.input().setDisable(busy || replaceMode);
        ttl.input().setDisable(busy || replaceMode);
        type.setDisable(busy || replaceMode);
        editor.setDisable(busy);
        if (busy) {
            say(Tone.WORKING, "writing to redis");
        } else {
            say(Tone.NOTE, "");
        }
    }
}
