package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.ComposeCheck.Flaw;
import com.kubo.i18n.Words;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Flow;
import com.kubo.ui.MapSigns;
import java.util.List;
import javafx.scene.paint.Color;
import javafx.scene.text.Font;

/** What is said of a stack's files: what is wrong and what puts it right, in a few words. */
final class BenchWords {

    /** One colour for each network, in their order. */
    private static final List<Color> NETS = List.of(MapSigns.CYAN, FineSigns.BLUE, MapSigns.HOUSE, Color.web("#7fd6c2"), Color.web("#a9b4d6"));

    private BenchWords() {
    }

    static Color net(Board board, String network) {
        List<ComposeFile.Net> all = board.networks();
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).name().equals(network)) {
                return NETS.get(i % NETS.size());
            }
        }
        return FineSigns.DEAD;
    }

    /** The usual network of a stack has no name of its own. */
    static String net(String network) {
        return network.equals("default") ? t("the usual one") : network;
    }

    static Color ink(Flaw flaw) {
        return flaw.grave() ? FineSigns.FAULT : MapSigns.AMBER;
    }

    /** What is wrong, as short as it can be told. */
    static String said(Flaw flaw) {
        String what = flaw.what();
        String other = flaw.other();
        String second = flaw.services().size() < 2 ? "" : flaw.services().get(1);
        return switch (flaw.kind()) {
            case BROKEN -> flaw.where().line() > 0 ? t("line {0} cannot be read", flaw.where().line()) : t("the file cannot be read");
            case UNKNOWN_KEY -> t("{0} is not a key of compose", what);
            case NO_IMAGE -> t("no image");
            case PORT_TWICE -> t("port {0} twice", what);
            case PORT_WRONG -> t("{0} is not a port", what);
            case NO_SERVICE -> t("{0} does not exist", what);
            case NO_NETWORK -> t("network {0} does not exist", what);
            case NO_VOLUME -> t("volume {0} does not exist", what);
            case NO_CHECK -> t("nobody knows when it is ready");
            case NO_VALUE -> t("{0} has no value", what);
            case APART -> t("does not see {0}", second);
            case BASE_OPEN -> t("database open to everybody");
            case DATA_LOST -> t("its data is not kept");
            case DATA_MOVED -> t("its data is kept elsewhere");
            case WEAK -> t("{0} is easy to guess", what);
            case SECRET -> t("{0} is written in the file", what);
            case EVERY_RIGHT -> t("every right on the server");
            case COMMANDS_DOCKER -> t("commands docker");
            case NO_VERSION -> t("its version is not fixed");
            case STAYS_OFF -> t("stays off after a reboot");
            case NO_LOG_LIMIT -> t("log without a limit");
            case OLD_KEY -> t("{0} is no longer read", what);
        };
    }

    /** What puts it right, null when somebody has to choose. */
    static String cure(Flaw flaw) {
        if (flaw.cure() == null) {
            return null;
        }
        String other = flaw.other();
        return switch (flaw.kind()) {
            case UNKNOWN_KEY -> t("write {0}", other);
            case PORT_TWICE -> t("use {0}", other);
            case NO_NETWORK, NO_VOLUME -> t("create it");
            case NO_CHECK -> t("check it");
            case NO_VALUE -> t("give one");
            case APART -> t("same network");
            case BASE_OPEN -> t("this server only");
            case DATA_LOST -> t("keep it");
            case DATA_MOVED -> t("move it");
            case SECRET -> t("into .env");
            case EVERY_RIGHT -> t("take it back");
            case STAYS_OFF -> t("bring it back");
            case NO_LOG_LIMIT -> t("keep {0}", BoxWords.whole(30L << 20));
            case OLD_KEY, NO_SERVICE -> t("remove it");
            default -> t("put it right");
        };
    }

    /** A value as it may be shown: the password in the middle of an address is not. */
    static String shown(String value) {
        return value.replaceAll("(://[^:/@\\s]*:)[^@/\\s]+@", "$1••••@");
    }

    /** The end of an address says more than its start: the name of the other one and what is asked of it. */
    static String shown(String value, Font font, double room) {
        String its = shown(value);
        int at = its.indexOf("@");
        return Flow.width(its, font) <= room || at < 0 ? Flow.fit(its, font, room) : Flow.fit("…" + its.substring(at), font, room);
    }

    /** What the program of an image is called, without where it comes from. */
    static String image(Service service) {
        if (service.image().isEmpty()) {
            return service.build().isEmpty() ? t("no image") : service.build().matches("\\./?") ? Words.context("container", "built here")
                    : t("built from {0}", service.build());
        }
        return BoxWords.program(service.image());
    }

    static String version(Service service) {
        return service.image().isEmpty() ? "" : Box.tag(service.image());
    }

    /** What it is given, by its name. */
    static String source(Give give) {
        return give.nameless() ? t("no name") : give.source();
    }
}
