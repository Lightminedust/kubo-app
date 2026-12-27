package com.kubo.ui.databases;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.Store;
import com.kubo.ui.FineSigns;
import com.kubo.ui.KuboCard;
import com.kubo.ui.MapSigns;
import com.kubo.ui.Sheet;
import com.kubo.ui.docker.YardStrip;
import com.kubo.ui.docker.YardStrip.Sign;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.List;

/** What the server lacks to ask a database that is elsewhere, and what brings it. */
final class ClientSheet extends Sheet {

    /** @param command what brings it, empty when it is not known for this server */
    ClientSheet(String server, Store store, String command, boolean rooted, Runnable close, Runnable bring) {
        super(store.address(), close);
        YardStrip strip = new YardStrip();
        pin(strip);
        strip.show(List.of(Stop.of(Sign.SERVER, MapSigns.AMBER, server,
                store.kind() == Store.Kind.POSTGRES ? t("without {0}", "psql") : t("without {0}", "mysql")),
                Stop.of(Sign.DISC, FineSigns.DEAD, store.address(), String.valueOf(store.port()))), List.of(Tie.dashed(MapSigns.AMBER)));
        if (command.isEmpty()) {
            say(Tone.NOTE, t("this server has nothing to ask a {0} with", store.kind().word()));
            return;
        }
        add(KuboCard.mono(command.replaceAll(" \\|\\| .*", "").replaceAll("^\\S+=\\S+ ", "")));
        primary(rooted ? t("install it") : t("become root"), bring);
    }

    void working() {
        say(Tone.WORKING, t("installing"));
    }

    void failed(String why) {
        say(Tone.PROBLEM, why);
    }
}
