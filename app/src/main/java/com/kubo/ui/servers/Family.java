package com.kubo.ui.servers;

import static com.kubo.i18n.Words.t;

import com.kubo.model.services.ServiceKind;
import com.kubo.monitor.Serving;

/** What the programs of a server are for, in the order they are said: what people come to it for first. */
public enum Family {
    WEB, APPS, DATA, MAIL, FILES, NETWORK, CONTAINERS, WATCH,
    /** What the system gives no name of. */
    UNKNOWN,
    /** What nobody came to the server for. */
    SYSTEM;

    static Family of(Serving.Program one) {
        if (one.aside()) {
            return SYSTEM;
        }
        return one.name().isEmpty() ? UNKNOWN : of(one.kind(), false);
    }

    /** @param aside whether nobody came to the server for it */
    public static Family of(ServiceKind kind, boolean aside) {
        return aside ? SYSTEM : switch (kind) {
            case WEB -> WEB;
            case APP, OTHER -> APPS;
            case DATA -> DATA;
            case MAIL -> MAIL;
            case FILES -> FILES;
            case NETWORK, WAY_IN -> NETWORK;
            case CONTAINERS -> CONTAINERS;
            case WATCH -> WATCH;
            case GAUGE, GUARD, SYSTEM -> SYSTEM;
        };
    }

    /** Said in the margin, before the programs themselves. */
    public String word() {
        return switch (this) {
            case WEB -> "web";
            case APPS -> t("apps");
            case DATA -> t("data");
            case MAIL -> t("mail");
            case FILES -> t("files");
            case NETWORK -> t("network");
            case CONTAINERS -> t("containers");
            case WATCH -> t("monitoring");
            case UNKNOWN -> t("unknown");
            case SYSTEM -> t("system");
        };
    }
}
