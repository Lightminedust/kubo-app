package com.kubo.ui.databases.redis;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.redis.RedisWish;
import com.kubo.ui.drawn.WorkFrame;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** The settings of a Redis, drawn as what they come to. Nothing is sent before one says so. */
final class SetPage extends WorkFrame implements SetSide.Set {

    private final SetMap map = new SetMap();
    private final SetSide side = new SetSide(this);
    private final Consumer<RedisWish> apply;
    private final Runnable leave;
    private final Consumer<String> clip;
    private final Deque<RedisWish> before = new ArrayDeque<>();
    private Room room;
    private RedisWish wish;
    private String last = "";
    private boolean busy;

    SetPage(Consumer<RedisWish> apply, Runnable leave, Consumer<String> clip) {
        this.apply = apply;
        this.leave = leave;
        this.clip = clip;
        map.setOnPart(side::show);
        fill(List.of(map), side, this::undo, this::go);
        getStyleClass().add("people-tiles");
    }

    /** @param again it was read again: what was changed here is not any more */
    void show(Room room, boolean again) {
        this.room = room;
        if (wish == null || again) {
            wish = new RedisWish(room.facts().settings());
            before.clear();
            last = "";
        }
        draw();
        side.show(null);
    }

    void open(SetSide.Part part) {
        side.show(part);
    }

    @Override
    protected boolean away() {
        // There is always the memory behind it.
        return true;
    }

    @Override
    protected void retreat() {
        leave.run();
    }

    private void draw() {
        boolean locked = wish.changed("requirepass") ? !wish.get("requirepass").isEmpty() : room.facts().locked();
        map.show(room, wish, locked);
        foot(wish.changes(), wish.changes() > 0 && !busy, !before.isEmpty() && !busy, false, t("apply"));
    }

    void name(String name, List<Object[]> tabs) {
        title(name);
        for (Object[] one : tabs) {
            tab((String) one[0], (Boolean) one[1], (Runnable) one[2]);
        }
    }

    @Override
    public Room room() {
        return room;
    }

    @Override
    public RedisWish wish() {
        return wish;
    }

    @Override
    public void set(String key, UnaryOperator<RedisWish> act) {
        if (key.isEmpty() || !key.equals(last)) {
            before.push(wish);
        }
        last = key;
        wish = act.apply(wish);
        tell(null);
        draw();
        side.refresh();
    }

    @Override
    public void rest() {
        last = "";
    }

    @Override
    public void clip(String text) {
        clip.accept(text);
    }

    private void undo() {
        if (!before.isEmpty()) {
            wish = before.pop();
            last = "";
            draw();
            side.show(null);
        }
    }

    private void go() {
        busy = true;
        draw();
        apply.accept(wish);
    }

    /** @param why null when it went; @param kept whether it is written in its file too */
    void done(String why, boolean kept) {
        busy = false;
        if (why != null) {
            draw();
            tell(why);
        } else {
            good(kept ? t("done") : t("done, until its next restart: it has no file for its settings"));
        }
    }
}
