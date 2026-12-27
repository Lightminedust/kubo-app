package com.kubo.ui.databases.mongo;

import com.kubo.databases.mongo.Box;
import com.kubo.databases.mongo.BoxFlaw;
import com.kubo.databases.mongo.MongoPaper;
import com.kubo.databases.mongo.Shape;
import java.util.Map;

/** What the panels beside the documents ask of the page they are on. */
interface MongoDesk {
    MongoRoom room();

    Box box();

    Shape shape();

    /** One more thing asked of what is looked for. */
    void ask(String path, Object value);

    void sort(String path, boolean down);

    void index(Map<String, Object> keys, Map<String, Object> more);

    void dropIndex(Box.Index index);

    void hide(Box.Index index, boolean hidden);

    void rule(Map<String, Object> rule, boolean strict);

    /** @param shown only what is looked for now, rather than every document */
    void write(MongoPaper.Kind kind, boolean shown);

    void bring();

    void rename(String name);

    void empty();

    void drop();

    void cure(BoxFlaw flaw);

    /** The documents of a collection whose field has this value. */
    void open(String box, String path, Object value);

    void save(Map<String, Object> was, Map<String, Object> now);

    void add(Map<String, Object> document);

    /** A new one that begins as this one. */
    void copy(Map<String, Object> from);

    void remove(Map<String, Object> document);

    void clip(String words);
}
