package com.kubo.ui.home;

import com.kubo.health.Finding;
import com.kubo.health.Finding.Severity;

import java.util.List;

/**
 * How the server is, from every check at once.
 *
 * @param lines    the worst first
 * @param fix      how many are to be repaired, and {@code look} how many to be looked at
 * @param when     when it was last checked, in words; empty while the first checks run
 * @param checking whether some have not answered yet
 */
public record Health(List<Line> lines, int fix, int look, String when, boolean checking) {

    /** @param finding what it is about, null for what could not be read, which is told in one line */
    public record Line(String words, Severity severity, Finding finding) {

        static Line of(Finding finding) {
            return new Line(finding.title(), finding.severity(), finding);
        }
    }

    static final Health NONE = new Health(List.of(), 0, 0, "", true);

    public Health {
        lines = List.copyOf(lines);
    }

    /** Whether everything was checked, and is as it should be. */
    boolean fine() {
        return !checking && lines.stream().allMatch(one -> one.severity() == Severity.FINE);
    }
}
