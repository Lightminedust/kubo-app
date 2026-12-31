package com.kubo.here.tool;

import com.kubo.here.sh.Call;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The options of a command, told from what it works on. */
final class Options {

    private final Map<String, List<String>> given = new HashMap<>();
    private final List<String> rest = new ArrayList<>();
    private String wrong;

    private Options() {
    }

    /**
     * @param letters its options of one letter, each followed by a colon when a value comes with it, and by two when one may be
     *                stuck to it; a plus in front when options end at the first word that is none
     * @param names   its long ones, as {@code name}, {@code name=} when a value comes with it or {@code name=?} when one may, and
     *                {@code name>x} for one that says the same as a letter
     */
    static Options of(Call call, String letters, String... names) {
        Options options = new Options();
        options.read(call.args(), letters, names);
        return options;
    }

    private void read(List<String> args, String letters, String[] names) {
        boolean first = letters.startsWith("+");
        for (int i = 0; i < args.size(); i++) {
            String one = args.get(i);
            if (one.equals("--")) {
                rest.addAll(args.subList(i + 1, args.size()));
                return;
            }
            if (!one.startsWith("-") || one.length() == 1) {
                if (first) {
                    rest.addAll(args.subList(i, args.size()));
                    return;
                }
                rest.add(one);
                continue;
            }
            if (one.startsWith("--")) {
                int equal = one.indexOf('=');
                String asked = one.substring(2, equal < 0 ? one.length() : equal);
                String known = null;
                for (String name : names) {
                    String plain = name.replaceFirst("[=>].*$", "");
                    if (plain.equals(asked) || known == null && plain.startsWith(asked)) {
                        known = name;
                    }
                }
                if (known == null) {
                    wrong = "unrecognized option '" + one + "'";
                    return;
                }
                String key = known.indexOf('>') > 0 ? known.substring(known.indexOf('>') + 1) : known.replaceFirst("=.*$", "");
                boolean takes = known.contains("=") && !known.contains("=?") || key.length() == 1 && takes(letters, key.charAt(0)) == 1;
                String value = equal >= 0 ? one.substring(equal + 1) : takes && i + 1 < args.size() ? args.get(++i) : takes ? null : "";
                if (value == null) {
                    wrong = "option '" + one + "' requires an argument";
                    return;
                }
                put(key, value);
                continue;
            }
            for (int j = 1; j < one.length(); j++) {
                char c = one.charAt(j);
                int takes = c == ':' || c == '+' ? -1 : takes(letters, c);
                if (takes < 0) {
                    wrong = "invalid option -- '" + c + "'";
                    return;
                }
                if (takes == 0) {
                    put(String.valueOf(c), "");
                } else if (j + 1 < one.length() || takes == 2) {
                    put(String.valueOf(c), one.substring(j + 1));
                    break;
                } else if (i + 1 < args.size()) {
                    put(String.valueOf(c), args.get(++i));
                    break;
                } else {
                    wrong = "option requires an argument -- '" + c + "'";
                    return;
                }
            }
        }
    }

    /** 0 for an option alone, 1 with a value, 2 with one that may be stuck to it, -1 when it is not known. */
    private static int takes(String letters, char c) {
        int at = letters.indexOf(c);
        if (at < 0) {
            return -1;
        }
        return letters.startsWith("::", at + 1) ? 2 : letters.startsWith(":", at + 1) ? 1 : 0;
    }

    private void put(String key, String value) {
        given.computeIfAbsent(key, none -> new ArrayList<>()).add(value);
    }

    /** What is wrong in what was given, or null. */
    String wrong() {
        return wrong;
    }

    boolean has(String key) {
        return given.containsKey(key);
    }

    /** The last value given, or null. */
    String get(String key) {
        List<String> all = given.get(key);
        return all == null ? null : all.get(all.size() - 1);
    }

    List<String> all(String key) {
        return given.getOrDefault(key, List.of());
    }

    List<String> rest() {
        return rest;
    }
}
