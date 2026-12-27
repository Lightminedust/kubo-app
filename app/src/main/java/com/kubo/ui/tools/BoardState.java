package com.kubo.ui.tools;

import com.kubo.model.packages.Forecast;
import com.kubo.model.tools.Helper;
import com.kubo.model.tools.HelpersReport;

import java.util.List;

/**
 * All that the drawing and what stands beside it are drawn from.
 *
 * @param from   the screen it was opened from: its programs come first
 * @param picked the one that is looked at, null for none
 * @param ticked those to install together
 * @param price  what installing them takes, null when nobody asked or nobody can tell
 * @param busy   those being installed right now
 * @param added  those that were installed since it is open
 */
record BoardState(HelpersReport report, String from, Helper picked, List<Helper> ticked, Price price, List<Helper> busy,
                  List<Helper> added) {

    /** @param forecast null while it is asked, and when it could not be; {@code problem} then says why */
    record Price(List<Helper> of, Forecast forecast, String problem) {
    }

    BoardState {
        ticked = List.copyOf(ticked);
        busy = List.copyOf(busy);
        added = List.copyOf(added);
    }

    /** What the button would install: those that are ticked, or the one that is looked at. */
    List<Helper> chosen() {
        return !ticked.isEmpty() ? ticked : picked != null && report.offered(picked) ? List.of(picked) : List.of();
    }

    /** What installing just these takes, null when it is not known. */
    Forecast forecast(List<Helper> helpers) {
        return price == null || !price.of().equals(helpers) ? null : price.forecast();
    }

    boolean suggested(Helper helper) {
        return report.offered(helper) && report.reason(helper).isPresent();
    }
}
