package com.kubo.docker;

import com.kubo.model.docker.ComposeFile;
import com.kubo.model.docker.ComposeFile.Broken;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Need;
import com.kubo.model.docker.ComposeFile.Net;
import com.kubo.model.docker.ComposeFile.Port;
import com.kubo.model.docker.ComposeFile.Service;
import com.kubo.model.docker.ComposeFile.Store;
import com.kubo.model.docker.ComposeFile.Use;
import com.kubo.model.docker.ComposeFile.Var;
import com.kubo.model.docker.ComposeFile.Where;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.error.MarkedYAMLException;
import org.yaml.snakeyaml.error.YAMLException;
import org.yaml.snakeyaml.nodes.CollectionNode;
import org.yaml.snakeyaml.nodes.MappingNode;
import org.yaml.snakeyaml.nodes.Node;
import org.yaml.snakeyaml.nodes.NodeTuple;
import org.yaml.snakeyaml.nodes.ScalarNode;
import org.yaml.snakeyaml.nodes.SequenceNode;

/** Reads what a Compose file says, and on which line it says it. */
public final class ComposeRead {

    private static final Pattern SPAN = Pattern.compile("(\\d{1,5})(?:-(\\d{1,5}))?");
    /** How many ports of a range are told one by one. */
    private static final int RANGE = 12;

    private final Map<String, String> env;
    private final Map<String, Making> services = new LinkedHashMap<>();
    private final Map<String, Net> networks = new LinkedHashMap<>();
    private final Map<String, Store> volumes = new LinkedHashMap<>();
    private final Map<String, Used> uses = new LinkedHashMap<>();
    private final Set<String> includes = new LinkedHashSet<>();
    private String name = "";
    private Broken broken;
    private String[] lines = {};
    private int file;
    /** The service that is being read, for who uses which variable. */
    private String reading = "";

    private static final class Used {
        private String fallback;
        private boolean told;
        private final Set<String> services = new LinkedHashSet<>();
        private Where where = Where.NOWHERE;
    }

    /** What the files say of one service, the later ones completing the first. */
    private static final class Making {
        private String image = "";
        private String build = "";
        private String container = "";
        private final List<Port> ports = new ArrayList<>();
        private final Map<String, Give> gives = new LinkedHashMap<>();
        private final Set<String> networks = new LinkedHashSet<>();
        private final Map<String, Var> variables = new LinkedHashMap<>();
        private final Set<String> envFiles = new LinkedHashSet<>();
        private final Map<String, Need> needs = new LinkedHashMap<>();
        private Check check;
        private long memory;
        private double cores;
        private String policy = "no";
        private String command = "";
        private String mode = "";
        private Log log;
        private boolean privileged;
        private String user = "";
        private final Set<String> profiles = new LinkedHashSet<>();
        private final Map<String, String> labels = new LinkedHashMap<>();
        private Where where = Where.NOWHERE;
    }

    private ComposeRead(Map<String, String> env) {
        this.env = env;
    }

    public static ComposeFile of(String text, Map<String, String> env) {
        return of(List.of(text), env);
    }

    /**
     * @param texts the files of one stack, the later ones completing the first
     * @param env   what its .env and the like give a value to
     */
    public static ComposeFile of(List<String> texts, Map<String, String> env) {
        ComposeRead read = new ComposeRead(env);
        for (int i = 0; i < texts.size(); i++) {
            read.file = i;
            read.lines = texts.get(i).split("\r?\n", -1);
            read.read(texts.get(i));
        }
        return read.made();
    }

