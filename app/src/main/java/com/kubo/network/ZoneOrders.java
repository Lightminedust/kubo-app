package com.kubo.network;

import com.kubo.files.ShellQuote;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.FirewallRule.Action;
import com.kubo.model.network.FirewallRule.Place;
import com.kubo.model.network.FirewallRule.Way;
import com.kubo.wiring.Ranges;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What firewalld is told for somebody to come in by a port, or not to any more.
 *
 * <p>What lets them in, or keeps them out, is taken out of their zone when it is about this port alone. When what is left still says the
 * contrary, it is about others too: a rule of their own is put before it.
 */
public final class ZoneOrders {

    /**
     * One thing that comes into a zone, or goes out of it.
     *
     * @param element how firewalld names it: {@code port=8080/tcp}, {@code service=ssh}, {@code rich-rule=rule ...}
     * @param seconds how long it stays, 0 for good
     */
    public record Order(String zone, boolean comes, String element, long seconds) {

        /** Now, as somebody would type it. */
        public String now() {
            return "firewall-cmd " + arguments();
        }

        /** After a restart. */
        public String kept() {
            return "firewall-cmd --permanent " + arguments();
        }

        /** The two of them in one line, as a manual writes what is given with and without a word. */
        public String both() {
            return "firewall-cmd " + BOTH + arguments();
        }

        /** What firewall-cmd is given, without saying for when. */
        public String arguments() {
            int equal = element.indexOf('=');
            String value = element.substring(equal + 1);
            return "--zone=" + word(zone) + " --" + (comes ? "add-" : "remove-") + element.substring(0, equal) + "=" + word(value)
                    + (comes && seconds > 0 ? " --timeout=" + seconds : "");
        }

        /** What takes it back. */
        public Order back() {
            return new Order(zone, !comes, element, 0);
        }

        private static String word(String value) {
            return value.matches("[\\w./:=@%+-]+") ? value : ShellQuote.quote(value);
        }
    }

    private static final String BOTH = "[--permanent] ";

    /** What {@link Order#both} stands for, as somebody would type it. */
    public static String spelled(String order) {
        return order.contains(BOTH) ? order.replace(BOTH, "") + " && " + order.replace(BOTH, BOTH.substring(1, BOTH.length() - 2) + " ") : order;
    }

    private final Firewall wall;
    private final List<FirewallRule> rules;
    private final List<Order> come = new ArrayList<>();
    private final List<Order> go = new ArrayList<>();
    /** What is open already, and is to be from now on for as long as this says. */
    private final List<Order> again = new ArrayList<>();

    /** @param wall as it was read: a rule that was made since then is not known */
    public ZoneOrders(Firewall wall) {
        this.wall = wall;
        this.rules = new ArrayList<>(wall.rules().stream().filter(FirewallRule::comesIn).toList());
    }

    /** The orders, those that let in or keep out before those that take out: nobody is left outside in between. */
    public List<Order> orders() {
        return Stream.concat(come.stream(), go.stream()).toList();
    }

    /** What the firewall says once they are followed, in the order it is asked. */
    public List<FirewallRule> rules() {
        return List.copyOf(rules);
    }

    /** Them all, one after the other, now and after a restart. */
    public static String script(List<Order> orders) {
        return orders.isEmpty() ? "true" : orders.stream().map(order -> order.seconds() > 0 ? order.now() : order.now() + " && " + order.kept())
                .collect(Collectors.joining(" && "));
    }

    /** The zone everybody comes by. */
    public String outside() {
        return wall.zones().stream().filter(Firewall.Zone::outside).map(Firewall.Zone::name).findFirst().orElse("public");
    }

    /** The zone one is in who comes by an interface. Docker puts each network it makes in its own. */
    public String by(String link) {
        return wall.zones().stream().filter(zone -> zone.links().contains(link)).findFirst().or(() -> wall.zones().stream()
                .filter(zone -> zone.name().equals("docker")).findFirst()).map(Firewall.Zone::name).orElse(outside());
    }

    /** The zone an address is in, or a network. */
    public String of(String source) {
        return wall.zones().stream().filter(zone -> zone.sources().stream().anyMatch(one -> one.equals(source) || Ranges.holds(one, source)))
                .map(Firewall.Zone::name).findFirst().orElse(outside());
    }

    /**
     * Lets somebody in by a port, or keeps them out.
     *
     * @param zone    the one they are in
     * @param source  their address or their network, empty for everybody in the zone
     * @param seconds how long it holds, 0 for good
     */
    public void let(String zone, String source, int port, String protocol, boolean in, long seconds) {
        for (FirewallRule rule : List.copyOf(rules)) {
            if (its(rule, zone, source) && rule.action().letsThrough() != in && own(rule, port, protocol) && !rule.place().element().isEmpty()) {
                out(rule);
            }
        }
        FirewallRule first = null;
        boolean said = true;
        for (boolean six : source.isEmpty() ? List.of(false, true) : List.of(source.contains(":"))) {
            FirewallRule rule = decides(zone, source, port, protocol, six);
            boolean now = rule == null ? zone.equals(outside()) && wall.defaults().letsEverythingIn() : rule.action().letsThrough();
            if (now != in) {
                said = false;
                first = rule != null && (first == null || rank(rule) < rank(first)) ? rule : first;
            }
        }
        if (!said) {
            in(zone, source, port, protocol, in, seconds, first);
        }
    }

