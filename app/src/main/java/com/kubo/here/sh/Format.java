package com.kubo.here.sh;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;

/** One value written as the {@code %} of C asks for it. */
public final class Format {

    /**
     * What is asked of a value.
     *
     * @param flags     among {@code - + 0 #} and a blank
     * @param precision -1 when none is given
     */
    public record Spec(String flags, int width, int precision, char kind) {

        boolean has(char flag) {
            return flags.indexOf(flag) >= 0;
        }
    }

    private Format() {
    }

    public static String text(Spec spec, String value) {
        String said = spec.precision() >= 0 && spec.precision() < value.length() ? value.substring(0, spec.precision()) : value;
        return wide(spec, said, false);
    }

    /** A whole number: d, i, u, o, x or X. */
    public static String whole(Spec spec, long value) {
        String digits = switch (spec.kind()) {
            case 'u' -> Long.toUnsignedString(value);
            case 'o' -> Long.toOctalString(value);
            case 'x' -> Long.toHexString(value);
            case 'X' -> Long.toHexString(value).toUpperCase(java.util.Locale.ROOT);
            default -> value == Long.MIN_VALUE ? "9223372036854775808" : Long.toString(Math.abs(value));
        };
        if (spec.precision() >= 0) {
            digits = "0".repeat(Math.max(0, spec.precision() - digits.length())) + (spec.precision() == 0 && value == 0 ? "" : digits);
        }
        String sign = "";
        if (spec.kind() == 'd' || spec.kind() == 'i') {
            sign = sign(spec, value < 0);
        } else if (spec.has('#') && value != 0) {
            sign = switch (spec.kind()) {
                case 'x' -> "0x";
                case 'X' -> "0X";
                case 'o' -> "0";
                default -> "";
            };
        }
        return number(spec, sign, digits, spec.precision() < 0);
    }

