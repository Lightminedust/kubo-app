package com.kubo.databases.line;

import java.nio.charset.StandardCharsets;
import java.util.List;

/** What Redis answers, as it is: a figure is a figure, a value keeps every byte it has. */
public sealed interface Reply {

    record Said(String text) implements Reply {
    }

    /** It did not do it, and why. */
    record Refused(String text) implements Reply {
    }

    record Figure(long value) implements Reply {
    }

    record Bytes(byte[] value) implements Reply {
    }

    /** There is nothing there. */
    record Nothing() implements Reply {
    }

    record Many(List<Reply> all) implements Reply {
    }

    Reply NOTHING = new Nothing();

    /** What it says in letters, empty for nothing and for a list. */
    default String text() {
        return switch (this) {
            case Said said -> said.text();
            case Refused refused -> refused.text();
            case Figure figure -> String.valueOf(figure.value());
            case Bytes bytes -> new String(bytes.value(), StandardCharsets.UTF_8);
            case Nothing nothing -> "";
            case Many many -> "";
        };
    }

    default byte[] bytes() {
        return this instanceof Bytes bytes ? bytes.value() : text().getBytes(StandardCharsets.UTF_8);
    }

    /** @return 0 for what is no figure */
    default long figure() {
        if (this instanceof Figure figure) {
            return figure.value();
        }
        try {
            return Long.parseLong(text().strip());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    default List<Reply> list() {
        return this instanceof Many many ? many.all() : List.of();
    }

    default boolean refused() {
        return this instanceof Refused;
    }

    default boolean nothing() {
        return this instanceof Nothing;
    }
}
