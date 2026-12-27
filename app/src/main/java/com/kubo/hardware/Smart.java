package com.kubo.hardware;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.monitor.parse.Sections;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a disk says of its own health, through smartctl.
 *
 * @param verdict     what comes out of it all
 * @param signs       why, the worst first; empty for a disk that is well
 * @param celsius     its heat, or -1
 * @param hours       how long it has been on in its life, or -1
 * @param worn        how much of its life an SSD has used, in percent, or -1
 * @param written     bytes written in its life, or -1
 * @param test        the test it runs now, 0 to 100, or -1 when none
 * @param last        the last test it ran, or null
 * @param shortMinutes how long its short test lasts, 0 when it does not say, -1 when it cannot be asked for one; the
 *                     same for the long one
 * @param type        how smartctl had to be told to speak to it, empty when it found out alone
 */
public record Smart(Verdict verdict, List<Sign> signs, int celsius, long hours, int worn, long written, int test,
                    Test last, int shortMinutes, int longMinutes, String type) {

    public enum Verdict {
        /** It says itself that it is failing. */
        FAILING,
        /** It works, and has begun to lose something. */
        WEAK,
        GOOD,
        /** It was asleep and was left so. */
        ASLEEP,
        /** It answers, and does not know its own health: a stick, a card, some USB adapters. */
        SILENT
    }

    /** What shows that a disk is getting worse. */
    public enum Clue {
        /** It says itself that it is failing. */
        SAYS_SO,
        /** Sectors nobody can read any more. */
        UNREADABLE,
        /** Sectors it has replaced with spare ones. */
        REPLACED,
        /** Reads it could not repair. */
        UNREPAIRED,
        /** An SSD at the end of its life. */
        WORN,
        /** An SSD short of spare room. */
        SPARE,
        /** It put itself in read only. */
        LOCKED,
        /** Errors on the way to it: the cable, not the disk. */
        CABLE,
        /** Its last test found something. */
        TEST,
        /** The kernel could not read or write it. */
        KERNEL
    }

    /** @param since when counting began, null when it was at the start of the machine or of the disk */
    public record Sign(Clue clue, long count, Instant since) {

        public Sign(Clue clue, long count) {
            this(clue, count, null);
        }
    }

    /** A test the disk ran on itself, and how long it had been on by then. */
    public record Test(boolean whole, boolean passed, String said, long atHours) {
    }

    /**
     * What the health script brought.
     *
     * @param tool    false when smartctl is not on the server
     * @param disks   each disk that answered
     * @param errors  reads and writes the kernel saw fail, by disk
     * @param silence why the server did not answer, empty when it did
     */
    public record Report(boolean tool, Map<String, Smart> disks, Map<String, Long> errors, String silence) {

        public Report {
            disks = Map.copyOf(disks);
            errors = Map.copyOf(errors);
        }

        public Report(boolean tool, Map<String, Smart> disks, Map<String, Long> errors) {
            this(tool, disks, errors, "");
        }

        /** The disks were asked and nothing came back: they are not known to be well, nor to be anything else. */
        public static Report unanswered(String why) {
            return new Report(true, Map.of(), Map.of(), why);
        }

        public boolean answered() {
            return silence.isEmpty();
        }
    }

    public Smart {
        signs = List.copyOf(signs);
    }

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Pattern KERNEL = Pattern.compile("\\s*(\\d+) I/O error, dev ([a-z0-9]+)");
    private static final Pattern SINCE = Pattern.compile("since (\\d{1,11})");

    /** @throws IllegalArgumentException when the script did not get to its end */
    public static Report parse(String output) {
        Map<String, List<String>> sections = Sections.split(output == null ? "" : output);
        if (!sections.containsKey("end")) {
            throw new IllegalArgumentException("not the answer of the health script");
        }
        Map<String, Long> errors = new LinkedHashMap<>();
        Instant since = null;
        for (String line : sections.getOrDefault("errors", List.of())) {
            Matcher later = SINCE.matcher(line);
            since = later.matches() ? Instant.ofEpochSecond(Long.parseLong(later.group(1))) : since;
            Matcher one = KERNEL.matcher(line);
            if (one.matches()) {
                errors.merge(one.group(2).replaceFirst("^(sd[a-z]+)\\d+$", "$1"), Long.parseLong(one.group(1)),
                        Long::sum);
            }
        }
        Instant counted = since;
        Map<String, Smart> disks = new LinkedHashMap<>();
        sections.forEach((name, lines) -> {
            if (name.startsWith("disk ")) {
                String disk = name.substring(5);
                Smart one = read(String.join("\n", lines), errors.getOrDefault(disk, 0L), counted);
                if (one != null) {
                    disks.put(disk, one);
                }
            }
        });
        return new Report(sections.containsKey("tool"), disks, errors);
    }

    /** One disk, from what smartctl said of it, or null when that is nothing that can be read. */
    static Smart read(String answer, long kernel) {
        return read(answer, kernel, null);
    }

    /** @param since when the kernel's errors are counted from, null for the start */
    private static Smart read(String answer, long kernel, Instant since) {
        JsonNode said;
        try {
            // smartctl before 7.0 does not speak JSON.
            said = answer.stripLeading().startsWith("{") ? JSON.readTree(answer) : SmartText.read(answer.stripLeading());
        } catch (java.io.IOException cut) {
            return null;
        }
        if (said == null || !said.isObject()) {
            return null;
        }
        String type = said.path("device").path("type").asText("");
        for (JsonNode message : said.path("smartctl").path("messages")) {
            if (message.path("string").asText("").matches("(?i).*(STANDBY|SLEEP) mode.*")) {
                return new Smart(Verdict.ASLEEP, List.of(), -1, -1, -1, -1, -1, null, -1, -1, type);
            }
        }
        List<Sign> signs = new ArrayList<>();
        JsonNode passed = said.path("smart_status").path("passed");
        boolean knows = passed.isBoolean();
        if (knows && !passed.asBoolean()) {
            signs.add(new Sign(Clue.SAYS_SO, 1));
        }
        int worn = -1;
        long written = -1;
        for (JsonNode one : said.path("ata_smart_attributes").path("table")) {
            long raw = one.path("raw").path("value").asLong(0);
            switch (one.path("id").asInt(0)) {
                case 197 -> add(signs, Clue.UNREADABLE, raw);
                case 5 -> add(signs, Clue.REPLACED, raw);
                case 187 -> add(signs, Clue.UNREPAIRED, raw);
                case 199 -> add(signs, Clue.CABLE, raw);
                // Each maker counts in its own unit: only the one whose name says so is read.
                case 241 -> written = one.path("name").asText("").equals("Total_LBAs_Written")
                        ? raw * Math.max(512, said.path("logical_block_size").asLong(512)) : written;
                default -> { }
            }
        }
        JsonNode nvme = said.path("nvme_smart_health_information_log");
        if (nvme.isObject()) {
            knows = true;
            int warning = nvme.path("critical_warning").asInt(0);
            if ((warning & 1) != 0) {
                signs.add(new Sign(Clue.SPARE, nvme.path("available_spare").asLong(0)));
            }
            if ((warning & 8) != 0) {
                signs.add(new Sign(Clue.LOCKED, 1));
            }
            if ((warning & 4) != 0 && signs.stream().noneMatch(one -> one.clue() == Clue.SAYS_SO)) {
                signs.add(new Sign(Clue.SAYS_SO, 1));
            }
            add(signs, Clue.UNREPAIRED, nvme.path("media_errors").asLong(0));
            worn = nvme.has("percentage_used") ? nvme.path("percentage_used").asInt(0) : -1;
            written = nvme.has("data_units_written") ? nvme.path("data_units_written").asLong(0) * 512_000 : -1;
            if (worn >= 90) {
                signs.add(new Sign(Clue.WORN, worn));
            }
        }
        // The disks of old servers, on a SAS card, count in their own words.
        add(signs, Clue.REPLACED, said.path("scsi_grown_defect_list").asLong(0));
        long lost = 0;
        for (JsonNode way : said.path("scsi_error_counter_log")) {
            lost += way.path("total_uncorrected_errors").asLong(0);
        }
        add(signs, Clue.UNREPAIRED, lost);
        if (kernel > 0) {
            signs.add(new Sign(Clue.KERNEL, kernel, since));
        }
        Test last = last(said);
        if (last != null && !last.passed()) {
            signs.add(new Sign(Clue.TEST, last.atHours()));
        }
        signs.sort(java.util.Comparator.comparing(Sign::clue));
        JsonNode minutes = said.path("ata_smart_data").path("self_test").path("polling_minutes");
        int brief = minutes.path("short").asInt(-1);
        // An NVMe disk that can test itself has a journal of it, which smartctl only reads since its version 7.4.
        if (brief < 0 && (said.has("nvme_self_test_log")
                || knows && said.path("device").path("protocol").asText("").equals("SCSI"))) {
            brief = 0;
        }
        return new Smart(verdict(signs, knows), signs, said.path("temperature").path("current").asInt(-1),
                said.path("power_on_time").path("hours").asLong(-1), worn, written, running(said), last,
                brief, minutes.path("extended").asInt(-1), type);
    }

    private static void add(List<Sign> signs, Clue clue, long count) {
        if (count > 0) {
            signs.add(new Sign(clue, count));
        }
    }

    private static Verdict verdict(List<Sign> signs, boolean knows) {
        boolean failing = false;
        boolean weak = false;
        for (Sign one : signs) {
            switch (one.clue()) {
                case SAYS_SO, LOCKED, SPARE -> failing = true;
                // A cable that lost a few frames years ago says nothing of the disk.
                case CABLE -> weak |= one.count() >= 100;
                default -> weak = true;
            }
        }
        return failing ? Verdict.FAILING : weak ? Verdict.WEAK : knows ? Verdict.GOOD : Verdict.SILENT;
    }

    /** How far the test it runs now is, or -1. */
    private static int running(JsonNode said) {
        JsonNode ata = said.path("ata_smart_data").path("self_test").path("status");
        if (ata.has("remaining_percent")) {
            return 100 - ata.path("remaining_percent").asInt(100);
        }
        JsonNode nvme = said.path("nvme_self_test_log");
        return nvme.path("current_self_test_operation").path("value").asInt(0) > 0
                ? nvme.path("current_self_test_completion_percent").asInt(0) : -1;
    }

    private static Test last(JsonNode said) {
        JsonNode ata = said.path("ata_smart_self_test_log").path("standard").path("table").path(0);
        if (ata.isObject()) {
            JsonNode status = ata.path("status");
            // One that was stopped or cut short found nothing wrong.
            boolean failed = status.has("passed") && !status.path("passed").asBoolean(true);
            return new Test(ata.path("type").path("string").asText("").startsWith("Extended"), !failed,
                    status.path("string").asText(""), ata.path("lifetime_hours").asLong(-1));
        }
        JsonNode nvme = said.path("nvme_self_test_log").path("table").path(0);
        if (nvme.isObject()) {
            int result = nvme.path("self_test_result").path("value").asInt(0);
            // 1 to 4: stopped by someone or something. 5 to 7: it found a fault.
            return new Test(nvme.path("self_test_code").path("string").asText("").startsWith("Extended"),
                    result < 5 || result > 7, nvme.path("self_test_result").path("string").asText(""),
                    nvme.path("power_on_hours").asLong(-1));
        }
        return null;
    }

    /** True when it can be asked to test itself, by the smartctl that is there. */
    public boolean testable() {
        return test >= 0 || last != null || shortMinutes >= 0;
    }

    public boolean has(Clue clue) {
        return signs.stream().anyMatch(one -> one.clue() == clue);
    }

    public long count(Clue clue) {
        return signs.stream().filter(one -> one.clue() == clue).mapToLong(Sign::count).findFirst().orElse(0);
    }
}
