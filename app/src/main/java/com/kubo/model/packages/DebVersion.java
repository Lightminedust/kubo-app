package com.kubo.model.packages;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** A version as Debian writes it: {@code [epoch:]upstream[-revision]}, compared as dpkg does. */
public final class DebVersion {

    private static final Pattern NUMBERS = Pattern.compile("(\\d+)(?:\\.(\\d+))?");

    /** How far a new version is from the one that is there. */
    public enum Leap {
        /** The same version of the program, built again with something corrected. */
        FIX,
        NEWER,
        /** Its first number changed: what it reads or writes may have changed with it. */
        MAJOR
    }

    private DebVersion() {
    }

    /** What its authors call it: no epoch before it, and nothing of what the distribution added after it. */
    public static String upstream(String version) {
        String text = version == null ? "" : version.strip();
        text = text.replaceFirst("^\\d+:", "");
        int revision = text.lastIndexOf('-');
        text = revision > 0 ? text.substring(0, revision) : text;
        return text.replaceFirst("(?:[+~](?:dfsg|ds|deb|git|really)|[+~]?ubuntu)[^-]*$", "");
    }

    public static Leap leap(String from, String to) {
        String before = upstream(from);
        String after = upstream(to);
        if (before.equals(after)) {
            return Leap.FIX;
        }
        return first(before).equals(first(after)) ? Leap.NEWER : Leap.MAJOR;
    }

    /** The first number of a version, with the second one after a 0; what is numbered by the date has none that counts. */
    private static String first(String upstream) {
        Matcher numbers = NUMBERS.matcher(upstream);
        if (!numbers.find()) {
            return upstream;
        }
        String first = numbers.group(1);
        return first.equals("0") ? "0." + numbers.group(2) : first.matches("20\\d\\d(\\d{4})?") ? "" : first;
    }

    /** Less than 0 when the first one is older. */
    public static int compare(String one, String other) {
        int epochs = Long.compare(epoch(one), epoch(other));
        if (epochs != 0) {
            return epochs;
        }
        String a = one.replaceFirst("^\\d+:", "");
        String b = other.replaceFirst("^\\d+:", "");
        int upstream = part(body(a), body(b));
        return upstream != 0 ? upstream : part(revision(a), revision(b));
    }

    private static long epoch(String version) {
        int colon = version.indexOf(':');
        return colon > 0 && version.substring(0, colon).matches("\\d{1,9}") ? Long.parseLong(version.substring(0, colon)) : 0;
    }

    private static String body(String version) {
        int dash = version.lastIndexOf('-');
        return dash < 0 ? version : version.substring(0, dash);
    }

    private static String revision(String version) {
        int dash = version.lastIndexOf('-');
        return dash < 0 ? "" : version.substring(dash + 1);
    }

    /** What is not a number is compared letter by letter, then the numbers as numbers, and so on to the end. */
    private static int part(String a, String b) {
        int i = 0;
        int j = 0;
        while (i < a.length() || j < b.length()) {
            while (i < a.length() && !digit(a, i) || j < b.length() && !digit(b, j)) {
                int left = i < a.length() && !digit(a, i) ? order(a.charAt(i)) : 0;
                int right = j < b.length() && !digit(b, j) ? order(b.charAt(j)) : 0;
                if (left != right) {
                    return Integer.compare(left, right);
                }
                i += i < a.length() && !digit(a, i) ? 1 : 0;
                j += j < b.length() && !digit(b, j) ? 1 : 0;
            }
            int from = i;
            int start = j;
            while (i < a.length() && digit(a, i)) {
                i++;
            }
            while (j < b.length() && digit(b, j)) {
                j++;
            }
            String left = a.substring(from, i).replaceFirst("^0+", "");
            String right = b.substring(start, j).replaceFirst("^0+", "");
            int numbers = left.length() != right.length() ? Integer.compare(left.length(), right.length()) : left.compareTo(right);
            if (numbers != 0) {
                return numbers;
            }
        }
        return 0;
    }

    private static boolean digit(String text, int at) {
        return text.charAt(at) >= '0' && text.charAt(at) <= '9';
    }

    /** A tilde comes before everything, the end included; letters come before the other signs. */
    private static int order(char c) {
        return c == '~' ? -1 : c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' ? c : c + 256;
    }
}
