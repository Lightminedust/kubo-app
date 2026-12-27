package com.kubo.hardware;

import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What smartctl printed before its version 7.0 learnt to speak JSON, put into the JSON the later ones speak: a disk
 * is then judged in one place, whatever the age of its server. What is not found is left out, never made up.
 */
final class SmartText {

    /** Written before the words of a disk that only answered through its USB adapter. */
    static final String ADAPTER = "type sat\n";

    private static final Pattern VERDICT = Pattern.compile(
            "(?m)^SMART (?:overall-health self-assessment test result|Health Status): *(\\S+)");
    /** "  5 Reallocated_Sector_Ct   0x0033   100   100   010    Pre-fail  Always       -       0", also "31000h+12m". */
    private static final Pattern ATTRIBUTE = Pattern.compile("(?m)^ *(\\d{1,3}) (\\S+) +0x[0-9a-f]{4} +\\d+ +\\S+ +\\S+ +"
            + "(?:Pre-fail|Old_age) +\\S+ +\\S+ +(\\d+)");
    private static final Pattern RUNNING = Pattern.compile("(\\d+)% of test remaining");
    private static final Pattern MINUTES = Pattern.compile(
            "(Short|Extended) self-test routine\\s+recommended polling time:\\s+\\( *(\\d+)\\) minutes");
    /** "# 1  Extended offline    Completed: read failure       90%     31000         12345678" */
    private static final Pattern TEST = Pattern.compile(
            "(?m)^# ?1 +(Short|Extended|Conveyance|Selective)\\S* \\S+ +(\\S.*?) +(\\d+)% +(\\d+) ");
    private static final Pattern SECTOR = Pattern.compile("(?m)^Sector Sizes?: +(\\d+) bytes logical");
    private static final Pattern MUTE = Pattern.compile("(?m)^.*(?:Unknown USB bridge|SMART support is: +Unavailable|"
            + "lacks SMART capability).*");
    private static final Pattern FAULT = Pattern.compile("(?i).*(failure|damage|unknown error).*");

    private SmartText() {
    }

    /** The answer of an old smartctl, or null when it is not one. */
    static ObjectNode read(String answer) {
        boolean adapter = answer.startsWith(ADAPTER);
        String text = adapter ? answer.substring(ADAPTER.length()) : answer;
        if (!text.startsWith("smartctl ")) {
            return null;
        }
        ObjectNode said = JsonNodeFactory.instance.objectNode();
        Matcher sleeps = Pattern.compile("(?m)^Device is in .*mode.*").matcher(text);
        if (sleeps.find()) {
            said.putObject("smartctl").putArray("messages").addObject().put("string", sleeps.group());
            return said;
        }
        Matcher verdict = VERDICT.matcher(text);
        if (verdict.find()) {
            said.putObject("smart_status").put("passed", verdict.group(1).matches("PASSED|OK"));
        }
        Matcher sector = SECTOR.matcher(text);
        if (sector.find()) {
            said.put("logical_block_size", Long.parseLong(sector.group(1)));
        }
        attributes(text, said);
        nvme(text, said);
        scsi(text, said);
        tests(text, said);
        Matcher mute = MUTE.matcher(text);
        if (said.isEmpty() && mute.find()) {
            // It answered that it has nothing to say, which is not the same as no answer.
            said.putObject("smartctl").putArray("messages").addObject().put("string", mute.group());
        }
        if (said.isEmpty()) {
            return null;
        }
        if (adapter) {
            said.withObject("/device").put("type", "sat");
        }
        return said;
    }

    private static void attributes(String text, ObjectNode said) {
        ArrayNode table = JsonNodeFactory.instance.arrayNode();
        Matcher one = ATTRIBUTE.matcher(text);
        while (one.find()) {
            int id = Integer.parseInt(one.group(1));
            long raw = number(one.group(3));
            table.addObject().put("id", id).put("name", one.group(2)).putObject("raw").put("value", raw);
            if (id == 9) {
                said.putObject("power_on_time").put("hours", raw);
            } else if (id == 194 || id == 190 && !said.has("temperature")) {
                said.putObject("temperature").put("current", raw);
            }
        }
        if (!table.isEmpty()) {
            said.putObject("ata_smart_attributes").set("table", table);
        }
    }

