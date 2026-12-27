package com.kubo.model.services;

import java.util.Locale;

/**
 * What Kubo will ask systemd to do. Each is a fixed verb: nothing here is ever built out of what a
 * user typed.
 *
 * <p>Some add and some take away, which is why they are not offered the same way. Starting or enabling
 * a service can be undone by stopping or disabling it; stopping the wrong one on a machine you reach only over
 * SSH can end the session you are holding.
 */
public enum Action {

    /** Now, which changes nothing about the next boot. */
    START, STOP, RESTART,
    /** It reads its settings again without stopping. */
    RELOAD,
    /** At every boot from now on, which changes nothing about now. */
    ENABLE, DISABLE,
    /** It may be started again. */
    UNMASK;

    /** The systemd verb, which is the enum's own name in lower case. */
    public String verb() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** True for the ones that take something away, which are the ones that ask before they act. */
    public boolean takesAway() {
        return this == STOP || this == RESTART || this == DISABLE;
    }
}
