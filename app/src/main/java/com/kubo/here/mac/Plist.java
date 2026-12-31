package com.kubo.here.mac;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.xml.sax.InputSource;
import org.xml.sax.SAXException;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.StringReader;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The files a Mac writes its settings in, as text or as bytes: maps, lists, texts, numbers and yes or no. */
final class Plist {

    private static final int DEEPEST = 64;

    private final ByteBuffer held;
    private int offsets;
    private int offsetSize;
    private int nameSize;
    private int count;

    private Plist(byte[] file) {
        held = ByteBuffer.wrap(file);
    }

    /** What a file holds. */
    static Object read(byte[] file) throws IOException {
        if (file.length > 40 && new String(file, 0, 6, StandardCharsets.US_ASCII).equals("bplist")) {
            try {
                return new Plist(file).whole();
            } catch (IndexOutOfBoundsException | IllegalArgumentException | ArithmeticException | java.nio.BufferUnderflowException broken) {
                throw new IOException("not a property list", broken);
            }
        }
        return text(file);
    }

    /** What a file holds when it is a map, as those of launchd are, or an empty one. */
    static Map<String, Object> map(byte[] file) throws IOException {
        return map(read(file));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    static List<?> list(Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    static String word(Object value) {
        return value == null ? "" : value.toString();
    }

    static long whole(Object value) {
        return value instanceof Number number ? number.longValue() : 0;
    }

    static boolean yes(Object value) {
        return Boolean.TRUE.equals(value);
    }

    // As bytes

    private Object whole() throws IOException {
        int end = held.capacity() - 32;
        offsetSize = held.get(end + 6);
        nameSize = held.get(end + 7);
        count = Math.toIntExact(held.getLong(end + 8));
        int top = Math.toIntExact(held.getLong(end + 16));
        offsets = Math.toIntExact(held.getLong(end + 24));
        return one(top, 0);
    }

    private long number(int at, int size) {
        long value = 0;
        for (int i = 0; i < size; i++) {
            value = value << 8 | held.get(at + i) & 0xff;
        }
        return value;
    }

    private Object one(int name, int depth) throws IOException {
        if (name < 0 || name >= count || depth > DEEPEST) {
            throw new IOException("not a property list");
        }
        int at = Math.toIntExact(number(offsets + name * offsetSize, offsetSize));
        int mark = held.get(at++) & 0xff;
        int kind = mark >> 4;
        int size = mark & 15;
        if (kind == 0) {
            return size == 9 ? Boolean.TRUE : size == 8 ? Boolean.FALSE : null;
        }
        if (kind == 1) {
            return number(at + Math.max(0, (1 << size) - 8), Math.min(8, 1 << size));
        }
        if (kind == 2) {
            return size == 2 ? (double) held.getFloat(at) : held.getDouble(at);
        }
        if (kind == 3 || kind == 8) {
            // A moment, or a number of its own: nothing here is asked for one.
            return null;
        }
        if (size == 15) {
            int wide = 1 << (held.get(at++) & 15);
            size = Math.toIntExact(number(at, wide));
            at += wide;
        }
        if (size < 0 || size > held.capacity()) {
            throw new IOException("not a property list");
        }
        switch (kind) {
            case 4, 5, 6, 7 -> {
                byte[] said = new byte[kind == 6 ? size * 2 : size];
                held.get(at, said);
                return kind == 4 ? said : new String(said, kind == 5 ? StandardCharsets.US_ASCII : kind == 6 ? StandardCharsets.UTF_16BE : StandardCharsets.UTF_8);
            }
            case 10, 11, 12 -> {
                List<Object> all = new ArrayList<>();
                for (int i = 0; i < size; i++) {
                    all.add(one((int) number(at + i * nameSize, nameSize), depth + 1));
                }
                return all;
            }
            case 13 -> {
                Map<String, Object> all = new LinkedHashMap<>();
                for (int i = 0; i < size; i++) {
                    all.put(word(one((int) number(at + i * nameSize, nameSize), depth + 1)), one((int) number(at + (size + i) * nameSize, nameSize), depth + 1));
                }
                return all;
            }
            default -> throw new IOException("not a property list");
        }
    }

    // As text

    private static Object text(byte[] file) throws IOException {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setFeature(javax.xml.XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setExpandEntityReferences(false);
            DocumentBuilder builder = factory.newDocumentBuilder();
            // It names a page of Apple, which is never fetched.
            builder.setEntityResolver((name, page) -> new InputSource(new StringReader("")));
            builder.setErrorHandler(null);
            List<Element> top = inside(builder.parse(new ByteArrayInputStream(file)).getDocumentElement());
            return top.isEmpty() ? null : value(top.get(0), 0);
        } catch (SAXException | ParserConfigurationException broken) {
            throw new IOException("not a property list", broken);
        }
    }

    private static List<Element> inside(Element one) {
        List<Element> all = new ArrayList<>();
        for (Node node = one.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                all.add(element);
            }
        }
        return all;
    }

    private static Object value(Element one, int depth) throws IOException {
        if (depth > DEEPEST) {
            throw new IOException("not a property list");
        }
        String said = one.getTextContent();
        switch (one.getTagName()) {
            case "string" -> {
                return said;
            }
            case "true" -> {
                return true;
            }
            case "false" -> {
                return false;
            }
            case "integer", "real" -> {
                try {
                    return one.getTagName().equals("real") ? (Object) Double.parseDouble(said.strip()) : (Object) Long.decode(said.strip());
                } catch (NumberFormatException odd) {
                    return null;
                }
            }
            case "array" -> {
                List<Object> all = new ArrayList<>();
                for (Element element : inside(one)) {
                    all.add(value(element, depth + 1));
                }
                return all;
            }
            case "dict" -> {
                Map<String, Object> all = new LinkedHashMap<>();
                String key = null;
                for (Element element : inside(one)) {
                    if (element.getTagName().equals("key")) {
                        key = element.getTextContent();
                    } else if (key != null) {
                        all.put(key, value(element, depth + 1));
                        key = null;
                    }
                }
                return all;
            }
            default -> {
                return null;
            }
        }
    }
}