    private void read(String text) {
        Node root;
        try {
            LoaderOptions options = new LoaderOptions();
            options.setCodePointLimit(4_000_000);
            root = new Yaml(options).compose(new StringReader(text));
        } catch (MarkedYAMLException wrong) {
            int line = wrong.getProblemMark() == null ? 0 : wrong.getProblemMark().getLine() + 1;
            broken = broken == null ? new Broken(line, wrong.getProblem() == null ? "" : wrong.getProblem()) : broken;
            return;
        } catch (YAMLException wrong) {
            broken = broken == null ? new Broken(0, wrong.getMessage() == null ? "" : wrong.getMessage().lines().findFirst().orElse("")) : broken;
            return;
        }
        Map<String, NodeTuple> top = entries(root, 0);
        if (top.containsKey("name")) {
            name = word(top.get("name").getValueNode());
        }
        if (top.containsKey("include") && top.get("include").getValueNode() instanceof SequenceNode all) {
            for (Node one : all.getValue()) {
                includes.addAll(one instanceof MappingNode ? words(value(entries(one, 0), "path")) : List.of(word(one)));
            }
        }
        entries(value(top, "services"), 0).forEach((key, tuple) -> {
            Making its = services.computeIfAbsent(key, any -> new Making());
            if (its.where == Where.NOWHERE) {
                its.where = where(tuple.getKeyNode(), tuple.getValueNode());
            }
            reading = key;
            service(its, entries(tuple.getValueNode(), 0));
            reading = "";
        });
        entries(value(top, "networks"), 0).forEach((key, tuple) -> {
            Map<String, NodeTuple> its = entries(tuple.getValueNode(), 0);
            networks.put(key, new Net(key, outside(its), truth(value(its, "internal")), where(tuple.getKeyNode(), tuple.getValueNode())));
        });
        entries(value(top, "volumes"), 0).forEach((key, tuple) -> volumes.put(key, new Store(key, outside(entries(tuple.getValueNode(), 0)),
                where(tuple.getKeyNode(), tuple.getValueNode()))));
    }

    private ComposeFile made() {
        List<Service> all = new ArrayList<>();
        services.forEach((key, its) -> {
            if (its.networks.isEmpty() && its.mode.isEmpty()) {
                its.networks.add("default");
            }
            all.add(new Service(key, its.image, its.build, its.container, its.ports, List.copyOf(its.gives.values()), List.copyOf(its.networks),
                    List.copyOf(its.variables.values()), List.copyOf(its.envFiles), List.copyOf(its.needs.values()), its.check, its.memory, its.cores,
                    its.policy,
                    its.command, its.mode, its.log, its.privileged, its.user, List.copyOf(its.profiles), its.labels, its.where));
        });
        if (!networks.containsKey("default") && all.stream().anyMatch(one -> one.networks().contains("default"))) {
            networks.put("default", new Net("default", false, false, Where.NOWHERE));
        }
        List<Use> used = new ArrayList<>();
        uses.forEach((key, its) -> used.add(new Use(key, env.get(key), its.told ? its.fallback : null, List.copyOf(its.services), its.where)));
        return new ComposeFile(name, all, List.copyOf(networks.values()), List.copyOf(volumes.values()), used, List.copyOf(includes), broken);
    }

    // One service

    private void service(Making its, Map<String, NodeTuple> keys) {
        keys.forEach((key, tuple) -> {
            Node value = tuple.getValueNode();
            switch (key) {
                case "image" -> its.image = word(value);
                case "build" -> its.build = value instanceof MappingNode ? word(value(entries(value, 0), "context")) : word(value);
                case "container_name" -> its.container = word(value);
                case "ports" -> list(value).forEach(one -> ports(its, one));
                case "volumes" -> list(value).forEach(one -> give(its, one));
                case "tmpfs" -> words(value).forEach(one -> {
                    String at = one.split(":")[0];
                    its.gives.put(at, new Give("", at, false, "tmpfs", where(value, value)));
                });
                case "networks" -> its.networks.addAll(value instanceof MappingNode ? entries(value, 0).keySet() : words(value));
                case "network_mode" -> its.mode = word(value);
                case "environment" -> variables(its, value);
                case "env_file" -> list(value).forEach(one -> its.envFiles.add(one instanceof MappingNode ? word(value(entries(one, 0), "path"))
                        : word(one)));
                case "depends_on" -> {
                    entries(value, 0).forEach((other, how) -> its.needs.put(other,
                            new Need(other, word(value(entries(how.getValueNode(), 0), "condition")))));
                    words(value).forEach(other -> its.needs.put(other, new Need(other, "")));
                }
                case "healthcheck" -> its.check = check(entries(value, 0));
                case "mem_limit" -> its.memory = size(word(value));
                case "cpus" -> its.cores = figure(word(value));
                case "deploy" -> {
                    Map<String, NodeTuple> limits = entries(value(entries(value(entries(value, 0), "resources"), 0), "limits"), 0);
                    its.memory = limits.containsKey("memory") ? size(word(value(limits, "memory"))) : its.memory;
                    its.cores = limits.containsKey("cpus") ? figure(word(value(limits, "cpus"))) : its.cores;
                }
                case "restart" -> its.policy = word(value).isEmpty() ? "no" : word(value).replaceFirst(":\\d+$", "");
                case "command" -> its.command = line(value);
                case "logging" -> {
                    Map<String, NodeTuple> options = entries(value(entries(value, 0), "options"), 0);
                    its.log = new Log(word(value(entries(value, 0), "driver")), word(value(options, "max-size")), word(value(options, "max-file")));
                }
                case "privileged" -> its.privileged = truth(value);
                case "user" -> its.user = word(value);
                case "profiles" -> its.profiles.addAll(words(value));
                case "labels" -> pairs(value).forEach((label, said) -> its.labels.put(label, said == null ? "" : said));
                case "extends" -> {
                    String from = value instanceof MappingNode ? word(value(entries(value, 0), "file")) : "";
                    if (!from.isEmpty()) {
                        includes.add(from);
                    }
                }
                default -> words(value, 0);
            }
        });
    }

