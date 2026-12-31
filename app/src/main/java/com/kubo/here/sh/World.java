package com.kubo.here.sh;

import java.io.IOException;
import java.util.List;
import java.util.Map;

/** What scripts find around them. */
public interface World {

    Disk disk();

    /** A command that Kubo does itself, or null when it has none of that name. */
    Tool tool(String name);

    /** Where a program of this computer is, or null when there is none of that name. */
    String program(String name, String path, String folder);

    /**
     * Runs a program of this computer.
     *
     * @param where what {@link #program} said
     * @param given true when what it reads was meant for it alone, and not for what surrounds it
     * @return its exit status
     */
    int start(String where, List<String> args, Call call, boolean given) throws IOException, InterruptedException;

    /** What a script knows from its start: its home, its account, where commands are. */
    Map<String, String> environment();
}