    private static void nvme(String text, ObjectNode said) {
        String warning = after(text, "Critical Warning", "0x([0-9a-fA-F]+)");
        if (warning == null) {
            return;
        }
        ObjectNode log = said.putObject("nvme_smart_health_information_log");
        log.put("critical_warning", Integer.parseInt(warning, 16));
        put(log, "available_spare", after(text, "Available Spare", "(\\d+)%"));
        put(log, "percentage_used", after(text, "Percentage Used", "(\\d+)%"));
        put(log, "data_units_written", after(text, "Data Units Written", "([\\d,.\u00a0\u202f']+)"));
        put(log, "media_errors", after(text, "Media and Data Integrity Errors", "([\\d,.\u00a0\u202f']+)"));
        String hours = after(text, "Power On Hours", "([\\d,.\u00a0\u202f']+)");
        if (hours != null) {
            said.putObject("power_on_time").put("hours", number(hours));
        }
        String heat = after(text, "Temperature", "(\\d+) Celsius");
        if (heat != null) {
            said.putObject("temperature").put("current", number(heat));
        }
    }

    private static void scsi(String text, ObjectNode said) {
        if (text.contains("\nSMART Health Status:") && !text.contains("Device does not support Self Test logging")) {
            said.putObject("device").put("protocol", "SCSI");
        }
        put(said, "scsi_grown_defect_list", after(text, "Elements in grown defect list", "(\\d+)"));
        ObjectNode log = JsonNodeFactory.instance.objectNode();
        Matcher counters = Pattern.compile("(?m)^(read|write|verify): +(?:[\\d.]+ +){6}(\\d+) *$").matcher(text);
        while (counters.find()) {
            log.putObject(counters.group(1)).put("total_uncorrected_errors", number(counters.group(2)));
        }
        if (!log.isEmpty()) {
            said.set("scsi_error_counter_log", log);
        }
        String heat = after(text, "Current Drive Temperature", "(\\d+) C");
        // A disk that keeps no temperature says zero.
        if (heat != null && number(heat) > 0) {
            said.putObject("temperature").put("current", number(heat));
        }
        Matcher hours = Pattern.compile("(?m)^ *(?:number of hours powered up = |Accumulated power on time, "
                + "hours:minutes )(\\d+)").matcher(text);
        if (hours.find()) {
            said.putObject("power_on_time").put("hours", number(hours.group(1)));
        }
    }

    private static void tests(String text, ObjectNode said) {
        ObjectNode own = JsonNodeFactory.instance.objectNode();
        Matcher minutes = MINUTES.matcher(text);
        while (minutes.find()) {
            own.withObject("/polling_minutes").put(minutes.group(1).equals("Short") ? "short" : "extended",
                    number(minutes.group(2)));
        }
        Matcher running = RUNNING.matcher(text);
        if (running.find()) {
            own.putObject("status").put("remaining_percent", number(running.group(1)));
        }
        if (!own.isEmpty()) {
            said.putObject("ata_smart_data").set("self_test", own);
        }
        Matcher last = TEST.matcher(text);
        if (last.find() && !last.group(2).contains("in progress")) {
            ObjectNode one = said.putObject("ata_smart_self_test_log").putObject("standard").putArray("table")
                    .addObject();
            one.putObject("type").put("string", last.group(1));
            one.putObject("status").put("string", last.group(2)).put("passed", !FAULT.matcher(last.group(2)).matches());
            one.put("lifetime_hours", number(last.group(4)));
        }
    }

    private static void put(ObjectNode node, String name, String said) {
        if (said != null) {
            node.put(name, number(said));
        }
    }

    private static String after(String text, String name, String value) {
        Matcher one = Pattern.compile("(?m)^" + name + ": *" + value).matcher(text);
        return one.find() ? one.group(1) : null;
    }

    /** Thousands are parted by what the country of the server likes. */
    private static long number(String figures) {
        String plain = figures.replaceAll("\\D", "");
        return plain.isEmpty() || plain.length() > 18 ? 0 : Long.parseLong(plain);
    }
}