    /** What is not looked at may still take variables. */
    private void words(Node node, int deep) {
        if (node instanceof ScalarNode) {
            word(node);
        } else if (node instanceof SequenceNode all && deep < 8) {
            all.getValue().forEach(one -> words(one, deep + 1));
        } else if (node instanceof MappingNode && deep < 8) {
            entries(node, 0).values().forEach(one -> words(one.getValueNode(), deep + 1));
        }
    }

    private void ports(Making its, Node node) {
        Where where = where(node, node);
        if (node instanceof MappingNode) {
            Map<String, NodeTuple> keys = entries(node, 0);
            String protocol = word(value(keys, "protocol"));
            String out = word(value(keys, "published"));
            String in = word(value(keys, "target"));
            port(its, word(value(keys, "host_ip")), out, in, protocol.isEmpty() ? "tcp" : protocol, out.isEmpty() ? in : out + ":" + in, where);
            return;
        }
        String said = word(node);
        int slash = said.indexOf('/');
        String protocol = slash < 0 ? "tcp" : said.substring(slash + 1);
        String left = slash < 0 ? said : said.substring(0, slash);
        int last = left.lastIndexOf(':');
        String in = left.substring(last + 1);
        String rest = last < 0 ? "" : left.substring(0, last);
        int first = rest.lastIndexOf(':');
        String out = first < 0 || rest.endsWith("]") ? rest.endsWith("]") ? "" : rest : rest.substring(first + 1);
        String address = rest.endsWith("]") ? rest : first < 0 ? "" : rest.substring(0, first);
        port(its, address, out, in, protocol, said, where);
    }

    private static void port(Making its, String address, String out, String in, String protocol, String raw, Where where) {
        Matcher inside = SPAN.matcher(in);
        Matcher outside = SPAN.matcher(out);
        if (!inside.matches()) {
            its.ports.add(new Port(address, 0, 0, protocol, raw, where));
            return;
        }
        int target = Integer.parseInt(inside.group(1));
        int more = inside.group(2) == null ? 0 : Math.max(0, Integer.parseInt(inside.group(2)) - target);
        int port = outside.matches() ? Integer.parseInt(outside.group(1)) : 0;
        String who = address.equals("0.0.0.0") ? "" : address;
        for (int i = 0; i <= Math.min(more, RANGE); i++) {
            its.ports.add(new Port(who, port == 0 ? 0 : port + i, target + i, protocol, raw, where));
        }
    }

    private void give(Making its, Node node) {
        Where where = where(node, node);
        if (node instanceof MappingNode) {
            Map<String, NodeTuple> keys = entries(node, 0);
            String kind = word(value(keys, "type"));
            String at = word(value(keys, "target"));
            its.gives.put(at, new Give(word(value(keys, "source")), at, truth(value(keys, "read_only")), kind.isEmpty() ? "volume" : kind, where));
            return;
        }
        String said = word(node);
        String[] part = said.split(":");
        if (part.length == 1) {
            its.gives.put(said, new Give("", said, false, "volume", where));
            return;
        }
        boolean folder = part[0].startsWith("/") || part[0].startsWith(".") || part[0].startsWith("~") || part[0].isEmpty();
        its.gives.put(part[1], new Give(part[0], part[1], part.length > 2 && List.of(part[2].split(",")).contains("ro"), folder ? "bind" : "volume",
                where));
    }

