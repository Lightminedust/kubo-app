package com.kubo.ui.databases.redis;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.redis.Family;

/** What a click on the memory of a Redis does. */
interface StickHands {

    void family(Family family);

    void caller(Caller caller);

    void port();

    void base(int index);

    /** How much it may take, and what goes when there is no more. */
    void limit();

    /** Copies it on the disk now. */
    void save();

    void folder();

    /** Reads more of the keys than were read. */
    void more();

    void all();

    void create();
}
