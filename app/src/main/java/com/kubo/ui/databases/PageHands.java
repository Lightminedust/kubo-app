package com.kubo.ui.databases;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;
import java.util.List;
import javafx.scene.layout.Region;

/** What the screen of the databases does for one that is open. */
public interface PageHands {
    /** Back to the map of all of them. */
    void leave();

    void caller(Caller caller);

    void port(Store store);

    void folder(Store store);

    /** The container it is in, or its service. */
    void home(Store store);

    /** Puts right what is not for the database itself to put right. */
    void cure(Flaw flaw);

    List<Flaw> flaws(Held held);

    /** It was read again. */
    void told(Held held);

    /** It wants a password. @param again what was being done */
    void locked(Held held, Runnable again);

    /** Its password is another one now. @param password null for none */
    void password(Held held, char[] password);

    /** Whether a card stands over it. */
    boolean covered();

    void begin(String words);

    void end();

    void notice(String words, boolean bad);

    void show(Region card);

    void hide();

    /** Whether somebody looks at this window. */
    boolean watched();
}
