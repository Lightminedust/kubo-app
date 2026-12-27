package com.kubo.ui.databases;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.Store;

/** What a click on the databases does. */
interface DataHands {

    /** Its own screen, in the place of the map. */
    void open(Held held);

    void cure(Flaw flaw);

    /** Who calls: its container, its service, its address. */
    void caller(Caller caller);

    /** The port it answers on, on the map of the network. */
    void port(Store store);

    /** The container it is in, or its service. */
    void home(Store store);

    /** Where its data are. */
    void folder(Store store);

    void password(Held held);

    void start(Store store);

    void root();

    /** One that is not on this server. @param known what is known of it already, or null */
    void add(Held known);

    /** One that is not there yet. */
    void make();

    void software();
}
