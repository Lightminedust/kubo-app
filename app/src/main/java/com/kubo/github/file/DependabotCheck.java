package com.kubo.github.file;

import com.kubo.github.file.Flaw.What;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** What would keep Dependabot from looking after a repository. */
public final class DependabotCheck {

    /** How often it can look, the usual ones first. */
    public static final List<String> OFTEN = List.of("daily", "weekly", "monthly", "quarterly", "semiannually", "yearly", "cron");

    private DependabotCheck() {
    }

    public static List<Flaw> of(String text, Dependabot its) {
        if (its.broken() != null) {
            return List.of(new Flaw(What.BROKEN, true, "", its.broken().why(), its.broken().line(), null));
        }
        List<Flaw> all = new ArrayList<>();
        try {
            WorkflowCheck.unknown(ActionsBook.dependabot(), Yam.of(text), new ArrayList<>(), "", -1, all);
        } catch (Yam.Broken wrong) {
            throw new IllegalStateException(wrong);
        }
        for (Dependabot.Watch one : its.all()) {
            int at = one.index();
            // A word that is only written wrong is told once, as a word nobody knows.
            boolean typed = all.stream().anyMatch(flaw -> flaw.line() >= one.line() && (at + 1 == its.all().size()
                    || flaw.line() < its.all().get(at + 1).line()));
            if (typed) {
                continue;
            }
            if (one.kind().isEmpty()) {
                all.add(new Flaw(What.NO_KIND, true, "", "", one.line(), null));
            }
            if (one.folders().isEmpty()) {
                all.add(new Flaw(What.NO_FOLDER, true, one.kind(), "/", one.line(), now -> Dependabot.set(now, at, "/", "directory")));
            }
            if (!OFTEN.contains(one.every())) {
                all.add(new Flaw(What.NO_INTERVAL, true, one.kind(), "weekly", one.line(), now -> Dependabot.set(now, at, "weekly", "schedule",
                        "interval")));
            }
        }
        all.sort(Comparator.comparingInt(Flaw::line));
        return List.copyOf(all);
    }
}
