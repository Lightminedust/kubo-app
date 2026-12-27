package com.kubo.ui.drawn;

import com.kubo.conf.LineDiff;
import com.kubo.conf.LineDiff.Change;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.Set;

/** One text that is being changed: what it was when it was read, what it is now, and the way back. */
public final class TextDraft {

    private record Step(String key, String before) {
    }

    private String saved;
    private String now;
    private final Deque<Step> steps = new ArrayDeque<>();
    /** The same change goes on, as while something is typed. */
    private boolean open;

    public TextDraft(String text) {
        saved = text;
        now = text;
    }

    public String text() {
        return now;
    }

    public String saved() {
        return saved;
    }

    /** @param key what is changed: the same one again takes the place of the change before, unless something else came between */
    public void change(String key, String next) {
        if (next.equals(now)) {
            return;
        }
        boolean same = open && !key.isEmpty() && !steps.isEmpty() && steps.peek().key().equals(key);
        if (!same) {
            steps.push(new Step(key, now));
        }
        open = true;
        now = next;
    }

    /** It was typed somewhere else, which has its own way back. */
    public void typed(String text) {
        change("text", text);
    }

    /** What comes next is another change. */
    public void rest() {
        open = false;
    }

    /** How many changes there are to go back on. */
    int steps() {
        return steps.size();
    }

    public boolean canUndo() {
        return !steps.isEmpty();
    }

    public void undo() {
        if (!steps.isEmpty()) {
            now = steps.pop().before();
            open = false;
        }
    }

    public boolean touched() {
        return !now.equals(saved);
    }

    /** It was written as it is now. */
    public void kept() {
        saved = now;
        open = false;
    }

    /** How many places of it are not as they were: lines that follow each other count for one. */
    public int changes() {
        int places = 0;
        boolean same = true;
        for (LineDiff.Line line : touched() ? LineDiff.of(saved, now) : java.util.List.<LineDiff.Line>of()) {
            places += same && line.change() != Change.SAME ? 1 : 0;
            same = line.change() == Change.SAME;
        }
        return places;
    }

    /** The lines that are not those that were saved, counted from 1. */
    public Set<Integer> lines() {
        Set<Integer> all = new HashSet<>();
        if (touched()) {
            LineDiff.of(saved, now).stream().filter(one -> one.change() == Change.IN).forEach(one -> all.add(one.number()));
        }
        return all;
    }
}
