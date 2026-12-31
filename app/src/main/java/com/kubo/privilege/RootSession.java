package com.kubo.privilege;

import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.ReadOnlyIntegerProperty;
import javafx.beans.property.ReadOnlyIntegerWrapper;

import java.util.Objects;

/**
 * The root state of one server: how this account can become root there, the sudo password once the user has
 * given it, and whether root is in force right now.
 *
 * <p>Every screen of that server shares this, so the password is asked for once rather than window by window.
 * Kubo may have several servers open at once, each with its own: root on one is never root on another. Parts of a
 * window that do not hold the session find it through the server their window belongs to, and watch
 * {@link #changes()} to know when to look again.
 */
public final class RootSession {

    /** Moves each time any server's root state changes. */
    private static final ReadOnlyIntegerWrapper CHANGES = new ReadOnlyIntegerWrapper(0);

    private final ReadOnlyBooleanWrapper elevated = new ReadOnlyBooleanWrapper(false);
    private final ReadOnlyBooleanWrapper refused = new ReadOnlyBooleanWrapper(false);
    private final Privilege privilege;
    private final javafx.beans.property.ReadOnlyObjectWrapper<RootAccess> way;

    public RootSession(RootAccess access) {
        this.privilege = new Privilege(Objects.requireNonNull(access, "access"), this::noteRefused);
        this.way = new javafx.beans.property.ReadOnlyObjectWrapper<>(access);
        refresh();
        if (access == RootAccess.SYSTEM_ASKS) {
            com.kubo.here.Twin.onGone(this::drop);
        }
    }

    /** How this account becomes root, as last found: it changes when a link's rights change. */
    public javafx.beans.property.ReadOnlyObjectProperty<RootAccess> accessProperty() {
        return way.getReadOnlyProperty();
    }

    /**
     * Found again while connected: the account's way to root is not what it was, as when a link was given root or
     * had it taken back. Every window of this server is told. On the JavaFX thread.
     */
    public void reaccess(RootAccess now) {
        if (now == null || now == privilege.access()) {
            return;
        }
        privilege.reaccess(now);
        way.set(now);
        set(refused, false);
        refresh();
        announce();
    }

    /** Moves each time any server's root state changes, for parts of a window that look theirs up. */
    public static ReadOnlyIntegerProperty changes() {
        return CHANGES.getReadOnlyProperty();
    }

    /**
     * Says that where root stands may have changed for some window: a server got its root state, or a window was
     * tied to a server. Everything that looks its state up looks again.
     */
    public static void announce() {
        Runnable bump = () -> CHANGES.set(CHANGES.get() + 1);
        if (javafx.application.Platform.isFxApplicationThread()) {
            bump.run();
        } else {
            try {
                javafx.application.Platform.runLater(bump);
            } catch (IllegalStateException noScreen) {
                // No screen: nothing looks.
            }
        }
    }

    /** True while Kubo is holding root on this server. */
    public ReadOnlyBooleanProperty elevatedProperty() {
        return elevated.getReadOnlyProperty();
    }

    /** True once sudo has refused this account on this server. */
    public ReadOnlyBooleanProperty refusedProperty() {
        return refused.getReadOnlyProperty();
    }

    /** True while root is in force on this server, as last shown. */
    public boolean rootOn() {
        return elevated.get();
    }

    /** The name to show for a window of this server: Kubo's wordmark, marked when root is in force there. */
    public static String wordmark(RootSession session) {
        return session != null && session.elevated.get() ? "Kubo_root" : "Kubo_";
    }

    private void noteRefused() {
        set(refused, true);
    }

    public Privilege privilege() {
        return privilege;
    }

    public RootAccess access() {
        return privilege.access();
    }

    /**
     * True when this account can become root at all.
     */
    public boolean isPossible() {
        return privilege.available();
    }

    /**
     * True when Kubo can run a root command right now, without asking for anything.
     */
    public boolean isElevated() {
        return privilege.available() && !privilege.needsPassword();
    }

    /**
     * True when becoming root still needs the user's sudo password.
     */
    public boolean needsPassword() {
        return privilege.needsPassword();
    }

    /**
     * Called once the password has been accepted, so every window of this server can show it.
     */
    public void refresh() {
        set(elevated, isElevated());
    }

    /**
     * Forgets the sudo password and leaves root mode. The account keeps whatever access it had.
     */
    public void drop() {
        privilege.wipe();
        refresh();
    }

    /**
     * Wipes the password and clears the state; call when the connection closes.
     */
    public void close() {
        privilege.wipe();
        set(elevated, false);
        set(refused, false);
    }

    /**
     * Why root is not available, worded for the user; empty when it is.
     */
    public String unavailableReason() {
        if (privilege.refused()) {
            return com.kubo.i18n.Words.t("this account may not use sudo");
        }
        return switch (access()) {
            case ROOT, SUDO_NOPASSWD, SUDO_PASSWORD, SYSTEM_ASKS -> "";
            case NONE -> com.kubo.i18n.Words.t("this account is not root and the server has no sudo");
            case UNKNOWN -> com.kubo.i18n.Words.t("the server did not say how this account becomes root");
        };
    }

    private static void set(ReadOnlyBooleanWrapper state, boolean value) {
        Runnable change = () -> {
            if (state.get() != value) {
                state.set(value);
                CHANGES.set(CHANGES.get() + 1);
            }
        };
        if (javafx.application.Platform.isFxApplicationThread()) {
            change.run();
            return;
        }
        try {
            javafx.application.Platform.runLater(change);
        } catch (IllegalStateException noScreen) {
            // No screen at all, as in the tests: nothing watches it.
            state.set(value);
        }
    }
}
