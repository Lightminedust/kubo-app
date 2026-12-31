package com.kubo.here.sh;

import java.io.IOException;

/** A command that Kubo does itself, as the one of the same name does it on a Linux. */
@FunctionalInterface
public interface Tool {

    /** @return its exit status */
    int run(Call call) throws IOException, InterruptedException;
}
