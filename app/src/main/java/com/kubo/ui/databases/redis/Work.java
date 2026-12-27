package com.kubo.ui.databases.redis;

import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.Value;
import java.util.List;

/** What the panels beside the drawings ask for. */
interface Work {

    Room room();

    /** The family that is open, or the one of the key that is. */
    Family family();

    Key key();

    Value value();

    /** Which of its entries was clicked, -1 for none, {@link #FRESH} for one that is not there yet. */
    int picked();

    int FRESH = -2;

    /** Who was heard to read and to write this family, null as long as nobody listened. */
    LivePlan heard();

    /** Does this to the open key and reads it again. @param pick the entry to stay on, -1 for none */
    void change(String said, List<List<byte[]>> commands, int pick);

    void rename(String name);

    void copy(String name);

    /** Both for the open key, or for all of its family when none is. @param seconds 0 for good */
    void ends(long seconds);

    void delete();

    void export();

    void listen();

    /** Copied for somebody to paste. */
    void clip(String text);
}