    private void variables(Making its, Node node) {
        if (node instanceof MappingNode) {
            entries(node, 0).forEach((key, tuple) -> {
                Node value = tuple.getValueNode();
                boolean none = value instanceof ScalarNode one && one.isPlain() && List.of("", "~", "null").contains(one.getValue());
                variable(its, key, none ? null : value instanceof ScalarNode one ? one.getValue() : "", where(tuple.getKeyNode(), value), value);
            });
            return;
        }
        for (Node one : list(node)) {
            if (one instanceof ScalarNode said) {
                int equal = said.getValue().indexOf('=');
                variable(its, equal < 0 ? said.getValue().strip() : said.getValue().substring(0, equal), equal < 0 ? null
                        : said.getValue().substring(equal + 1), where(one, one), one);
            }
        }
    }

    private void variable(Making its, String key, String raw, Where where, Node node) {
        if (raw == null) {
            its.variables.put(key, new Var(key, env.get(key), null, Set.of(), where));
            return;
        }
        its.variables.put(key, new Var(key, fill(raw, node), raw, Filled.uses(raw).keySet(), where));
    }

    private Check check(Map<String, NodeTuple> keys) {
        if (truth(value(keys, "disable"))) {
            return new Check("", "", 0, "");
        }
        Node test = value(keys, "test");
        String line;
        if (test instanceof SequenceNode all) {
            List<String> part = words(all);
            String how = part.isEmpty() ? "" : part.get(0);
            line = how.equals("NONE") ? "" : how.equals("CMD") || how.equals("CMD-SHELL") ? String.join(" ", part.subList(1, part.size()))
                    : String.join(" ", part);
        } else {
            line = word(test);
        }
        String retries = word(value(keys, "retries"));
        return line.isEmpty() && test == null ? null : new Check(line, word(value(keys, "interval")),
                retries.matches("\\d{1,4}") ? Integer.parseInt(retries) : 0,
                word(value(keys, "start_period")));
    }

    // Whether two texts say the same

    /**
     * What each service is told, whatever way it is written, with the networks and the volumes it uses and the values of its variables:
     * a service that is told the same is not made again.
     */
    public static Map<String, Object> shapes(List<String> texts, Map<String, String> env) {
        Map<String, List<Object>> all = new LinkedHashMap<>();
        Map<String, Object> around = new LinkedHashMap<>();
        for (String text : texts) {
            Node root;
            try {
                LoaderOptions options = new LoaderOptions();
                options.setCodePointLimit(4_000_000);
                root = new Yaml(options).compose(new StringReader(text));
            } catch (YAMLException wrong) {
                return Map.of();
            }
            ComposeRead read = new ComposeRead(env);
            Map<String, NodeTuple> top = read.entries(root, 0);
            for (String kind : List.of("networks", "volumes")) {
                read.entries(value(top, kind), 0).forEach((key, tuple) -> around.merge(kind + " " + key, read.plain(tuple.getValueNode(), 0),
                        (one, two) -> List.of(one, two)));
            }
            read.entries(value(top, "services"), 0).forEach((key, tuple) -> all.computeIfAbsent(key, any -> new ArrayList<>())
                    .add(read.plain(tuple.getValueNode(), 0)));
        }
        ComposeFile file = of(texts, env);
        Map<String, Object> shapes = new LinkedHashMap<>();
        all.forEach((key, its) -> {
            Service service = file.service(key);
            List<Object> told = new ArrayList<>(its);
            service.networks().forEach(one -> told.add("net " + around.get("networks " + one)));
            service.gives().stream().filter(Give::named).forEach(one -> told.add("vol " + around.get("volumes " + one.source())));
            if (service.envFiles().stream().anyMatch(one -> one.equals(".env") || one.equals("./.env"))) {
                told.add(Map.copyOf(env));
            }
            shapes.put(key, told);
        });
        return shapes;
    }

    private Object plain(Node node, int deep) {
        if (node instanceof MappingNode && deep < 20) {
            Map<String, Object> all = new LinkedHashMap<>();
            entries(node, 0).forEach((key, tuple) -> all.put(key, plain(tuple.getValueNode(), deep + 1)));
            return all;
        }
        return node instanceof SequenceNode list && deep < 20 ? list.getValue().stream().map(one -> plain(one, deep + 1)).toList() : word(node);
    }

    // Figures

