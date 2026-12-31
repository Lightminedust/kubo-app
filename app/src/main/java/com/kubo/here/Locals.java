package com.kubo.here;

import com.kubo.here.mac.Mac;
import com.kubo.here.windows.Windows;
import com.kubo.platform.Host;

/** Which readings stand for those of a Linux on this computer. */
final class Locals {

    private Locals() {
    }

    /** Null on a Linux, which answers by itself. */
    static Local ofThisSystem() {
        return switch (Host.kind()) {
            case WINDOWS -> new Windows();
            case MAC -> new Mac();
            case LINUX, OTHER -> null;
        };
    }
}
