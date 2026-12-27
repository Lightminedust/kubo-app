package com.kubo.ui.connection;

import com.kubo.connection.Knock;
import com.kubo.connection.Road;
import com.kubo.connection.Visits;
import com.kubo.connection.ssh.SshTarget;
import com.kubo.ui.FineSigns;
import com.kubo.ui.MapSigns;
import javafx.scene.paint.Color;

/**
 * One server this computer can reach, as the map draws it.
 *
 * @param target null for one that is still being typed
 * @param key    true when a key signs in, false for a password
 * @param with   what the key is called, or empty
 * @param kept   true when what opens it is kept: nothing has to be typed
 * @param lost   true when its key file is no longer where it was
 * @param jump   the server it goes through, as user@host:port, or empty
 * @param used   when it was last opened, in milliseconds, or 0
 * @param road   the network it stands on, or null while that is looked up
 * @param asking true while it is being asked whether it answers
 * @param knock  what answered, or null when nobody asked
 * @param last   how it was left, or null when that is not known
 */
record Way(String id, Sort sort, String title, SshTarget target, boolean key, String with, boolean kept, boolean lost, String jump, long used,
           Road road, boolean asking, Knock knock, Visits.Visit last) {

    enum Sort {
        SAVED,
        /** Written in ~/.ssh/config, and not opened from here yet. */
        CONFIG,
        /** Not kept: only known because others go through it. */
        BETWEEN,
        /** It answers on this computer's own network, and was never opened. */
        FOUND
    }

    /** What it is reached at, as the visits and the trusted keys name it. */
    String place() {
        return target.host() + ":" + target.port();
    }

    Color colour() {
        if (lost) {
            return FineSigns.FAULT;
        }
        return knock == null ? asking || sort != Sort.SAVED ? MapSigns.MUTED : MapSigns.DIM : switch (knock.found()) {
            case SSH -> MapSigns.GREEN;
            case SILENT -> MapSigns.AMBER;
            case OTHER, REFUSED, NO_NAME -> FineSigns.FAULT;
        };
    }
}
