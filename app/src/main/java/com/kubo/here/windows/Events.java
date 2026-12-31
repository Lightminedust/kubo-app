package com.kubo.here.windows;

import com.kubo.here.sh.Bytes;
import com.kubo.here.system.Journal;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** What Windows writes of what happens to it. */
final class Events extends Journal {

    private final Windows windows;

    Events(Windows windows) {
        super(windows);
        this.windows = windows;
    }

    @Override
    protected List<Line> read(Set<String> units, Set<String> tags, boolean kernel, int most, long since, long until) throws IOException, InterruptedException {
        List<Line> all = new ArrayList<>();
        String what = kernel ? "kernel" : !units.isEmpty() ? "unit" : !tags.isEmpty() ? "tag" : "all";
        Set<String> names = new LinkedHashSet<>();
        for (String unit : units) {
            Jobs.Job job = windows.jobs().of(unit);
            if (job != null) {
                what = "task";
                names.add(job.path());
                continue;
            }
            Services.Service service = windows.services().named(unit);
            if (service != null) {
                names.add(service.name());
                names.add(Bytes.out(service.display()));
            }
        }
        for (String tag : tags) {
            if (tag.startsWith("sshd")) {
                names.add("OpenSSH");
            } else if (!tag.equals("sudo") && !tag.equals("su")) {
                names.add(Bytes.out(tag));
            }
        }
        if (names.isEmpty() && !what.equals("all") && !what.equals("kernel")) {
            return all;
        }
        for (String line : windows.power().lines("journal", Integer.toString(most), Long.toString(since), Long.toString(until), what, String.join("\n", names))) {
            String[] part = line.split("\t", 5);
            if (part.length == 5) {
                all.add(new Line(Windows.whole(part[0]), Bytes.in(part[1].replace(' ', '_')), part[2], Bytes.in(part[4])));
            }
        }
        return all;
    }
}
