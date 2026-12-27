package com.kubo.databases.mongo;

import static com.kubo.i18n.Words.t;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Documents the way MongoDB writes them. What is read and written again is the same to the byte: every kind of value it knows has one
 * here, the rare ones too, so that changing one field changes nothing else.
 */
public final class Bson {

    /** What names a document when nobody gave it a name: when it was made, then what makes it the only one. */
    public record Id(String hex) {
        public Instant at() {
            return Instant.ofEpochSecond(Long.parseLong(hex.substring(0, 8), 16));
        }

        @Override
        public String toString() {
            return hex;
        }
    }

    public record Bytes(int kind, byte[] raw) {
        /** The name of a thing in sixteen bytes, null when it is something else. */
        public String uuid() {
            if (kind != 4 || raw.length != 16) {
                return null;
            }
            String hex = HexFormat.of().formatHex(raw);
            return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-" + hex.substring(12, 16) + "-" + hex.substring(16, 20) + "-"
                    + hex.substring(20);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof Bytes its && its.kind == kind && Arrays.equals(its.raw, raw);
        }

        @Override
        public int hashCode() {
            return 31 * kind + Arrays.hashCode(raw);
        }
    }

    /** A moment of the journal of a set of servers. */
    public record Stamp(int seconds, int turn) {
    }

    /** A figure with all its decimals; one that is no figure keeps its bytes. */
    public record Exact(long high, long low) {
        private static final int BIAS = 6176;

        public static Exact of(String text) {
            BigDecimal its = new BigDecimal(text);
            BigInteger digits = its.unscaledValue().abs();
            int power = -its.scale();
            while (digits.toString().length() > 34) {
                BigInteger[] parts = digits.divideAndRemainder(BigInteger.TEN);
                if (parts[1].signum() != 0) {
                    throw new NumberFormatException(text);
                }
                digits = parts[0];
                power++;
            }
            if (power + BIAS < 0 || power + BIAS > 12_287) {
                throw new NumberFormatException(text);
            }
            long high = digits.shiftRight(64).longValue() | (long) (power + BIAS) << 49 | (its.signum() < 0 ? 1L << 63 : 0);
            return new Exact(high, digits.longValue());
        }

        /** Null for what is no figure. */
        public BigDecimal figure() {
            if ((high >> 58 & 0x1f) >= 0x1e || (high >> 61 & 3) == 3) {
                return null;
            }
            BigInteger digits = BigInteger.valueOf(high & 0x1ffffffffffffL).shiftLeft(64)
                    .or(new BigInteger(1, ByteBuffer.allocate(8).putLong(low).array()));
            BigDecimal its = new BigDecimal(digits, BIAS - (int) (high >> 49 & 0x3fff));
            return high < 0 ? its.negate() : its;
        }

        @Override
        public String toString() {
            BigDecimal its = figure();
            return its == null ? (high >> 58 & 0x1f) == 0x1f ? "NaN" : high < 0 ? "-Infinity" : "Infinity" : its.toString();
        }
    }

    public record Pattern(String text, String options) {
    }

    public record Code(String text, Map<String, Object> scope) {
    }

    public record Symbol(String text) {
    }

    /** A way to another document, as it was written long ago. */
    public record Pointer(String to, Id id) {
    }

    public enum Edge { LEAST, MOST, UNDEFINED }

    private static final int MOST = 64 * 1024 * 1024;
    private static final int DEEP = 200;

    private Bson() {
    }

    /** The document made of these names and values, one after the other. */
    public static Map<String, Object> doc(Object... all) {
        Map<String, Object> its = new LinkedHashMap<>();
        for (int i = 0; i < all.length; i += 2) {
            its.put((String) all[i], all[i + 1]);
        }
        return its;
    }

    // Written

    public static byte[] write(Map<?, ?> document) {
        Out out = new Out();
        document(out, document, 0);
        return out.toByteArray();
    }

    private static final class Out extends ByteArrayOutputStream {
        Out() {
            super(512);
        }