    /**
     * Opens a port to somebody, for a time or for good. What opened it to them already is asked anew: firewalld keeps to
     * the first time it was told, and takes out at its end what was asked for good since.
     */
    public void open(String zone, String source, int port, String protocol, long seconds) {
        int before = come.size();
        let(zone, source, port, protocol, true, seconds);
        if (come.size() > before) {
            return;
        }
        rules.stream().filter(rule -> its(rule, zone, source) && rule.action().letsThrough() && own(rule, port, protocol))
                .map(rule -> rule.place().element()).filter(element -> element.startsWith("port=") || element.startsWith("rich-rule="))
                .distinct().forEach(element -> again.add(new Order(zone, true, element, seconds)));
    }

    /** All there is to do, one after the other. */
    public String script() {
        return Stream.concat(orders().isEmpty() && !again.isEmpty() ? Stream.empty() : Stream.of(script(orders())), again.stream().map(order ->
                order.back().now() + " && " + order.now() + " && " + (order.seconds() > 0 ? order.back() : order).kept())).collect(Collectors.joining(" && "));
    }

    /** Keeps somebody out by a rule that says so, even where nothing lets them in. */
    public void refuse(String zone, String source, int port, String protocol) {
        let(zone, source, port, protocol, false, 0);
        if (come.isEmpty() && rules.stream().noneMatch(rule -> its(rule, zone, source) && !rule.action().letsThrough()
                && own(rule, port, protocol))) {
            in(zone, source, port, protocol, false, 0, null);
        }
    }

    /** Takes out what lets somebody in by a port when it is about nobody else: what lets others in still may let them. */
    public void forget(String zone, String source, int port, String protocol) {
        for (FirewallRule rule : List.copyOf(rules)) {
            if (its(rule, zone, source) && rule.action().letsThrough() && own(rule, port, protocol) && !rule.place().element().isEmpty()) {
                out(rule);
            }
        }
    }

    /** Takes out one thing a zone says. */
    public void out(FirewallRule rule) {
        String zone = rule.place().zone();
        String element = rule.place().element();
        rules.removeIf(one -> one.place().zone().equals(zone) && one.place().element().equals(element));
        if (!come.removeIf(order -> order.zone().equals(zone) && order.element().equals(element))) {
            go.add(new Order(zone, false, element, 0));
        }
    }

    /** @param before the rule that says the contrary, which this one has to be asked before; null when none does */
    private void in(String zone, String source, int port, String protocol, boolean in, long seconds, FirewallRule before) {
        int against = before == null ? 0 : FirewalldReading.priority(before.place().element());
        boolean refuses = before != null && !before.action().letsThrough();
        // What refuses is asked before what lets in, and what was given a priority below 0 before both.
        int priority = before == null ? 0 : in ? refuses && against <= 0 ? against - 1 : 0 : against < 0 ? against - 1 : 0;
        String element = in && source.isEmpty() && priority == 0 ? "port=" + port + "/" + protocol : "rich-rule=rule "
                + (priority == 0 ? "" : "priority=\"" + priority + "\" ") + (source.isEmpty() ? "" : "family=\"" + (source.contains(":") ? "ipv6"
                : "ipv4") + "\" source address=\"" + source + "\" ") + "port port=\"" + port + "\" protocol=\"" + protocol + "\" "
                + (in ? "accept" : "drop");
        FirewallRule rule = new FirewallRule(0, port + "/" + protocol, in ? Action.ALLOW : Action.DENY, source.isEmpty() ? "Anywhere" : source,
                source.contains(":"), List.of(port), new Place(Way.IN, List.of(), zone.equals(outside()), zone, element, protocol,
                source.isEmpty()));
        int at = 0;
        while (at < rules.size() && !(rules.get(at).place().zone().equals(zone) && rank(rules.get(at)) > rank(rule))) {
            at++;
        }
        rules.add(at, rule);
        if (!go.removeIf(order -> order.zone().equals(zone) && order.element().equals(element))) {
            come.add(new Order(zone, true, element, seconds));
        }
    }

    /** What is asked first of somebody: their address, then their port. */
    private FirewallRule decides(String zone, String source, int port, String protocol, boolean six) {
        return rules.stream().filter(rule -> rule.place().zone().equals(zone) && rule.covers(port) && rule.speaks(protocol)
                && (rule.place().both() || rule.v6() == six) && (rule.anySource() || !source.isEmpty() && (rule.source().equals(source)
                || Ranges.holds(rule.source(), source)))).findFirst().orElse(null);
    }

    /** Where a rule comes among those of its zone. */
    private static long rank(FirewallRule rule) {
        int priority = FirewalldReading.priority(rule.place().element());
        boolean target = rule.place().element().isEmpty() && rule.everything() && rule.anySource();
        return target ? Long.MAX_VALUE : priority < 0 ? priority : priority > 0 ? priority + 1L : rule.action().letsThrough() ? 1 : 0;
    }

    private static boolean its(FirewallRule rule, String zone, String source) {
        return rule.place().zone().equals(zone) && (source.isEmpty() ? rule.anySource() : rule.source().equals(source));
    }

    /** Whether a rule is about this port alone, so that it can go without closing anything else. */
    private static boolean own(FirewallRule rule, int port, String protocol) {
        return rule.ports().equals(List.of(port)) && rule.place().protocol().equals(protocol);
    }
}
