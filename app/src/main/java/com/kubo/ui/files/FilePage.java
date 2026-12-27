package com.kubo.ui.files;

import com.kubo.command.CommandEntry;
import com.kubo.files.FileBrowser;
import com.kubo.model.files.FileText;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.scene.Node;

/** What a file of a kind Kubo knows is shown as in the editor in place of its text, and what helps to write that text. */
public interface FilePage {

    /** The editor the page is in. */
    interface Editor {

        /** @return whether the file can be changed: not one that is out of an archive or closed to the account */
        boolean writable();

        /** The text of the file is another one. */
        void write(String text);

        /** Something that is saved with the file changed. */
        void changed();

        /** The text itself, at a line counted from 1, 0 for wherever it was. */
        void text(int line);

        void save();

        /** A window over the page. */
        void show(Node card);

        void hide();

        /** The names in the folder of the file; none when they cannot be read. */
        void names(Consumer<List<String>> got);

        /** Another file of the server. */
        void read(String path, Consumer<FileText> got);

        /** Opens Docker at the stack of this folder; null for a file that is on no server. */
        Runnable docker(String folder);

        /** What a command that only reads says; empty when it could not be asked. */
        void look(String command, Consumer<String> got);

        /** Something is done on the server. @param done gets why it was not, null when it was */
        void act(String command, Consumer<String> done);
    }

    /** Writes the file its own way, when what reads it has to take it too. */
    interface Writer {
        /** @param before the text on the server; @return ends with the version of the file, as writing it does */
        CommandEntry write(FileBrowser browser, String text, String before, boolean crlf, Optional<String> version);
    }

    /**
     * Another file that is saved with this one.
     *
     * @param was  how it was read, null for one that was not there
     * @param own  whether only its owner may read it, once it is made
     */
    record Beside(String path, String text, FileText was, boolean own) {
    }

    Node node();

    Insight insight();

    /** One step back to the whole of what is drawn. @return false when that is what is shown */
    default boolean back() {
        return false;
    }

    /** The text was changed in the editor. */
    void text(String text);

    /** The other files that are not as they are on the server any more. */
    default List<Beside> beside() {
        return List.of();
    }

    /** One of those was written, even when this file could not be afterwards. */
    default void written(FileText now) {
    }

    /** All of it was written. */
    default void saved() {
    }

    /** It could not be written. */
    default void refused(String why) {
    }

    /** @return null for a file that is only written */
    default Writer writer() {
        return null;
    }

    /** What has to be agreed to before it is written. @param go writes it; @return false when there is nothing to ask */
    default boolean asks(Runnable go) {
        return false;
    }
}