        void int32(int its) {
            write(its);
            write(its >> 8);
            write(its >> 16);
            write(its >> 24);
        }

        void int64(long its) {
            int32((int) its);
            int32((int) (its >> 32));
        }

        void name(String its) {
            byte[] raw = its.getBytes(StandardCharsets.UTF_8);
            write(raw, 0, raw.length);
            write(0);
        }

        void text(String its) {
            byte[] raw = its.getBytes(StandardCharsets.UTF_8);
            int32(raw.length + 1);
            write(raw, 0, raw.length);
            write(0);
        }

        /** A length that is only known once what it measures is written. */
        void sized(int from) {
            int size = count - from;
            for (int i = 0; i < 4; i++) {
                buf[from + i] = (byte) (size >> 8 * i);
            }
        }
    }

    private static void document(Out out, Map<?, ?> its, int deep) {
        if (deep > DEEP) {
            throw new IllegalStateException(t("too many documents inside one another"));
        }
        int from = out.size();
        out.int32(0);
        its.forEach((name, value) -> element(out, String.valueOf(name), value, deep));
        out.write(0);
        out.sized(from);
    }

    private static void element(Out out, String name, Object value, int deep) {
        int kind = switch (value) {
            case null -> 0x0a;
            case Double its -> 0x01;
            case Float its -> 0x01;
            case String its -> 0x02;
            case Map<?, ?> its -> 0x03;
            case List<?> its -> 0x04;
            case Bytes its -> 0x05;
            case Id its -> 0x07;
            case Boolean its -> 0x08;
            case Instant its -> 0x09;
            case Pattern its -> 0x0b;
            case Pointer its -> 0x0c;
            case Code its -> its.scope() == null ? 0x0d : 0x0f;
            case Symbol its -> 0x0e;
            case Integer its -> 0x10;
            case Stamp its -> 0x11;
            case Long its -> 0x12;
            case Exact its -> 0x13;
            case Edge its -> its == Edge.LEAST ? 0xff : its == Edge.MOST ? 0x7f : 0x06;
            default -> throw new IllegalArgumentException(value.getClass().getName());
        };
        out.write(kind);
        out.name(name);
        switch (value) {
            case Double its -> out.int64(Double.doubleToRawLongBits(its));
            case Float its -> out.int64(Double.doubleToRawLongBits(its));
            case String its -> out.text(its);
            case Map<?, ?> its -> document(out, its, deep + 1);
            case List<?> its -> {
                int from = out.size();
                out.int32(0);
                for (int i = 0; i < its.size(); i++) {
                    element(out, String.valueOf(i), its.get(i), deep + 1);
                }
                out.write(0);
                out.sized(from);
            }
            case Bytes its -> {
                out.int32(its.raw().length + (its.kind() == 2 ? 4 : 0));
                out.write(its.kind());
                if (its.kind() == 2) {
                    out.int32(its.raw().length);
                }
                out.write(its.raw(), 0, its.raw().length);
            }
            case Id its -> out.writeBytes(HexFormat.of().parseHex(its.hex()));
            case Boolean its -> out.write(its ? 1 : 0);
            case Instant its -> out.int64(its.toEpochMilli());
            case Pattern its -> {
                out.name(its.text());
                out.name(its.options());
            }
            case Pointer its -> {
                out.text(its.to());
                out.writeBytes(HexFormat.of().parseHex(its.id().hex()));
            }
            case Code its -> {
                if (its.scope() == null) {
                    out.text(its.text());
                } else {
                    int from = out.size();
                    out.int32(0);
                    out.text(its.text());
                    document(out, its.scope(), deep + 1);
                    out.sized(from);
                }
            }
            case Symbol its -> out.text(its.text());
            case Integer its -> out.int32(its);
            case Stamp its -> {
                out.int32(its.turn());
                out.int32(its.seconds());
            }
            case Long its -> out.int64(its);
            case Exact its -> {
                out.int64(its.low());
                out.int64(its.high());
            }
            case null, default -> {
            }
        }
    }

    // Read

