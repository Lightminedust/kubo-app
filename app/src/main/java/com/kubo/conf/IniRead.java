package com.kubo.conf;

import com.kubo.conf.ConfReading.Builder;
import com.kubo.conf.ConfReading.Fix;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Level;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Setting;
import com.kubo.conf.ConfReading.Sign;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Any other file of sections and keys (php.ini, my.cnf, a .toml, an app's settings): its sections, a key given twice
 * in one section, and the paths and addresses its values name.
 */
final class IniRead {

    private IniRead() {
    }

    static void read(Builder b) {
        String section = "";
        int sectionBlock = -1;
        int keys = 0;
        Map<String, Setting> seen = new LinkedHashMap<>();
        Map<String, Setting> hosts = new LinkedHashMap<>();
        for (int k = 1; k <= b.lines.length; k++) {
            String line = b.line(k);
            String trimmed = line.strip();
            if (trimmed.isEmpty() || trimmed.startsWith("#") || trimmed.startsWith(";")) {
                continue;
            }
            if (trimmed.startsWith("[")) {
                int close = trimmed.lastIndexOf(']');
                section = close > 0 ? trimmed.substring(1, close).strip() : trimmed.substring(1);
                if (sectionBlock >= 0) {
                    close(b, sectionBlock, k - 1);
                }
                b.blocks.add(new ConfReading.Block("section", section, k, k, 0));
                sectionBlock = b.blocks.size() - 1;
                b.sign(k, Sign.BLOCK);
                continue;
            }
            int eq = separator(trimmed);
            String key = eq < 0 ? trimmed : trimmed.substring(0, eq).strip();
            String value = eq < 0 ? "" : unquote(trimmed.substring(eq + 1).strip().replaceFirst("\\s+[#;].*$", ""));
            Setting setting = new Setting(key, value, k, section);
            b.settings.add(setting);
            keys++;
            String slot = section + "|" + key;
            Setting before = seen.get(slot);
            if (before != null && !key.endsWith("[]")) {
                b.find(Kind.TWICE, Level.NOTE, before.line(), key, value, k,
                        new Fix("comment out", ConfReading.replaceLine(before.line(), "#" + b.line(before.line()))));
            }
            seen.put(slot, setting);
            String upper = key.toUpperCase(Locale.ROOT);
            if (value.startsWith("/") && !value.contains(" ") && value.length() > 1) {
                b.link(upper.endsWith("DIR") || upper.endsWith("DIRECTORY") || upper.endsWith("ROOT") ? LinkKind.FOLDER
                        : LinkKind.PATH, value, key, k, sectionBlock, "");
                b.say(k, Sign.FILE, value);
            } else if (ConfLexer.classify(value) == ConfLexer.Part.ADDRESS && value.contains(":")
                    && !value.contains("/")) {
                b.link(LinkKind.ADDRESS, value, key, k, sectionBlock, "");
                b.say(k, Sign.FORWARD, value);
            } else if (upper.matches("(.*_)?(HOST|BIND|BIND_ADDRESS|SERVER)") && !value.isEmpty()) {
                hosts.put(section, setting);
                b.sign(k, Sign.SETTING);
            } else if (upper.matches("(.*_)?PORT") && value.matches("\\d{1,5}")) {
                Setting host = hosts.get(section);
                if (host != null) {
                    b.link(LinkKind.ADDRESS, host.value() + ":" + value, key, k, sectionBlock, "");
                    b.say(k, Sign.FORWARD, host.value() + ":" + value);
                } else {
                    b.say(k, Sign.DOOR, value);
                }
            } else {
                b.sign(k, Sign.SETTING);
            }
        }
        if (sectionBlock >= 0) {
            close(b, sectionBlock, b.lines.length);
        }
        b.fact("sections", b.blocks.isEmpty() ? "" : String.valueOf(b.blocks.size()));
        b.fact("keys", keys == 0 ? "" : String.valueOf(keys));
    }

    private static int separator(String line) {
        int eq = line.indexOf('=');
        int colon = line.indexOf(": ");
        if (eq < 0) {
            return colon;
        }
        return colon >= 0 && colon < eq ? colon : eq;
    }

    private static String unquote(String value) {
        if (value.length() > 1 && (value.startsWith("\"") && value.endsWith("\"")
                || value.startsWith("'") && value.endsWith("'"))) {
            return value.substring(1, value.length() - 1);
        }
        return value;
    }

    private static void close(Builder b, int index, int end) {
        ConfReading.Block block = b.blocks.get(index);
        int last = end;
        while (last > block.line() && b.line(last).isBlank()) {
            last--;
        }
        b.blocks.set(index, new ConfReading.Block(block.kind(), block.label(), block.line(), last, block.depth()));
    }
}
