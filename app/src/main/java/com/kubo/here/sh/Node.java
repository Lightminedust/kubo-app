package com.kubo.here.sh;

import java.util.List;

/** What a script says, once it is read. Its texts are made of {@link Bytes}. */
public sealed interface Node {

    /** A command: what is set for it, what it is called with, where its streams go. */
    record Simple(List<Assign> sets, List<Word> words, List<Redirect> redirects) implements Node {
    }

    record Assign(String name, Word value) {
    }

    record Pipeline(List<Node> stages, boolean not) implements Node {
    }

    /** One, then the other if it went well, or if it did not. */
    record Either(Node first, boolean and, Node then) implements Node {
    }

    record Sequence(List<Node> items) implements Node {
    }

    /** Left to go on by itself. */
    record Aside(Node body) implements Node {
    }

    record Sub(Node body) implements Node {
    }

    record If(List<Branch> branches, Node otherwise) implements Node {
    }

    record Branch(Node test, Node body) {
    }

    record While(Node test, boolean until, Node body) implements Node {
    }

    /** @param in null for what the script was called with */
    record For(String name, List<Word> in, Node body) implements Node {
    }

    record Case(Word word, List<Arm> arms) implements Node {
    }

    record Arm(List<Word> patterns, Node body) {
    }

    record Function(String name, Node body) implements Node {
    }

    /** Several commands whose streams go somewhere together. */
    record Bound(Node body, List<Redirect> redirects) implements Node {
    }

    /** @param target the file, the number of another stream, or the text itself for {@code <<} */
    record Redirect(int fd, String op, Word target) {
    }

    record Word(List<Part> parts) {

        /** Its text when nothing in it is quoted nor to be worked out; null otherwise. */
        String bare() {
            return parts.size() == 1 && parts.get(0) instanceof Part.Text text && !text.quoted() ? text.text() : null;
        }
    }

    /** A piece of a word. What is quoted is one with what surrounds it, and none of its signs means anything. */
    sealed interface Part {

        record Text(String text, boolean quoted) implements Part {
        }

        /**
         * A variable.
         *
         * @param op  what is done of its value: empty, {@code length}, or one of {@code - = ? + # ## % %%}, the first four with a
         *            colon in front when an empty value counts as none
         * @param arg what comes after the sign, null without one
         */
        record Value(String name, String op, Word arg, boolean quoted) implements Part {
        }

        /** What a command prints. */
        record Output(Node body, boolean quoted) implements Part {
        }

        record Sum(Word expression, boolean quoted) implements Part {
        }
    }
}
