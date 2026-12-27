package com.kubo.ui.users;

import com.kubo.model.users.AuthorizedKey;
import com.kubo.model.users.Group;
import com.kubo.model.users.Running;
import com.kubo.model.users.Session;

/** What is done with one person, whatever part of the screen asks for it. */
interface PersonHands {

    /** Whether its keys may be changed, by itself or as root. */
    boolean keys();

    /** Whether what only root changes may be. */
    boolean root();

    /** Whether what is of it may be ended. */
    boolean ends();

    /** @param at where on the screen the right click was */
    void menu(double[] at);

    /** Lets it go: everybody is looked at again. */
    void close();

    /** All that it did, on this side of it. */
    void days(PersonDays.View which);

    void addKey();

    void limit(AuthorizedKey key);

    void remove(AuthorizedKey key);

    /** Gives it a password, in the place of the one it has. */
    void password();

    void lock();

    void unlock();

    void sudo();

    void leave(Group group);

    /** Offers what else it may be given. */
    void give();

    /** All that it is set to. */
    void settings();

    void shell();

    void expire();

    void delete();

    void suspend();

    void resume();

    void closeShell();

    void end(Session session);

    void end(Running.Process process);

    /** Ends what runs as it. */
    void endAll();

    /** How ssh lets everybody in. */
    void door();

    void rootSignIn();

    /** Lets nobody in with a password. */
    void keysOnly();

    /** Shows this folder of the server, or null when there is nothing here that does. */
    Runnable browse(String folder);

    /** Reads as root what the account may not see, or null when that would say nothing more. */
    Runnable read();
}