    /** One with a point: f, F, e, E, g or G. */
    public static String real(Spec spec, double value) {
        boolean minus = value < 0 || value == 0 && 1 / value < 0;
        String sign = sign(spec, minus);
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            return number(spec, Double.isNaN(value) ? "" : sign, Double.isNaN(value) ? "nan" : "inf", false);
        }
        int precision = spec.precision() < 0 ? 6 : spec.precision();
        BigDecimal exact = new BigDecimal(Math.abs(value));
        char kind = Character.toLowerCase(spec.kind());
        String digits;
        if (kind == 'f') {
            digits = exact.setScale(precision, RoundingMode.HALF_EVEN).toPlainString();
        } else if (kind == 'e') {
            digits = power(exact, precision);
        } else {
            digits = shortest(exact, precision == 0 ? 1 : precision, spec.has('#'));
        }
        if (Character.isUpperCase(spec.kind())) {
            digits = digits.toUpperCase(java.util.Locale.ROOT);
        }
        return number(spec, sign, digits, true);
    }

    /** With a power of ten. */
    private static String power(BigDecimal value, int precision) {
        if (value.signum() == 0) {
            return "0" + (precision > 0 ? "." + "0".repeat(precision) : "") + "e+00";
        }
        BigDecimal rounded = value.round(new MathContext(precision + 1, RoundingMode.HALF_EVEN));
        BigInteger digits = rounded.unscaledValue();
        String said = digits.toString();
        int exponent = said.length() - 1 - rounded.scale();
        said = said.length() > precision + 1 ? said.substring(0, precision + 1) : said + "0".repeat(precision + 1 - said.length());
        String most = String.valueOf(Math.abs(exponent));
        return said.charAt(0) + (precision > 0 ? "." + said.substring(1) : "") + "e" + (exponent < 0 ? "-" : "+")
                + (most.length() < 2 ? "0" + most : most);
    }

    /** Whichever of the two is shorter, without the zeros that say nothing. */
    private static String shortest(BigDecimal value, int precision, boolean all) {
        if (value.signum() == 0) {
            return all ? "0." + "0".repeat(precision - 1) : "0";
        }
        BigDecimal rounded = value.round(new MathContext(precision, RoundingMode.HALF_EVEN));
        int exponent = rounded.precision() - 1 - rounded.scale();
        if (exponent < -4 || exponent >= precision) {
            String said = power(value, precision - 1);
            int e = said.indexOf('e');
            return all ? said : zeros(said.substring(0, e)) + said.substring(e);
        }
        String said = value.setScale(precision - 1 - exponent, RoundingMode.HALF_EVEN).toPlainString();
        return all ? said : zeros(said);
    }

    private static String zeros(String said) {
        if (said.indexOf('.') < 0) {
            return said;
        }
        int end = said.length();
        while (said.charAt(end - 1) == '0') {
            end--;
        }
        return said.substring(0, said.charAt(end - 1) == '.' ? end - 1 : end);
    }

    private static String sign(Spec spec, boolean minus) {
        return minus ? "-" : spec.has('+') ? "+" : spec.has(' ') ? " " : "";
    }

    private static String number(Spec spec, String sign, String digits, boolean fills) {
        if (fills && spec.has('0') && !spec.has('-')) {
            return sign + "0".repeat(Math.max(0, spec.width() - sign.length() - digits.length())) + digits;
        }
        return wide(spec, sign + digits, false);
    }

    private static String wide(Spec spec, String said, boolean never) {
        String blank = " ".repeat(Math.max(0, spec.width() - said.length()));
        return spec.has('-') ? said + blank : blank + said;
    }

    /** What a text that should be a number starts with, as C reads it; 0 when it is none. */
    public static double number(String text) {
        int from = 0;
        int n = text.length();
        while (from < n && (text.charAt(from) == ' ' || text.charAt(from) >= '\t' && text.charAt(from) <= '\r')) {
            from++;
        }
        int i = from;
        if (i < n && (text.charAt(i) == '-' || text.charAt(i) == '+')) {
            i++;
        }
        int digits = i;
        boolean simple = true;
        while (i < n && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
            i++;
        }
        int many = i - digits;
        if (i < n && text.charAt(i) == '.') {
            int point = i++;
            while (i < n && text.charAt(i) >= '0' && text.charAt(i) <= '9') {
                i++;
            }
            many += i - point - 1;
            simple = false;
        }
        if (many == 0) {
            return 0;
        }
        if (i < n && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
            int e = i + 1;
            if (e < n && (text.charAt(e) == '-' || text.charAt(e) == '+')) {
                e++;
            }
            int first = e;
            while (e < n && text.charAt(e) >= '0' && text.charAt(e) <= '9') {
                e++;
            }
            if (e > first) {
                i = e;
                simple = false;
            }
        }
        if (simple && i - digits <= 18) {
            long value = Long.parseLong(text, digits, i, 10);
            return text.charAt(from) == '-' ? -value : value;
        }
        return Double.parseDouble(text.substring(from, i));
    }

    /** Whether the whole of a text is a number. */
    public static boolean numeric(String text) {
        int i = 0;
        int n = text.length();
        while (i < n && blank(text.charAt(i))) {
            i++;
        }
        while (n > i && blank(text.charAt(n - 1))) {
            n--;
        }
        if (i < n && (text.charAt(i) == '-' || text.charAt(i) == '+')) {
            i++;
        }
        int many = 0;
        while (i < n && digit(text.charAt(i))) {
            i++;
            many++;
        }
        if (i < n && text.charAt(i) == '.') {
            i++;
            while (i < n && digit(text.charAt(i))) {
                i++;
                many++;
            }
        }
        if (many == 0) {
            return false;
        }
        if (i < n && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
            i++;
            if (i < n && (text.charAt(i) == '-' || text.charAt(i) == '+')) {
                i++;
            }
            int from = i;
            while (i < n && digit(text.charAt(i))) {
                i++;
            }
            if (i == from) {
                return false;
            }
        }
        return i == n;
    }

    private static boolean blank(char c) {
        return c == ' ' || c >= '\t' && c <= '\r';
    }

    private static boolean digit(char c) {
        return c >= '0' && c <= '9';
    }
}
