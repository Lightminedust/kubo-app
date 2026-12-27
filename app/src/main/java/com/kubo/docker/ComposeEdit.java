package com.kubo.docker;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Changes one thing in a Compose file and leaves every other character of it alone: comments, order and spaces are those of the
 * person who wrote it. What is written in a way it does not know for sure is refused, never guessed.
 */
public final class ComposeEdit {

    /** Why a file is left as it is. */
    public enum Why {
        /** No such service in this file. */
        NO_SERVICE,
        /** The value comes from a variable, kept somewhere else. */
        VARIABLE,
        /** Written in a way that is not changed from here. */
        SHAPE,
        /** What was to be taken out is not there. */
        ABSENT,
        /** It would be written in a file this account may not read. */
        CLOSED
    }

    public static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;
        private final Why why;

        public Refused(Why why, String what) {
            super(what);
            this.why = why;
        }

        public Why why() {
            return why;
        }
    }

    private static final Pattern KEY = Pattern.compile("^(\\s*)(\"[^\"]+\"|'[^']+'|[^\\s#\"'\\[{&*!|>-][^:#]*?|-?[^\\s#:]+)\\s*:(?:\\s+(.*?))?\\s*$");
    private static final Pattern SHORT = Pattern.compile("^(?:(\\[[^]]+]|[^:]*):)?(?:(\\d+(?:-\\d+)?)?:)?(\\d+(?:-\\d+)?)(?:/(tcp|udp|sctp))?$");

    private final List<String> lines = new ArrayList<>();
    private final String end;
    private final boolean closed;

    private ComposeEdit(String text) {
        end = text.contains("\r\n") ? "\r\n" : "\n";
        closed = text.endsWith("\n");
        String[] all = text.split("\r?\n", -1);
        for (int i = 0; i < all.length - (closed ? 1 : 0); i++) {
            lines.add(all[i]);
        }
    }

    public static ComposeEdit of(String text) {
        return new ComposeEdit(text);
    }

    public String text() {
        return String.join(end, lines) + (closed ? end : "");
    }

    // Finding

    /** The lines of one thing: its own, and those under it up to {@code to}, not counted. */
    private record Block(int at, int to, int depth) {
    }

    private static int depth(String line) {
        int depth = 0;
        while (depth < line.length() && line.charAt(depth) == ' ') {
            depth++;
        }
        return depth;
    }

    private static boolean said(String line) {
        String text = line.strip();
        return !text.isEmpty() && !text.startsWith("#");
    }

    /** The key a line opens, without its quotes, or null. */
    private static String key(String line) {
        Matcher key = said(line) ? KEY.matcher(line) : null;
        return key != null && key.matches() ? key.group(2).replaceAll("^[\"']|[\"']$", "").strip() : null;
    }

    /** What a line says after its key, without its comment. */
    private static String value(String line) {
        Matcher key = KEY.matcher(line);
        return key.matches() && key.group(3) != null ? bare(key.group(3)) : "";
    }

    /** Without the comment that ends it. */
    private static String bare(String written) {
        String text = written.strip();
        if (text.startsWith("#")) {
            return "";
        }
        if (text.startsWith("\"") || text.startsWith("'")) {
            int close = text.indexOf(text.charAt(0), 1);
            return close > 0 ? text.substring(0, close + 1) : text;
        }
        int comment = text.indexOf(" #");
        return comment < 0 ? text : text.substring(0, comment).strip();
    }

    private static String plain(String value) {
        boolean quoted = value.length() > 1 && (value.startsWith("\"") && value.endsWith("\"") || value.startsWith("'") && value.endsWith("'"));
        return quoted ? value.substring(1, value.length() - 1) : value;
    }

    /** Where what a line opens ends: at the next one written as far left. A list may sit right under its key, at the same depth. */
    private Block block(int at, int limit) {
        int depth = depth(lines.get(at));
        int to = at + 1;
        int last = at + 1;
        while (to < limit) {
            String line = lines.get(to);
            if (said(line)) {
                if (depth(line) < depth || depth(line) == depth && !line.strip().startsWith("- ") && !line.strip().equals("-")) {
                    break;
                }
                last = to + 1;
            }
            to++;
        }
        return new Block(at, last, depth);
    }

    /** The one opened by a key right under a block, or null. */
    private Block under(Block over, String wanted) {
        int depth = -1;
        for (int i = over.at() + 1; i < over.to(); i++) {
            String line = lines.get(i);
            if (!said(line)) {
                continue;
            }
            if (depth < 0) {
                depth = depth(line);
            }
            if (depth(line) == depth && wanted.equals(key(line))) {
                return block(i, over.to());
            }
        }
        return null;
    }

    private Block top(String wanted) {
        for (int i = 0; i < lines.size(); i++) {
            if (depth(lines.get(i)) == 0 && wanted.equals(key(lines.get(i)))) {
                return block(i, lines.size());
            }
        }
        return null;
    }

    private Block service(String name) throws Refused {
        Block services = top("services");
        Block its = services == null ? null : under(services, name);
        if (its == null) {
            throw new Refused(Why.NO_SERVICE, name);
        }
        String after = value(lines.get(its.at()));
        if (!after.isEmpty() && !after.startsWith("&")) {
            throw new Refused(Why.SHAPE, lines.get(its.at()).strip());
        }
        if (its.to() == its.at() + 1) {
            throw new Refused(Why.SHAPE, name);
        }
        return its;
    }

    public boolean has(String service) {
        try {
            service(service);
            return true;
        } catch (Refused none) {
            return false;
        }
    }

    public boolean has(String service, String key) {
        try {
            return under(service(service), key) != null;
        } catch (Refused none) {
            return false;
        }
    }

    /** How far right what is under a block is written. */
    private int inner(Block over) {
        for (int i = over.at() + 1; i < over.to(); i++) {
            if (said(lines.get(i))) {
                return depth(lines.get(i));
            }
        }
        return over.depth() + 2;
    }

    // Changing

    /** Gives a key of a service one value, in place of the one it has or after the others. */
    public ComposeEdit set(String service, String key, String value) throws Refused {
        set(service(service), key, value);
        return this;
    }

    private void set(Block over, String key, String value) throws Refused {
        set(over, key, value, Recipe.Yaml.word(value));
    }

    /** @param plain the value as it is written where the file has no marks around it */
    private void set(Block over, String key, String value, String plain) throws Refused {
        Block its = under(over, key);
        if (its == null) {
            lines.add(after(over), " ".repeat(inner(over)) + key + ": " + plain);
            return;
        }
        String line = lines.get(its.at());
        String now = value(line);
        if (now.contains("${") || now.matches(".*\\$[A-Za-z_].*")) {
            throw new Refused(Why.VARIABLE, now);
        }
        if (now.isEmpty() || its.to() > its.at() + 1 || now.matches("^[\\[{&*!|>].*")) {
            throw new Refused(Why.SHAPE, line.strip());
        }
        int from = line.indexOf(now, line.indexOf(':'));
        String mark = now.startsWith("\"") ? "\"" : now.startsWith("'") ? "'" : "";
        lines.set(its.at(), line.substring(0, from) + (mark.isEmpty() ? plain : mark + value + mark)
                + line.substring(from + now.length()));
    }

    /** New things go after the image, which most files open with, or at the end of the service. */
    private int after(Block over) {
        Block image = under(over, "image");
        return image != null ? image.to() : over.to();
    }

    /** Takes a key of a service out, with all it holds. */
    public ComposeEdit drop(String service, String key) throws Refused {
        Block its = under(service(service), key);
        if (its == null) {
            throw new Refused(Why.ABSENT, key);
        }
        cut(its.at(), its.to());
        return this;
    }

    private void cut(int from, int to) {
        for (int i = to - 1; i >= from; i--) {
            lines.remove(i);
        }
    }

    /** One thing of a list, on one line or on several. */
    private record Item(int at, int to, String text) {
    }

    private List<Item> items(Block list) throws Refused {
        if (!value(lines.get(list.at())).isEmpty()) {
            throw new Refused(Why.SHAPE, lines.get(list.at()).strip());
        }
        List<Item> items = new ArrayList<>();
        int depth = -1;
        for (int i = list.at() + 1; i < list.to(); i++) {
            String line = lines.get(i);
            if (!said(line)) {
                continue;
            }
            if (depth < 0) {
                depth = depth(line);
            }
            if (depth(line) != depth) {
                continue;
            }
            if (!line.strip().startsWith("-")) {
                throw new Refused(Why.SHAPE, line.strip());
            }
            int to = i + 1;
            int last = to;
            while (to < list.to() && (!said(lines.get(to)) || depth(lines.get(to)) > depth)) {
                if (said(lines.get(to))) {
                    last = to + 1;
                }
                to++;
            }
            items.add(new Item(i, last, plain(bare(line.strip().substring(1).strip()))));
        }
        return items;
    }

    /** Adds one thing to a list of a service, written as the others are. */
    public ComposeEdit add(String service, String key, String item) throws Refused {
        Block over = service(service);
        Block list = under(over, key);
        if (list == null) {
            int depth = inner(over);
            int at = over.to();
            lines.add(at, " ".repeat(depth) + key + ":");
            lines.add(at + 1, " ".repeat(depth + Math.max(1, depth - over.depth())) + "- " + Recipe.Yaml.word(item));
            return this;
        }
        List<Item> items = items(list);
        if (items.isEmpty()) {
            throw new Refused(Why.SHAPE, lines.get(list.at()).strip());
        }
        String like = lines.get(items.get(items.size() - 1).at());
        String said = like.strip().substring(1).strip();
        String mark = said.startsWith("\"") ? "\"" : said.startsWith("'") ? "'" : "";
        lines.add(list.to(), " ".repeat(depth(like)) + "- " + (mark.isEmpty() ? Recipe.Yaml.word(item) : mark + item + mark));
        return this;
    }

    // Ports

    /** One port as a file says it. */
    private record Port(String host, String published, String target, String protocol) {
        boolean is(int port, String wanted) {
            return published != null && published.equals(String.valueOf(port)) && protocol.equals(wanted);
        }
    }

    private Port port(Item item) throws Refused {
        if (lines.get(item.at()).strip().matches("-\\s+[a-z_]+\\s*:.*")) {
            String host = "";
            String published = null;
            String target = "";
            String protocol = "tcp";
            for (int i = item.at(); i < item.to(); i++) {
                String line = lines.get(i).strip().replaceFirst("^-\\s+", "");
                String key = key(line);
                if (key != null) {
                    String value = plain(value(line));
                    switch (key) {
                        case "host_ip" -> host = value;
                        case "published" -> published = value;
                        case "target" -> target = value;
                        case "protocol" -> protocol = value;
                        default -> { }
                    }
                }
            }
            return new Port(host, published, target, protocol);
        }
        if (item.text().contains("$")) {
            throw new Refused(Why.VARIABLE, item.text());
        }
        Matcher port = SHORT.matcher(item.text());
        if (!port.matches()) {
            throw new Refused(Why.SHAPE, item.text());
        }
        String first = port.group(1);
        String second = port.group(2);
        boolean two = second == null && first != null && first.matches("\\d+(-\\d+)?");
        return new Port(two || first == null ? "" : first, two ? first : second, port.group(3), port.group(4) == null ? "tcp" : port.group(4));
    }

    private Item published(String service, int port, String protocol) throws Refused {
        Block list = under(service(service), "ports");
        if (list == null) {
            throw new Refused(Why.ABSENT, "ports");
        }
        Refused unsure = null;
        for (Item item : items(list)) {
            try {
                if (port(item).is(port, protocol)) {
                    return item;
                }
            } catch (Refused refused) {
                unsure = refused;
            }
        }
        // The port may well be the one written with a variable: that is what there is to say.
        throw unsure == null ? new Refused(Why.ABSENT, String.valueOf(port)) : unsure;
    }

    /** Closes a port of the server. */
    public ComposeEdit close(String service, int port, String protocol) throws Refused {
        Item item = published(service, port, protocol);
        Block list = under(service(service), "ports");
        if (items(list).size() == 1) {
            cut(list.at(), list.to());
        } else {
            cut(item.at(), item.to());
        }
        return this;
    }

    /** Lets only this server reach a port, or everybody again. */
    public ComposeEdit reach(String service, int port, String protocol, String address) throws Refused {
        Item item = published(service, port, protocol);
        Port now = port(item);
        String line = lines.get(item.at());
        if (item.to() > item.at() + 1) {
            for (int i = item.at(); i < item.to(); i++) {
                if ("host_ip".equals(key(lines.get(i).strip().replaceFirst("^-\\s+", "")))) {
                    throw new Refused(Why.SHAPE, lines.get(i).strip());
                }
            }
            int depth = depth(lines.get(item.at() + 1));
            if (!address.isEmpty()) {
                lines.add(item.at() + 1, " ".repeat(depth) + "host_ip: " + address);
            }
            return this;
        }
        String said = (address.isEmpty() ? "" : address + ":") + now.published() + ":" + now.target()
                + (now.protocol().equals("tcp") ? "" : "/" + now.protocol());
        int from = line.indexOf(item.text(), line.indexOf('-'));
        boolean quoted = from > 0 && (line.charAt(from - 1) == '"' || line.charAt(from - 1) == '\'');
        lines.set(item.at(), line.substring(0, from) + (quoted ? said : Recipe.Yaml.word(said)) + line.substring(from + item.text().length()));
        return this;
    }

    // Limits

    /** @param memory such as 512m, empty for none; {@code cores} such as 1.5, empty for none */
    public ComposeEdit limit(String service, String memory, String cores) throws Refused {
        Block deploy = under(service(service), "deploy");
        Block resources = deploy == null ? null : under(deploy, "resources");
        boolean there = resources != null && under(resources, "limits") != null;
        limit(service, there, "memory", "mem_limit", memory);
        limit(service, there, "cpus", "cpus", cores);
        return this;
    }

    private void limit(String service, boolean deployed, String name, String own, String value) throws Refused {
        Block over = service(service);
        if (deployed) {
            over = under(under(under(over, "deploy"), "resources"), "limits");
            Block its = over == null ? null : under(over, name);
            if (its != null && value.isEmpty()) {
                int left = 0;
                for (int i = over.at() + 1; i < over.to(); i++) {
                    left += said(lines.get(i)) ? 1 : 0;
                }
                if (left == 1) {
                    throw new Refused(Why.SHAPE, "limits");
                }
                cut(its.at(), its.to());
            } else if (!value.isEmpty()) {
                if (its == null && under(service(service), own) != null) {
                    set(service, own, value);
                } else {
                    setAt(over, name, value);
                }
            }
            return;
        }
        if (value.isEmpty()) {
            if (under(over, own) != null) {
                drop(service, own);
            }
            if (own.equals("mem_limit") && under(service(service), "memswap_limit") != null) {
                drop(service, "memswap_limit");
            }
        } else {
            // An older Compose takes the cores of a service as a figure only, and those under deploy as words only.
            set(over, own, value, own.equals("cpus") ? value : Recipe.Yaml.word(value));
        }
    }

    private void setAt(Block over, String key, String value) throws Refused {
        if (over == null) {
            throw new Refused(Why.SHAPE, key);
        }
        if (under(over, key) == null) {
            lines.add(over.to(), " ".repeat(inner(over)) + key + ": " + Recipe.Yaml.word(value));
        } else {
            set(over, key, value);
        }
    }

    /** Keeps the log of a service from growing without end. */
    public ComposeEdit log(String service, String most, String files) throws Refused {
        Block over = service(service);
        if (under(over, "logging") != null) {
            Block options = under(under(over, "logging"), "options");
            if (options == null) {
                throw new Refused(Why.SHAPE, "logging");
            }
            setAt(options, "max-size", most);
            setAt(under(under(service(service), "logging"), "options"), "max-file", files);
            return this;
        }
        int depth = inner(over);
        int step = Math.max(1, depth - over.depth());
        int at = over.to();
        lines.add(at, " ".repeat(depth) + "logging:");
        lines.add(at + 1, " ".repeat(depth + step) + "options:");
        lines.add(at + 2, " ".repeat(depth + 2 * step) + "max-size: " + Recipe.Yaml.word(most));
        lines.add(at + 3, " ".repeat(depth + 2 * step) + "max-file: \"" + files + "\"");
        return this;
    }

    /** Names a volume at the end of the file, where Compose wants every one of them. */
    public ComposeEdit volume(String name) throws Refused {
        Block volumes = top("volumes");
        if (volumes == null) {
            while (!lines.isEmpty() && lines.get(lines.size() - 1).isBlank()) {
                lines.remove(lines.size() - 1);
            }
            Block services = top("services");
            int step = services == null ? 2 : Math.max(1, inner(services));
            lines.add("");
            lines.add("volumes:");
            lines.add(" ".repeat(step) + name + ":");
            return this;
        }
        if (!value(lines.get(volumes.at())).isEmpty()) {
            throw new Refused(Why.SHAPE, lines.get(volumes.at()).strip());
        }
        if (under(volumes, name) == null) {
            lines.add(volumes.to(), " ".repeat(inner(volumes)) + name + ":");
        }
        return this;
    }

    /** Whether a service is given something at this place already. */
    public boolean gives(String service, String at) {
        return find(service, item -> {
            String[] part = item.split(":");
            return part.length > 1 && part[1].equals(at);
        });
    }

    private boolean find(String service, Predicate<String> wanted) {
        try {
            Block list = under(service(service), "volumes");
            return list != null && items(list).stream().map(Item::text).anyMatch(wanted);
        } catch (Refused none) {
            return false;
        }
    }
}