    public static Map<String, Object> read(byte[] raw) throws IOException {
        return read(raw, 0, raw.length);
    }

    public static Map<String, Object> read(byte[] raw, int from, int length) throws IOException {
        try {
            return new In(ByteBuffer.wrap(raw, from, length).order(ByteOrder.LITTLE_ENDIAN)).document(0);
        } catch (RuntimeException broken) {
            throw new IOException(t("this is not a document of MongoDB"), broken);
        }
    }

    private record In(ByteBuffer from) {

        Map<String, Object> document(int deep) {
            Map<String, Object> all = new LinkedHashMap<>();
            int start = from.position();
            int size = from.getInt();
            if (deep > DEEP || size < 5 || size > MOST) {
                throw new IllegalStateException();
            }
            for (int kind = from.get(); kind != 0; kind = from.get()) {
                all.put(name(), value(kind & 0xff, deep));
            }
            if (from.position() != start + size) {
                throw new IllegalStateException();
            }
            return all;
        }

        private String name() {
            int start = from.position();
            while (from.get() != 0) {
                Thread.onSpinWait();
            }
            return new String(from.array(), from.arrayOffset() + start, from.position() - start - 1, StandardCharsets.UTF_8);
        }

        private String text() {
            int size = from.getInt();
            String its = new String(from.array(), from.arrayOffset() + from.position(), size - 1, StandardCharsets.UTF_8);
            from.position(from.position() + size);
            return its;
        }

        private byte[] raw(int size) {
            byte[] its = new byte[size];
            from.get(its);
            return its;
        }

        private Object value(int kind, int deep) {
            return switch (kind) {
                case 0x01 -> from.getDouble();
                case 0x02 -> text();
                case 0x03 -> document(deep + 1);
                case 0x04 -> new java.util.ArrayList<>(document(deep + 1).values());
                case 0x05 -> {
                    int size = from.getInt();
                    int its = from.get() & 0xff;
                    if (its == 2 && size >= 4) {
                        size = from.getInt();
                    }
                    yield new Bytes(its, raw(size));
                }
                case 0x06 -> Edge.UNDEFINED;
                case 0x07 -> new Id(HexFormat.of().formatHex(raw(12)));
                case 0x08 -> from.get() != 0;
                case 0x09 -> Instant.ofEpochMilli(from.getLong());
                case 0x0a -> null;
                case 0x0b -> new Pattern(name(), name());
                case 0x0c -> new Pointer(text(), new Id(HexFormat.of().formatHex(raw(12))));
                case 0x0d -> new Code(text(), null);
                case 0x0e -> new Symbol(text());
                case 0x0f -> {
                    from.getInt();
                    yield new Code(text(), document(deep + 1));
                }
                case 0x10 -> from.getInt();
                case 0x11 -> {
                    int turn = from.getInt();
                    yield new Stamp(from.getInt(), turn);
                }
                case 0x12 -> from.getLong();
                case 0x13 -> {
                    long low = from.getLong();
                    yield new Exact(from.getLong(), low);
                }
                case 0x7f -> Edge.MOST;
                case 0xff -> Edge.LEAST;
                default -> throw new IllegalStateException();
            };
        }
    }

    // Asked of a document

    @SuppressWarnings("unchecked")
    public static Map<String, Object> map(Object its) {
        return its instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    public static List<?> list(Object its) {
        return its instanceof List<?> list ? list : List.of();
    }

    public static String text(Object its) {
        return its instanceof String text ? text : its == null ? "" : String.valueOf(its);
    }

    public static long figure(Object its) {
        return its instanceof Number number ? number.longValue() : its instanceof Exact exact && exact.figure() != null ? exact.figure().longValue()
                : 0;
    }

    public static boolean yes(Object its) {
        return its instanceof Boolean truth ? truth : its instanceof Number number && number.doubleValue() != 0;
    }

    /** What stands at the end of this way, null when nothing does. */
    public static Object at(Map<String, Object> document, String... way) {
        Object its = document;
        for (String step : way) {
            its = map(its).get(step);
        }
        return its;
    }
}