    /** Such as 512m, 1.5g or 1073741824. */
    static long size(String text) {
        Matcher its = Pattern.compile("(?i)([0-9]+(?:\\.[0-9]+)?)\\s*([kmgt]?)i?b?").matcher(text.strip());
        if (!its.matches()) {
            return 0;
        }
        String unit = its.group(2).toLowerCase(java.util.Locale.ROOT);
        return (long) (Double.parseDouble(its.group(1)) * (1L << 10 * (unit.isEmpty() ? 0 : "kmgt".indexOf(unit) + 1)));
    }

    private static double figure(String text) {
        return text.strip().matches("\\d+(\\.\\d+)?|\\.\\d+") ? Double.parseDouble(text.strip()) : 0;
    }

    // What the text is made of

    private boolean outside(Map<String, NodeTuple> its) {
        Node external = value(its, "external");
        return external instanceof MappingNode || truth(external);
    }

    private boolean truth(Node node) {
        return node instanceof ScalarNode && List.of("true", "yes", "on").contains(word(node).toLowerCase(java.util.Locale.ROOT));
    }

    private static Node value(Map<String, NodeTuple> keys, String wanted) {
        return keys.containsKey(wanted) ? keys.get(wanted).getValueNode() : null;
    }

    /** What stands under a key: its own, over those it takes from elsewhere with {@code <<}. */
    private Map<String, NodeTuple> entries(Node node, int deep) {
        Map<String, NodeTuple> all = new LinkedHashMap<>();
        if (!(node instanceof MappingNode its) || deep > 8) {
            return all;
        }
        for (NodeTuple tuple : its.getValue()) {
            if (!(tuple.getKeyNode() instanceof ScalarNode key)) {
                continue;
            }
            if (key.getValue().equals("<<")) {
                List<Node> from = tuple.getValueNode() instanceof SequenceNode many ? many.getValue() : List.of(tuple.getValueNode());
                from.forEach(one -> entries(one, deep + 1).forEach(all::putIfAbsent));
                continue;
            }
            NodeTuple before = all.put(key.getValue(), tuple);
            if (before != null && its.getValue().contains(before) && broken == null) {
                broken = new Broken(key.getStartMark().getLine() + 1, key.getValue() + " is there twice");
            }
        }
        return all;
    }

    private static List<Node> list(Node node) {
        return node instanceof SequenceNode all ? all.getValue() : node == null ? List.of() : List.of(node);
    }

    private List<String> words(Node node) {
        return list(node).stream().filter(ScalarNode.class::isInstance).map(this::word).toList();
    }

    /** A command: one line, or its words one by one. */
    private String line(Node node) {
        if (node instanceof SequenceNode) {
            return String.join(" ", words(node).stream().map(one -> one.isEmpty() || one.matches(".*[\\s\"'].*") ? "'" + one.replace("'", "'\\''")
                    + "'" : one)
                    .toList());
        }
        return word(node).strip();
    }

    private Map<String, String> pairs(Node node) {
        Map<String, String> all = new LinkedHashMap<>();
        if (node instanceof MappingNode) {
            entries(node, 0).forEach((key, tuple) -> all.put(key, word(tuple.getValueNode())));
        } else {
            words(node).forEach(one -> {
                int equal = one.indexOf('=');
                all.put(equal < 0 ? one : one.substring(0, equal), equal < 0 ? null : one.substring(equal + 1));
            });
        }
        return all;
    }

    private String word(Node node) {
        return node instanceof ScalarNode one ? fill(one.getValue(), one) : "";
    }

    private String fill(String text, Node node) {
        return Filled.of(text, env, (variable, otherwise) -> {
            Used its = uses.computeIfAbsent(variable, any -> new Used());
            if (its.where == Where.NOWHERE) {
                its.where = where(node, node);
            }
            if (otherwise != null) {
                its.fallback = otherwise;
                its.told = true;
            }
            if (!reading.isEmpty()) {
                its.services.add(reading);
            }
        });
    }

    private Where where(Node from, Node to) {
        int first = from.getStartMark().getLine() + 1;
        boolean block = to instanceof CollectionNode<?> many && many.getFlowStyle() == DumperOptions.FlowStyle.BLOCK;
        int last = to.getEndMark().getLine() + (block || to.getEndMark().getColumn() == 0 ? 0 : 1);
        while (last > first && last <= lines.length && (lines[last - 1].isBlank() || lines[last - 1].strip().startsWith("#"))) {
            last--;
        }
        return new Where(file, first, Math.max(first, last));
    }
}
