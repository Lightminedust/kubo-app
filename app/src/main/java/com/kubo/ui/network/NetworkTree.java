package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.Kin;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.Program;
import com.kubo.model.network.Programs;
import com.kubo.model.network.Risk;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Way;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import com.kubo.ui.network.ServerGrid.Lane;
import com.kubo.ui.network.ServerLines.Kind;
import com.kubo.ui.network.ServerLines.Line;
import com.kubo.ui.network.ServerLines.Link;
import com.kubo.ui.network.ServerLines.Mark;
import com.kubo.ui.network.ServerLines.Out;
import com.kubo.ui.network.ServerLines.Place;
import javafx.scene.input.MouseEvent;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The whole network of a server at once. A horizon crosses the picture, with the server's name on it: over it is what
 * is outside, under it all the server runs. The firewall stands on that line. From it one line goes down to each kind
 * of ports, dashed and crossed when it turns people back, and what goes round it opens beside it: a tunnel, a private
 * network. A program that calls another has a line to the port that answers, always to the right and with an arrow at
 * its end; light runs along it while they are connected. What is called outside is over the horizon.
 *
 * <p>Words keep one size. A heading folds what talks to nobody with a click; what does not fit scrolls.
 */
final class NetworkTree extends ServerMap {

    /** A right-click on a port, in screen coordinates. */
    record MenuRequest(Endpoint endpoint, double screenX, double screenY) {
    }

    /** A right-click anywhere that is not a port, in screen coordinates. */
    record SpaceMenu(double screenX, double screenY) {
    }

    /**
     * One line of the server.
     *
     * @param sign what its program is for, null when nobody knows
     * @param name what it is called
     * @param note what is said beside it, or under it when there is no room for both
     */
    private record Row(Line line, List<Mark> marks, Glyph.Kind sign, String name, Color ink, String note, Color noteInk) {
    }

    /**
     * The lines gathered under one heading.
     *
     * @param of    the tunnel or the private network it is, null for ports
     * @param said  what stands beside the heading: how many there are, or why nothing comes
     * @param quiet how many of them talk to nobody: those are put away with a click
     */
    private record Block(Kind kind, Object of, String title, Color colour, String said, Color saidInk, int quiet,
                         boolean open, List<Row> rows) {

        /** What its fold is remembered by. */
        String key() {
            return keyOf(kind, of);
        }
    }

    /**
     * Everything laid out for one size of the tile.
     *
     * @param bundles the calls that share a piece of their way, drawn together
     */
    private record Look(double w, double h, List<Block> blocks, ServerGrid grid, NetworkPlan plan,
                        List<List<Integer>> bundles) {
    }

    /** Where a port was drawn last, for the right click. */
    private record Placed(Endpoint endpoint, double x0, double y0, double x1, double y1) {
    }

    /**
     * What has to do with what is looked at.
     *
     * @param links the calls
     * @param lines the lines they go from and to
     * @param outs  what is outside
     */
    private record Focus(Set<Integer> links, Set<Place> lines, Set<Integer> outs) {
    }

    private static final Color DIM = MapSigns.DIM;
    static final Color MUTED = MapSigns.MUTED;

    static final Color ALERT = MapSigns.ALERT;
    static final Color AMBER = MapSigns.AMBER;
    static final Color CYAN = MapSigns.CYAN;
    static final Color VIOLET = MapSigns.VIOLET;
    /** The ports the firewall lets in for named addresses only. */
    static final Color SAPPHIRE = MapSigns.SAPPHIRE;
    static final Color GREEN = MapSigns.GREEN;
    static final Color HOUSE = MapSigns.HOUSE;
    static final Color TUNNEL = Color.web("#ff8fdc");
    private static final Color MAGENTA = MapSigns.MAGENTA;

    /** How long the picture takes to draw itself when the first answer lands, in seconds. */
    private static final double REVEAL_SECONDS = 1.6;
    private static final double FAR = MapSigns.FAR;
    /** Narrower than this, headings are said in a word. */
    private static final double NARROW = 520;
    /** How much of its colour a line has: plain, behind what is looked at, and a line nothing goes through. */
    private static final double PLAIN = 0.52;
    private static final double BEHIND = 0.15;
    private static final double HELD = 0.44;
    private static final int MOST_OPEN = 6;
    /** How wide the sign is of somebody who stands elsewhere on the map. */
    private static final double ALSO = 12;

    private final Map<String, Boolean> folds = new LinkedHashMap<>();
    private final List<Placed> placed = new ArrayList<>();
    private NetworkMap map = NetworkMap.empty();
    private ServerLines lines = ServerLines.of(NetworkMap.empty());
    private Programs programs = new Programs(List.of(), new Kin(Map.of(), List.of()));
    /** The ports somebody from outside is on now, by the program that answers. */
    private Set<List<Object>> visited = Set.of();
    private boolean read;
    private String hostname = t("server");
    private Endpoint selected;
    private Object chosen;
    private Look look;
    /** What its words were measured in. */
    private Style worn;
    /** When the first answer landed, on the clock the picture is drawn with; negative before. */
    private double since = -1;
    /** What is to be brought in sight at the next drawing. */
    private Endpoint wanted;
    /** The group just unfolded, to be brought in sight. */
    private String unfolded;
    private Focus focus;
    /** True while the small picture of the whole map is drawn: nothing on it is clicked, and no light runs. */
    private boolean small;
    /** What was on screen the last time somebody was told: the map as it is laid out, and how far it is scrolled. */
    private List<Object> seen = List.of();
    private Runnable onMoved = () -> {
    };
    private Runnable onFirewall = () -> {
    };

    private Consumer<Endpoint> onSelect = endpoint -> {
    };
    private Consumer<Object> onWay = way -> {
    };
    private Consumer<MenuRequest> onMenu = request -> {
    };
    private Consumer<SpaceMenu> onSpaceMenu = request -> {
    };

    // Wiring

    void setOnSelect(Consumer<Endpoint> onSelect) {
        this.onSelect = onSelect;
    }

    /**
     * Told what was clicked that is not a port: the {@link Edge} itself for the router, a private network, a tunnel
     * or a name it publishes, a {@link Program} that listens on nothing, a {@link ServerLines.Within}, what is
     * called outside as an {@link Out}.
     */
    void setOnWay(Consumer<Object> onWay) {
        this.onWay = onWay;
    }

    void setOnMenu(Consumer<MenuRequest> onMenu) {
        this.onMenu = onMenu;
    }

    void setOnSpaceMenu(Consumer<SpaceMenu> onSpaceMenu) {
        this.onSpaceMenu = onSpaceMenu;
    }

    /** Told when the firewall itself is clicked. */
    void setOnFirewall(Runnable onFirewall) {
        this.onFirewall = onFirewall;
    }

    /** Told when what is on screen is another part of the map, or another map. */
    void setOnMoved(Runnable onMoved) {
        this.onMoved = onMoved;
    }

    void setHostname(String hostname) {
        this.hostname = hostname == null || hostname.isBlank() ? t("server") : hostname;
        look = null;
    }

    String hostname() {
        return hostname;
    }

    void setMap(NetworkMap map) {
        this.map = map == null ? NetworkMap.empty() : map;
        this.lines = ServerLines.of(this.map);
        this.programs = new Programs(this.map.endpoints(), new Kin(Map.of(), List.of()));
        Set<List<Object>> visits = new HashSet<>();
        this.map.talks().visits().forEach(visit -> visits.add(List.of(visit.to(), visit.port())));
        this.visited = visits;
        if (!read) {
            since = System.nanoTime() / 1e9;
        }
        read = true;
        look = null;
        if (selected != null) {
            selected = this.map.listening().stream().filter(port -> same(port, selected)).findFirst().orElse(null);
        }
        chosen = found(chosen);
        paint();
    }

    /** The lines of the server and the calls between them, as they are drawn. */
    ServerLines lines() {
        return lines;
    }

    /** The same thing in the last reading: what it is stays, what is said of it may not. Null once it is gone. */
    Object found(Object way) {
        if (way instanceof Edge) {
            return edge().behind() ? edge() : null;
        }
        if (way instanceof Edge.Private network) {
            return edge().privates().stream().filter(one -> one.link().equals(network.link())).findFirst().orElse(null);
        }
        if (way instanceof Edge.Tunnel tunnel) {
            return edge().tunnels().stream().filter(one -> one.by().equals(tunnel.by())).findFirst().orElse(null);
        }
        if (way instanceof Edge.Passage passage) {
            return Stream.concat(edge().tunnels().stream().map(Edge.Tunnel::passages), edge()
                    .privates().stream().map(Edge.Private::serves)).flatMap(List::stream)
                    .filter(passage::equals).findFirst().orElse(null);
        }
        if (way instanceof Out out) {
            return lines.outs().stream().filter(one -> one.where() == out.where() && one.port() == out.port())
                    .findFirst().orElse(null);
        }
        if (way instanceof DockerNetwork network) {
            return map.naming().networks().stream().filter(one -> one.name().equals(network.name())).findFirst().orElse(null);
        }
        if (way instanceof Program || way instanceof ServerLines.Within || way instanceof ServerLines.Several) {
            // One of a network that is only counted there runs all the same.
            Program program = way instanceof Program one ? one : way instanceof ServerLines.Within within ? within.program() : null;
            boolean on = program != null && program.kind() == ServiceOwner.Kind.DOCKER && map.naming().withPorts()
                    .contains(program.name());
            return lines.groups().stream().flatMap(group -> group.lines().stream()).map(Line::what)
                    .filter(one -> one.equals(way) || one instanceof ServerLines.Several
                            && way instanceof ServerLines.Several).findFirst().orElse(on ? way : null);
        }
        return way;
    }

    void select(Endpoint endpoint) {
        if (endpoint != null) {
            chosen = null;
            if (!same(endpoint, selected)) {
                wanted = endpoint;
                folds.put(keyOf(ServerLines.kindOf(endpoint), null), true);
                look = null;
            }
        }
        selected = endpoint;
        paint();
    }

    /** Something chosen somewhere else than here: a name of a tunnel, a private network, the router, a program. */
    void choose(Object way) {
        selected = null;
        chosen = way;
        paint();
    }

    @Override
    protected boolean menu(MouseEvent event) {
        for (Placed port : placed) {
            if (event.getX() >= port.x0() && event.getX() <= port.x1() && event.getY() >= port.y0()
                    && event.getY() <= port.y1()) {
                select(port.endpoint());
                onSelect.accept(port.endpoint());
                onMenu.accept(new MenuRequest(port.endpoint(), event.getScreenX(), event.getScreenY()));
                return true;
            }
        }
        onSpaceMenu.accept(new SpaceMenu(event.getScreenX(), event.getScreenY()));
        return true;
    }

    private void pick(Endpoint port) {
        chosen = null;
        selected = same(port, selected) ? null : port;
        onSelect.accept(selected);
        paint();
    }

    private void pick(Object way) {
        selected = null;
        chosen = way;
        onWay.accept(way);
        paint();
    }

    /** Where somebody a network only names is really drawn; the network itself for those it names together. */
    private void pick(ServerLines.Also also, Object network) {
        Line its = also.programs().size() > 1 ? null : lines.of(also.programs().get(0));
        if (its == null) {
            pick(network);
        } else if (its.endpoint() != null) {
            pick(its.endpoint());
        } else {
            pick(its.what());
        }
    }

    private void nothing() {
        selected = null;
        chosen = null;
        onSelect.accept(null);
        paint();
    }

    private void fold(Block block) {
        folds.put(block.key(), !block.open());
        look = null;
        if (!block.open()) {
            unfolded = block.key();
            if (somethingPicked()) {
                // What was picked would leave the lines just asked for in the dark.
                nothing();
                return;
            }
        }
        paint();
    }

    // What there is to say

    private Edge edge() {
        return map.edge();
    }

    private static String keyOf(Kind kind, Object of) {
        return kind + (of instanceof Edge.Tunnel tunnel ? tunnel.by() : of instanceof Edge.Private network
                ? network.link() : of instanceof DockerNetwork network ? network.name() : "");
    }

    /** When there are many networks, only who talks is under each until one asks for the others. */
    private boolean open(ServerLines.Group group) {
        return folds.getOrDefault(keyOf(group.kind(), group.of()), group.kind() != Kind.NETWORK || lines.groups().stream()
                .filter(one -> one.kind() == Kind.NETWORK).count() <= MOST_OPEN);
    }

    private Look look(double w, double h) {
        Style its = Worn.in(this);
        if (look != null && look.w() == w && look.h() == h && worn == its) {
            return look;
        }
        worn = its;
        return Worn.as(this, () -> laid(w, h));
    }

    private Look laid(double w, double h) {
        List<Color> hues = lines.links().stream().map(this::hue).toList();
        ServerGrid grid = new ServerGrid(lines, hues, group -> !open(lines.groups().get(group)));
        List<Block> blocks = new ArrayList<>();
        for (int i = 0; i < lines.groups().size(); i++) {
            blocks.add(block(grid, i, w < NARROW));
        }
        // Ports are all as wide as the widest number, for the names to be under one another.
        double wide = Stream.concat(blocks.stream().flatMap(block -> block.rows().stream()).flatMap(row -> row.marks()
                .stream()).filter(mark -> mark.from() == mark.to()).map(Mark::words), lines.outs().stream()
                .map(out -> String.valueOf(out.port()))).mapToDouble(MapSigns::port).max().orElse(0);
        List<List<NetworkPlan.Ask>> asked = blocks.stream().map(block -> block.rows().stream().map(row ->
                new NetworkPlan.Ask(row.line().what() instanceof ServerLines.Also ? List.of(ALSO) : row.marks().stream()
                        .map(mark -> Math.max(wide, MapSigns.port(mark.words()))).toList(), wide(row.sign()),
                        width(row.name(), LABEL), width(row.note(), SMALL))).toList()).toList();
        List<NetworkPlan.Ask> outs = lines.outs().stream().map(out -> new NetworkPlan.Ask(out.port() == 0 ? List.of()
                : List.of(wide), wide(signOf(out)), width(calledAs(out), LABEL), width(many(out), SMALL))).toList();
        NetworkPlan plan = new NetworkPlan(lines, grid, new NetworkPlan.Asked(asked, blocks.stream().map(block ->
                width(block.title(), HEADING) + (block.said().isEmpty() ? 0 : 9 + width(block.said(), SMALL))
                        + (block.quiet() > 0 ? 16 : 0)).toList(), outs, signs()), w, h);
        look = new Look(w, h, blocks, grid, plan, bundles(plan));
        return look;
    }

    private NetworkPlan.Signs signs() {
        double wall = width(ServerMap.calledAs(map.firewall()), HEADING) + 8 + width(wallState(), SMALL) + 6;
        double router = !edge().behind() ? -1 : Math.max(width(t("local network"), HEADING), width(edge().lan(), SMALL));
        List<Double> doors = lines.groups().stream().filter(group -> group.way() != null).map(group -> group.of()
                instanceof Edge.Private network ? width(makerOf(network), HEADING) : 0).toList();
        return new NetworkPlan.Signs(Math.max(width(t("internet"), HEADING), width(waysIn(), SMALL)), router, wall,
                width(hostname, NAME), width(listening(), SMALL), doors);
    }

    /** The calls that share a piece of their way: they are one line there, whatever goes over the others. */
    private static List<List<Integer>> bundles(NetworkPlan plan) {
        List<List<Integer>> all = new ArrayList<>();
        List<Set<Lane>> lanes = new ArrayList<>();
        for (int i = 0; i < plan.wires().size(); i++) {
            List<Integer> bundle = new ArrayList<>();
            Set<Lane> its = new HashSet<>(plan.wires().get(i).route().lanes());
            for (int j = all.size() - 1; j >= 0; j--) {
                if (lanes.get(j).stream().anyMatch(its::contains)) {
                    bundle.addAll(all.remove(j));
                    its.addAll(lanes.remove(j));
                }
            }
            bundle.add(i);
            all.add(bundle);
            lanes.add(its);
        }
        return all;
    }

    private Block block(ServerGrid grid, int index, boolean narrow) {
        ServerLines.Group group = lines.groups().get(index);
        List<Row> rows = new ArrayList<>();
        int quiet = 0;
        for (int i = 0; i < group.lines().size(); i++) {
            Line line = group.lines().get(i);
            boolean talks = grid.talks(new Place(index, i));
            quiet += talks || group.way() != null ? 0 : 1;
            Said said = said(group, line);
            Color ink = inkOf(group, line);
            boolean away = !talks && (group.kind().inside() || group.kind() == Kind.SHIELDED);
            rows.add(new Row(line, line.marks(), signOf(line.what(), line.program(), map.naming()), nameOf(group, line),
                    away && ink == DIM ? ClickMap.MUTED : ink, said.words(), said.ink()));
        }
        Color colour = colourOf(group.kind());
        String said = "";
        Color ink = ClickMap.MUTED;
        if (group.of() instanceof Edge.Tunnel tunnel) {
            colour = tunnel.cut() ? MUTED : TUNNEL;
            said = tunnel.cut() ? t("not connected") : !tunnel.told() ? t("names not read") : "";
            ink = tunnel.cut() ? AMBER : MUTED;
        } else if (group.of() instanceof DockerNetwork network) {
            said = network.subnet() + (network.subnet().isEmpty() || narrow ? "" : "  " + stateOf(network))
                    + (quiet > 0 && !open(group) ? "  +" + quiet : "");
        } else if (group.kind().ported()) {
            said = String.valueOf(group.lines().stream().mapToInt(line -> 1 + line.others().size()).sum());
        } else if (quiet > 0 && !open(group)) {
            said = String.valueOf(quiet);
        }
        String title = title(group);
        return new Block(group.kind(), group.of(), narrow ? inShort(group.kind(), group.of(), title) : title, colour,
                said, ink, quiet, open(group), rows);
    }

    /** What stands beside the program of a port. */
    private record Said(String words, Color ink) {
    }

    private Said said(ServerLines.Group group, Line line) {
        if (line.what() instanceof Edge.Private network) {
            return new Said(network.name(), MUTED);
        }
        if (line.what() instanceof Edge.Passage passage) {
            // Where it leads is said by its line, when that is on the picture.
            boolean drawn = lines.links().stream().anyMatch(link -> lines.at(link.from()) == line);
            return new Said(drawn ? "" : passage.to(), MUTED);
        }
        if (line.endpoint() == null) {
            return new Said("", MUTED);
        }
        if (group.kind().ported()) {
            return said(line.endpoint());
        }
        // The names people type to get there, through the proxy that answers for it.
        List<Endpoint> ports = new ArrayList<>(List.of(line.endpoint()));
        ports.addAll(line.others());
        return new Said(hosts(ports.stream().flatMap(port -> map.waysTo(port).stream()).map(Way::host).distinct()
                .toList()), CYAN);
    }

    private static String hosts(List<String> hosts) {
        return hosts.isEmpty() ? "" : hosts.get(0) + (hosts.size() > 1 ? " +" + (hosts.size() - 1) : "");
    }

    /** The name people type to get there, how many a proxy answers to, or who is let in. */
    private Said said(Endpoint port) {
        int through = map.waysThrough(port).size();
        if (through > 0) {
            return new Said(through == 1 ? t("1 name") : t("{0} names", through), CYAN);
        }
        List<Way> to = map.waysTo(port);
        if (!to.isEmpty()) {
            return new Said(hosts(to.stream().map(Way::host).toList()), CYAN);
        }
        if (port.reach() == Endpoint.Reach.TRUSTED) {
            Set<String> who = new LinkedHashSet<>();
            map.firewall().trusted(port.port()).stream().map(FirewallRule::whom).forEach(who::add);
            return new Said(FirewallFlow.some(List.copyOf(who)), SAPPHIRE);
        }
        return new Said(port.socket().protocol() == com.kubo.model.server.ListeningPort.Protocol.UDP ? "udp" : "", MUTED);
    }

    private String nameOf(ServerLines.Group group, Line line) {
        if (line.endpoint() != null) {
            return name(line.endpoint());
        }
        if (line.what() instanceof ServerLines.Several several) {
            return t("{0} more", several.programs().size());
        }
        if (line.what() instanceof ServerLines.Also also) {
            return also.programs().size() > 1 ? t("{0} more", also.programs().size()) : name(also.programs().get(0),
                    map.naming());
        }
        if (line.what() instanceof Edge.Tunnel tunnel) {
            return t("{0} more", tunnel.passages().size() - group.lines().size() + 1);
        }
        return line.what() instanceof Edge.Passage passage ? passage.host() : line.what() instanceof Edge.Private
                network ? network.address() : name(line.program(), map.naming());
    }

    private static Color inkOf(ServerLines.Group group, Line line) {
        if (line.what() instanceof Edge.Passage) {
            return group.of() instanceof Edge.Private ? DIM : ((Edge.Tunnel) group.of()).cut() ? MUTED
                    : TUNNEL.interpolate(TEXT, 0.6);
        }
        if (line.what() instanceof Edge.Private) {
            return SAPPHIRE.interpolate(TEXT, 0.5);
        }
        return line.program() != null && line.program().known() ? DIM : MUTED;
    }

    private String name(Endpoint endpoint) {
        return name(programs.of(endpoint), map.naming());
    }

    /** What a program is called on the picture. */
    static String name(Program program, Naming naming) {
        return switch (program.kind()) {
            case UNKNOWN -> t("unknown");
            case DOCKER -> naming.called(program.name());
            case PM2, SYSTEM -> program.name();
        };
    }

    private static String title(ServerLines.Group group) {
        return switch (group.kind()) {
            case TUNNEL -> t("{0} tunnel", ((Edge.Tunnel) group.of()).by());
            case MEMBERS -> t("members only");
            case NETWORK -> ((DockerNetwork) group.of()).name();
            default -> title(group.kind());
        };
    }

    private static String title(Kind kind) {
        return switch (kind) {
            case EXPOSED -> t("exposed to the internet");
            case OPEN -> t("open to the internet");
            case LAN -> t("open to the local network");
            case TRUSTED -> t("trusted only");
            case UNREAD -> t("needs root");
            case SHIELDED -> t("behind the firewall");
            case CALLERS -> t("no port");
            case PRIVATE -> t("private network");
            case LOCAL -> t("this machine only");
            case DOCKER -> t("docker network");
            case TUNNEL, MEMBERS, NETWORK -> "";
        };
    }

    /** How far a port reaches, in the words of its heading. */
    static String reachOf(Endpoint endpoint) {
        return title(ServerLines.kindOf(endpoint));
    }

    /** Whether who is on it goes out. */
    static String stateOf(DockerNetwork network) {
        return network.internal() ? Words.context("network", "closed") : Words.context("network", "open");
    }

    /** The same in one word or two, for a narrow window. */
    private static String inShort(Kind kind, Object of, String title) {
        return switch (kind) {
            case EXPOSED -> Words.context("ports", "exposed");
            case OPEN -> Words.context("ports", "open");
            case LAN -> t("local network");
            case TRUSTED -> Words.context("ports", "trusted");
            case SHIELDED -> Words.context("ports", "shielded");
            case PRIVATE -> Words.context("ports", "private");
            case LOCAL -> Words.context("ports", "local");
            case TUNNEL -> of instanceof Edge.Tunnel tunnel ? tunnel.by() : title;
            case UNREAD, MEMBERS, CALLERS, NETWORK, DOCKER -> title;
        };
    }

    // Drawing

    @Override
    protected double content(double width) {
        return read ? look(width, getHeight()).plan().tall() * look.plan().scale() : 0;
    }

    @Override
    protected double across(double width) {
        return read ? look(width, getHeight()).plan().wide() * look.plan().scale() : 0;
    }

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        placed.clear();
        if (!read) {
            return;
        }
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        Look now = look(w, h);
        reach(now);
        if (selected != null || chosen != null) {
            hit(0, 0, w, h, this::nothing);
        }
        double done = since < 0 || t < since ? 1 : Math.min(1, (t - since) / REVEAL_SECONDS);
        focus = somethingPicked() ? focused() : null;
        gc.save();
        gc.translate(-slide(), -offset());
        picture(gc, now, t, done);
        gc.restore();
        List<Object> sees = List.of(now, offset(), slide());
        if (seen.isEmpty() || seen.get(0) != now || !seen.equals(sees)) {
            seen = sees;
            onMoved.run();
        }
    }

    private void picture(Brush gc, Look now, double t, double done) {
        gc.save();
        gc.scale(now.plan().scale(), now.plan().scale());
        horizon(gc, now.plan(), done);
        sky(gc, now, t, done);
        ways(gc, now, t, done);
        calls(gc, now, t, done);
        for (int i = 0; i < now.blocks().size(); i++) {
            block(gc, now, i, MapSigns.share(done, 0.35, 0.8, i, now.blocks().size(), 0.25));
        }
        outside(gc, now, MapSigns.share(done, 0.5, 0.8, 0, 1, 0.3));
        doors(gc, now, done);
        gc.restore();
    }

    // Larger than its tile

    /** Whether so much of the map is off screen that nobody sees it as a whole. */
    boolean vast() {
        return read && WholeMap.Fit.vast(across(getWidth()), content(getWidth()), getWidth(), getHeight());
    }

    /** How all of it goes in this room, and where what is on screen is on it. */
    WholeMap.Fit fit(double w, double h) {
        return WholeMap.Fit.of(w, h, across(getWidth()), content(getWidth()), slide(), offset(), getWidth(), getHeight());
    }

    /** All of it, wherever it is scrolled to, for a second picture. */
    void whole(Brush gc) {
        if (!read) {
            return;
        }
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        small = true;
        try {
            picture(gc, look(getWidth(), getHeight()), 0, 1);
        } finally {
            small = false;
        }
    }

    void moveTo(double slide, double offset) {
        slideTo(slide);
        scrollTo(offset);
        paint();
    }

    void moveBy(double aside, double down) {
        moveTo(slide() + aside, offset() + down);
    }

    /** Light on a line, which the small picture has none of. */
    private void runs(Brush gc, Strand strand, Color colour, int count, double t, double offset) {
        if (!small) {
            light(gc, strand, colour, count, t, offset);
        }
    }

    /** What a click does on a piece of the picture, wherever it was moved to. True when the pointer is on it. */
    private boolean at(double x, double y, double wide, double tall, Runnable act) {
        double scale = look.plan().scale();
        return !small && hit(x * scale - slide(), y * scale - offset(), wide * scale, tall * scale, act);
    }

    private boolean under(double x, double y, double wide, double tall) {
        double scale = look.plan().scale();
        return !small && over(x * scale - slide(), y * scale - offset(), wide * scale, tall * scale);
    }

    /** Remembers where a port is drawn, for a right click. */
    private void place(Endpoint port, double x, double y, double wide, double tall) {
        double scale = look.plan().scale();
        double left = x * scale - slide();
        double top = y * scale - offset();
        if (!small) {
            placed.add(new Placed(port, left, top, left + wide * scale, top + tall * scale));
        }
    }

    /** Scrolls to the group just unfolded, or to the port chosen somewhere else, once its place is known. */
    private void reach(Look now) {
        double scale = now.plan().scale();
        String shown = unfolded;
        unfolded = null;
        for (int i = 0; shown != null && i < now.blocks().size(); i++) {
            if (now.blocks().get(i).key().equals(shown) && now.plan().heads().containsKey(i)) {
                int index = i;
                double top = now.plan().heads().get(i).y() - 20;
                double bottom = now.plan().nodes().entrySet().stream().filter(one -> one.getKey().group() == index)
                        .mapToDouble(one -> one.getValue().bottom()).max().orElse(top + 40);
                reveal(top * scale, Math.min((bottom + 16) * scale, top * scale + getHeight()));
            }
        }
        if (wanted == null) {
            return;
        }
        Endpoint port = wanted;
        wanted = null;
        now.plan().nodes().forEach((place, node) -> {
            if (holds(lines.at(place), port)) {
                reveal((node.top() - 20) * scale, (node.bottom() + 20) * scale);
                revealAcross((node.x() - 20) * scale, (node.right() + 20) * scale);
            }
        });
    }

    private static boolean holds(Line line, Endpoint port) {
        return line.endpoint() != null && same(line.endpoint(), port)
                || line.others().stream().anyMatch(one -> same(one, port));
    }

    // Lines

    /** A line in a colour of its own, not a clear one: where many go together, it is the same line. */
    private static Color mixed(Color colour, double strength) {
        return Worn.over(colour, strength);
    }

    private void sheath(Brush gc, Strand strand, Color colour, double strength) {
        if (small) {
            return;
        }
        gc.setLineDashes();
        gc.setStroke(mixed(colour, strength * 0.2));
        gc.setLineWidth(3.4);
        strand.stroke(gc);
    }

    private void core(Brush gc, Strand strand, Color colour, double strength, boolean dashed) {
        gc.setStroke(mixed(colour, strength));
        gc.setLineWidth(small ? 2 : strength >= 1 ? 1.4 : 1);
        if (dashed) {
            gc.setLineDashes(3, 5);
        }
        strand.stroke(gc);
        gc.setLineDashes();
    }

    private static double strength(Shown how) {
        return switch (how) {
            case LIT -> 1;
            case PLAIN -> PLAIN;
            case FAR -> BEHIND;
        };
    }

    // The horizon, and what is over it

    private void horizon(Brush gc, NetworkPlan plan, double done) {
        double shown = MapSigns.share(done, 0, 0.35, 0, 1, 0.35);
        double y = plan.horizon();
        double left = 14;
        double right = plan.wide() - 14;
        line(gc, left, y, left + (right - left) * shown, y, mixed(CYAN, 0.42));
        gc.setGlobalAlpha(MapSigns.share(done, 0.15, 0.45, 0, 1, 0.3));
        double wall = plan.wall();
        Color colour = colourOfFirewall(map.firewall());
        double name = width(ServerMap.calledAs(map.firewall()), HEADING);
        boolean hot = at(wall - 6, y - 10, name + 14 + width(wallState(), SMALL) + 6, 20, onFirewall);
        MapSigns.onEdge(gc, ServerMap.calledAs(map.firewall()) + " ", wall, y, hot ? colour.interpolate(TEXT, 0.4) : colour, HEADING);
        MapSigns.onEdge(gc, wallState(), wall + name + 8, y, hot ? TEXT : ClickMap.MUTED, SMALL);
        MapSigns.onEdge(gc, cut(hostname, NAME, plan.hostRoom()), plan.hostX(), y, CYAN, NAME);
        if (plan.countX() >= 0) {
            MapSigns.onEdge(gc, listening(), plan.countX(), y, ClickMap.MUTED, SMALL);
        }
        if (lines.groups().isEmpty()) {
            write(gc, t("nothing is listening"), plan.ring(), y + 44, ClickMap.MUTED, SMALL);
        }
        gc.setGlobalAlpha(1);
    }

    private String listening() {
        return t("{0} listening", map.listening().size());
    }

    /** Where people come from: the internet, the router of the house, the sign of each private network. */
    private void sky(Brush gc, Look now, double t, double done) {
        NetworkPlan plan = now.plan();
        double x = plan.axis();
        double r = plan.earth();
        double y = plan.earthY();
        double shown = MapSigns.share(done, 0, 0.2, 0, 1, 0.2);
        double line = MapSigns.share(done, 0.12, 0.34, 0, 1, 0.22);
        boolean came = !visited.isEmpty();
        for (int i = 0; i < now.blocks().size(); i++) {
            if (plan.door(i) >= 0) {
                door(gc, plan, now.blocks().get(i), i, t, line);
            }
        }
        double wall = plan.horizon() - NetworkPlan.SHIELD_TALL / 2;
        if (edge().behind()) {
            double top = plan.routerY() - MapSigns.ROUTER_TALL / 2;
            MapSigns.down(gc, x, y + r, top, edge().seen(), line, t);
            way(gc, Strand.line(x, plan.routerY() + MapSigns.ROUTER_TALL / 2, x, wall), HOUSE, line, came, t);
            router(gc, x, plan.routerY(), plan.router(), line);
        } else {
            way(gc, Strand.line(x, y + r, x, wall), MAGENTA, line, came, t);
        }
        Earth.draw(gc, x, y, r * (0.7 + 0.3 * shown), t, faded(MAGENTA, shown));
        gc.setGlobalAlpha(shown);
        write(gc, t("internet"), x + r + 12, y - 10, MAGENTA, HEADING);
        write(gc, waysIn(), x + r + 12, y + 5, ClickMap.MUTED, SMALL);
        gc.setGlobalAlpha(1);
    }

    /** A line of the sky, with light on it while somebody is there. */
    private void way(Brush gc, Strand whole, Color colour, double drawn, boolean lit, double t) {
        Strand strand = whole.upTo(drawn);
        sheath(gc, strand, colour, 0.6);
        core(gc, strand, colour, 0.6, false);
        if (lit && drawn >= 1) {
            runs(gc, whole, colour, 1, t, 0);
        }
    }

    /** What goes round the firewall: from the Earth through a tunnel, or from the sign of a private network. */
    private void door(Brush gc, NetworkPlan plan, Block block, int group, double t, double drawn) {
        int door = plan.door(group);
        Shown how = shown(group);
        Strand whole = Strand.bent(NetworkPlan.ROUND, plan.way(door));
        if (block.of() instanceof Edge.Tunnel tunnel) {
            core(gc, whole.upTo(drawn), block.colour(), tunnel.cut() ? Math.min(HELD, strength(how)) : strength(how),
                    tunnel.cut());
            if (tunnel.cut() && drawn >= 1) {
                double[] middle = whole.at(whole.length() - (plan.horizon() - plan.earthY()) * 0.4);
                stop(gc, middle[0], middle[1], how == Shown.FAR ? mixed(AMBER, FAR) : AMBER);
            } else if (drawn >= 1 && how != Shown.FAR && talking(tunnel)) {
                runs(gc, whole, block.colour(), 1, t, 0.4);
            }
            return;
        }
        core(gc, whole.upTo(drawn), block.colour(), strength(how), false);
        double[] sign = plan.sign(door);
        double wide = NetworkPlan.SIGN_WIDE;
        Edge.Private network = (Edge.Private) block.of();
        double words = width(makerOf(network), HEADING);
        boolean hot = at(sign[0] - wide / 2 - 4, sign[1] - 10, wide + 14 + words, 20, () -> pick(network));
        gc.setGlobalAlpha(drawn * (how == Shown.FAR ? FAR : 1));
        MapSigns.mesh(gc, sign[0], sign[1], wide, network.equals(chosen), hot);
        write(gc, makerOf(network), sign[0] + wide / 2 + 8, sign[1], SAPPHIRE, HEADING);
        gc.setGlobalAlpha(1);
    }

    /** Whether somebody comes through a tunnel now: what it leads to is connected. */
    private boolean talking(Object way) {
        return lines.links().stream().anyMatch(link -> link.count() > 0
                && way.equals(lines.groups().get(link.from().group()).of()));
    }

    /** How many ports the internet reaches, or that nobody can tell. */
    private String waysIn() {
        List<Kind> kinds = map.listening().stream().map(ServerLines::kindOf).toList();
        long reachable = kinds.stream().filter(kind -> kind == Kind.EXPOSED || kind == Kind.OPEN).count();
        long unread = kinds.stream().filter(kind -> kind == Kind.UNREAD).count();
        if (reachable == 0 && (unread > 0 || edge().behind())) {
            return edge().behind() ? t("router not read") : t("{0} unknown", unread);
        }
        return (reachable == 1 ? t("1 way in") : t("{0} ways in", reachable))
                + (unread == 0 ? "" : " · " + t("{0} unknown", unread));
    }

    /** The box between the internet and the house: what it lets in is not known from here, only what was seen. */
    private void router(Brush gc, double x, double y, double words, double shown) {
        double wide = MapSigns.ROUTER_WIDE;
        double tall = MapSigns.ROUTER_TALL;
        boolean on = chosen instanceof Edge;
        double reach = Math.max(width(t("local network"), HEADING), width(edge().lan(), SMALL));
        boolean hot = at(x - wide / 2 - 4, y - tall / 2 - 4, words - x + wide / 2 + reach + 10, tall + 8,
                () -> pick(edge()));
        gc.setGlobalAlpha(shown);
        MapSigns.router(gc, x, y, on, hot);
        write(gc, t("local network"), words, edge().lan().isEmpty() ? y : y - 7, HOUSE, HEADING);
        write(gc, edge().lan(), words, y + 8, ClickMap.MUTED, SMALL);
        gc.setGlobalAlpha(1);
    }

    /** Its maker, and the interface when several of one kind can be there. */
    static String makerOf(Edge.Private network) {
        return switch (network.maker()) {
            case TAILSCALE -> "tailscale";
            case NETBIRD -> "netbird";
            case ZEROTIER -> "zerotier";
            case WIREGUARD -> "wireguard " + network.link();
        };
    }

    private String wallState() {
        return switch (map.firewall().state()) {
            case ACTIVE -> t("on · {0} open", map.openPorts().size());
            case INACTIVE -> t("off, lets everything in");
            case ABSENT -> t("none");
            case UNREADABLE, UNRECOGNISED -> t("rules need root");
            case UNCHECKED -> t("not checked");
        };
    }

    // The ways in

    private static boolean dashed(Block block) {
        return block.kind() == Kind.SHIELDED || block.kind() == Kind.UNREAD || block.kind() == Kind.NETWORK
                || block.of() instanceof Edge.Tunnel tunnel && tunnel.cut();
    }

    /** From the horizon to each heading, and from there to each of its ports. */
    private void ways(Brush gc, Look now, double t, double done) {
        NetworkPlan plan = now.plan();
        int count = now.blocks().size();
        for (Shown pass : Shown.values()) {
            for (int step = 0; step < 2; step++) {
                boolean under = step == 0;
                plan.drops().forEach((group, points) -> {
                    Block block = now.blocks().get(group);
                    if (shown(group) == pass) {
                        one(gc, Strand.bent(NetworkPlan.ROUND, points).upTo(MapSigns.share(done, 0.2, 0.55, group, count,
                                0.25)), block.colour(), pass, dashed(block), under);
                    }
                });
                plan.teeth().forEach((place, points) -> {
                    Block block = now.blocks().get(place.group());
                    if (shown(place) == pass) {
                        one(gc, Strand.bent(NetworkPlan.ROUND, points).upTo(MapSigns.share(done, 0.35, 0.8, place.group(),
                                count, 0.25)), block.colour(), pass, dashed(block), under);
                    }
                });
            }
        }
        if (done < 1) {
            return;
        }
        plan.teeth().forEach((place, points) -> {
            Line line = lines.at(place);
            boolean on = line.marks().stream().flatMap(mark -> mark.ports().stream()).anyMatch(port -> visited.contains(
                    List.of(programs.of(port), port.port())));
            if (on && shown(place) != Shown.FAR) {
                double[] down = plan.drops().get(place.group());
                double[] all = new double[down.length + points.length - 2];
                System.arraycopy(down, 0, all, 0, down.length);
                System.arraycopy(points, 2, all, down.length, points.length - 2);
                runs(gc, Strand.bent(NetworkPlan.ROUND, all), now.blocks().get(place.group()).colour(), 1, t,
                        place.line() * 0.37 % 1);
            }
        });
    }

    private void one(Brush gc, Strand strand, Color colour, Shown how, boolean dashed, boolean under) {
        double strength = dashed && how == Shown.PLAIN ? HELD : strength(how);
        if (!under) {
            core(gc, strand, colour, strength, dashed);
        } else if (!dashed) {
            sheath(gc, strand, colour, strength);
        }
    }

    /** The firewall on the horizon, what it does to each kind of port, and what opens beside it. */
    private void doors(Brush gc, Look now, double done) {
        NetworkPlan plan = now.plan();
        double y = plan.horizon();
        double shown = MapSigns.share(done, 0.1, 0.4, 0, 1, 0.3);
        plan.drops().forEach((group, points) -> {
            Block block = now.blocks().get(group);
            double x = points[0];
            gc.setGlobalAlpha(shown * (shown(group) == Shown.FAR ? FAR : 1));
            if (plan.door(group) >= 0) {
                MapSigns.mouth(gc, x, y, block.colour(), block.of().equals(chosen));
            } else if (done >= 0.6) {
                mark(gc, block.kind(), x, plan.mark(group), block.colour());
            }
            gc.setGlobalAlpha(1);
        });
        Firewall firewall = map.firewall();
        Color colour = colourOfFirewall(firewall);
        double wide = NetworkPlan.SHIELD;
        double tall = NetworkPlan.SHIELD_TALL;
        boolean hot = at(plan.axis() - wide / 2 - 2, y - tall / 2, wide + 4, tall, onFirewall);
        gc.setGlobalAlpha(shown);
        MapSigns.shield(gc, plan.axis(), y, wide, tall, hot ? colour.interpolate(TEXT, 0.3) : colour,
                firewall.isEnforcing(), firewall.isKnown());
        gc.setGlobalAlpha(1);
    }

    /** A cross on what is turned back, a ring on what a few get through, a question on what nobody could read. */
    private static void mark(Brush gc, Kind kind, double x, double y, Color colour) {
        if (kind == Kind.SHIELDED) {
            gc.setFill(WELL);
            gc.fillRect(x - 5, y - 7, 10, 14);
            stop(gc, x, y, colour);
        } else if (kind == Kind.TRUSTED) {
            forSome(gc, x, y, colour);
        } else if (kind == Kind.UNREAD) {
            gc.setFill(WELL);
            gc.fillRect(x - 5, y - 8, 10, 16);
            write(gc, "?", x - width("?", HEADING) / 2, y, colour, HEADING);
        }
    }

    // Who calls whom

    private Color hue(Link link) {
        if (link.out() >= 0) {
            return colourOf(lines.outs().get(link.out()).where());
        }
        Line to = lines.at(link.to());
        return to.endpoint() != null ? colourOf(to.endpoint()) : colourOf(lines.groups().get(link.to().group()).kind());
    }

    /** What is outside: the internet, or a network nobody else is on. */
    static Color colourOf(Naming.Place where) {
        return where == Naming.Place.INTERNET ? MAGENTA : HOUSE;
    }

    /** Each call from who makes it to what answers. Those that go together are one line, and pass over the others. */
    private void calls(Brush gc, Look now, double t, double done) {
        List<NetworkPlan.Wire> wires = now.plan().wires();
        Focus on = focus != null ? focus : pointed(now);
        for (Shown pass : new Shown[]{Shown.FAR, Shown.PLAIN, Shown.LIT}) {
            for (List<Integer> bundle : now.bundles()) {
                List<Integer> mine = bundle.stream().filter(wire -> shown(wires.get(wire), on) == pass).toList();
                Map<Integer, Strand> strands = new LinkedHashMap<>();
                for (int wire : mine) {
                    double drawn = MapSigns.share(done, 0.6, 1, wire, wires.size(), 0.3);
                    if (drawn > 0) {
                        strands.put(wire, Strand.bent(NetworkPlan.ROUND, wires.get(wire).points()).upTo(drawn));
                    }
                }
                gc.setStroke(WELL);
                gc.setLineWidth(5);
                strands.values().forEach(strand -> strand.between(Math.min(1, 6 / Math.max(1, strand.length())), 1)
                        .stroke(gc));
                strands.forEach((wire, strand) -> sheath(gc, strand, hue(wires.get(wire)), strength(pass)));
                strands.forEach((wire, strand) -> core(gc, strand, hue(wires.get(wire)), strength(pass), false));
                if (done >= 1) {
                    mine.forEach(wire -> ends(gc, wires.get(wire), strands.get(wire), pass, wire, t));
                }
            }
        }
    }

    private Color hue(NetworkPlan.Wire wire) {
        return hue(lines.links().get(wire.route().link()));
    }

    /** Where a call starts and where it arrives, and the light on it while the two are connected. */
    private void ends(Brush gc, NetworkPlan.Wire wire, Strand strand, Shown how, int index, double t) {
        Color colour = hue(wire);
        double alpha = how == Shown.FAR ? FAR : 1;
        int back = wire.route().back();
        int count = lines.links().get(wire.route().link()).count() + (back < 0 ? 0 : lines.links().get(back).count());
        if (count > 0 && how != Shown.FAR) {
            runs(gc, strand, colour, (int) Math.max(1, Math.min(3, Math.round(strand.length() / 180))), t,
                    index * 0.31 % 1);
        }
        double[] points = wire.points();
        gc.setGlobalAlpha(alpha);
        MapSigns.arrow(gc, points[points.length - 2], points[points.length - 1], 1, colour);
        if (back >= 0) {
            MapSigns.arrow(gc, points[0] - 5, points[1], -1, hue(lines.links().get(back)));
        } else {
            gc.setFill(TEXT);
            gc.fillOval(points[0] - 2.3, points[1] - 2.3, 4.6, 4.6);
        }
        gc.setGlobalAlpha(1);
    }

    private static Shown shown(NetworkPlan.Wire wire, Focus on) {
        return on == null ? Shown.PLAIN : on.links().contains(wire.route().link()) || wire.route().back() >= 0
                && on.links().contains(wire.route().back()) ? Shown.LIT : Shown.FAR;
    }

    /** What is called outside: its port, what it usually is, and how many addresses answer. */
    private void outside(Brush gc, Look now, double shown) {
        for (int i = 0; i < lines.outs().size(); i++) {
            Out out = lines.outs().get(i);
            NetworkPlan.Node node = now.plan().outs().get(i);
            boolean on = same(out, chosen);
            boolean hot = ground(gc, node, on, () -> pick((Object) (on ? null : out)));
            gc.setGlobalAlpha(shown * (focus == null || focus.outs().contains(i) ? 1 : FAR));
            for (NetworkPlan.Chip chip : node.chips()) {
                MapSigns.port(gc, String.valueOf(out.port()), chip.x(), chip.y(), chip.wide(), colourOf(out.where()), false,
                        on, hot);
            }
            named(gc, signOf(out), calledAs(out), node, colourOf(out.where()), on || hot ? TEXT : DIM);
            if (node.noted()) {
                write(gc, many(out), node.noteX(), node.noteY(), ClickMap.MUTED, SMALL);
            }
            gc.setGlobalAlpha(1);
        }
    }

    // What runs on it

    private void block(Brush gc, Look now, int index, double shown) {
        Block block = now.blocks().get(index);
        NetworkPlan plan = now.plan();
        NetworkPlan.Head head = plan.heads().get(index);
        if (head != null) {
            heading(gc, plan, block, index, head, shown);
        }
        for (int i = 0; i < block.rows().size(); i++) {
            Place place = new Place(index, i);
            NetworkPlan.Node node = plan.nodes().get(place);
            if (node != null && (small || node.bottom() * plan.scale() - offset() > -20
                    && node.top() * plan.scale() - offset() < getHeight() + 20)) {
                row(gc, now, block, block.rows().get(i), place, node, shown);
            }
        }
    }

    private void heading(Brush gc, NetworkPlan plan, Block block, int index, NetworkPlan.Head head,
                         double shown) {
        boolean way = block.of() != null;
        boolean net = block.of() instanceof DockerNetwork;
        boolean folds = block.quiet() > 0;
        boolean hot = (way || folds) && at(head.x() - 24, head.y() - 11, head.right() - head.x() + 28, 22, way
                ? () -> pick(block.of()) : () -> fold(block));
        gc.setGlobalAlpha(shown * (shown(index) == Shown.FAR ? 0.5 : 1));
        if (plan.drops().containsKey(index)) {
            ring(gc, plan.ring(), head.y(), block.colour(), way && block.of().equals(chosen) || hot);
        } else if (block.of() instanceof DockerNetwork network) {
            sign(gc, plan.ring(), head.y(), network, block.colour(), hot || network.equals(chosen));
        }
        double x = head.x() + write(gc, block.title(), head.x(), head.y(), hot ? block.colour().interpolate(TEXT, 0.4)
                : block.colour(), HEADING) + 9;
        x += block.said().isEmpty() ? 0 : write(gc, block.said(), x, head.y(), block.saidInk(), SMALL) + 9;
        // A click on the words of a network is for the network itself.
        boolean its = folds && net && at(x - 6, head.y() - 11, 18, 22, () -> fold(block));
        if (folds && (hot || its || !block.open())) {
            chevron(gc, x + 2, head.y(), block.open(), (net ? its : hot) ? TEXT : MUTED);
        }
        gc.setGlobalAlpha(1);
    }

    /** What a network of Docker is: a lock on a closed one, a globe on one its containers go out by. */
    private static void sign(Brush gc, double x, double y, DockerNetwork network, Color colour, boolean lit) {
        gc.setFill(WELL);
        gc.fillRect(x - 7, y - 8, 14, 16);
        if (lit) {
            gc.setFill(faded(colour, 0.25));
            gc.fillOval(x - 10, y - 10, 20, 20);
        }
        Glyph.drawThin(gc, network.internal() ? Glyph.Kind.LOCK : Glyph.Kind.GLOBE, x - 6.5, Math.round(y - 6.5), 13, colour);
    }

    /** Where the lines of a heading part from one another. */
    private static void ring(Brush gc, double x, double y, Color colour, boolean lit) {
        gc.setFill(WELL);
        gc.fillOval(x - 5.5, y - 5.5, 11, 11);
        gc.setFill(faded(colour, lit ? 0.4 : 0.12));
        gc.fillOval(x - 5.5, y - 5.5, 11, 11);
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        gc.strokeOval(x - 5.5, y - 5.5, 11, 11);
        gc.setFill(colour);
        gc.fillOval(x - 1.8, y - 1.8, 3.6, 3.6);
    }

    private static void chevron(Brush gc, double x, double y, boolean open, Color colour) {
        gc.setStroke(colour);
        gc.setLineWidth(1.2);
        if (open) {
            gc.strokePolyline(new double[]{x - 4, x, x + 4}, new double[]{y - 2, y + 2, y - 2}, 3);
        } else {
            gc.strokePolyline(new double[]{x - 2, x + 2, x - 2}, new double[]{y - 4, y, y + 4}, 3);
        }
    }

    /** What a line stands on, lit when it is chosen or under the pointer, which it tells. */
    private boolean ground(Brush gc, NetworkPlan.Node node, boolean on, Runnable act) {
        double left = node.x() - 4;
        double top = node.top() - 2;
        double wide = node.right() + 4 - left;
        double tall = node.bottom() + 2 - top;
        boolean hot = at(left, top, wide, tall, act);
        if (on || hot) {
            gc.setFill(on ? PICKED : HOVER);
            gc.fillRoundRect(left, top, wide, tall, 6, 6);
        }
        return hot;
    }

    /** One line: its ports, who answers on them, and what is said of it. */
    private void row(Brush gc, Look now, Block block, Row row, Place place, NetworkPlan.Node node,
                     double shown) {
        Line line = row.line();
        if (line.what() instanceof ServerLines.Also also) {
            boolean hot = ground(gc, node, false, () -> pick(also, block.of()));
            gc.setGlobalAlpha(shown * (shown(place) == Shown.FAR ? FAR : 1));
            Glyph.drawThin(gc, Glyph.Kind.LINK, node.x(), Math.round(node.y() - 6), ALSO, hot ? TEXT : MUTED);
            write(gc, cut(row.name(), LABEL, node.room()), node.nameX(), node.nameY(), hot ? TEXT : row.ink(), LABEL);
            gc.setGlobalAlpha(1);
            return;
        }
        boolean on = line.endpoint() != null ? selected != null && holds(line, selected) : line.what().equals(chosen);
        boolean hot = ground(gc, node, on, line.endpoint() != null ? () -> pick(line.endpoint())
                : () -> pick(on ? null : line.what()));
        gc.setGlobalAlpha(shown * (shown(place) == Shown.FAR ? FAR : 1));
        boolean quiet = !now.grid().talks(place) && block.kind().inside();
        for (int i = 0; i < node.chips().size(); i++) {
            NetworkPlan.Chip chip = node.chips().get(i);
            Mark mark = row.marks().get(i);
            boolean its = selected != null && mark.ports().stream().anyMatch(port -> same(port, selected));
            boolean lit = hot;
            if (!mark.ports().isEmpty()) {
                Endpoint port = its ? selected : mark.ports().get(0);
                double top = chip.y() - MapSigns.PORT / 2;
                lit = at(chip.x(), top, chip.wide(), MapSigns.PORT, () -> pick(port)) || hot && i == 0 && !others(node);
                place(port, chip.x(), top, chip.wide(), MapSigns.PORT);
            }
            MapSigns.port(gc, mark.words(), chip.x(), chip.y(), chip.wide(), line.endpoint() == null ? block.colour()
                    : colourOf(mark.ports().get(0)), quiet, its || on && line.endpoint() == null, lit);
        }
        if (line.endpoint() != null) {
            place(line.endpoint(), node.x(), node.top(), node.right() - node.x(), node.bottom() - node.top());
        }
        Color hue = row.marks().isEmpty() ? row.ink() : line.endpoint() == null ? block.colour() : colourOf(line.endpoint());
        named(gc, row.sign(), row.name(), node, on || hot || !quiet ? hue : faded(hue, 0.6), on || hot ? TEXT : row.ink());
        if (node.noted()) {
            write(gc, row.note(), node.noteX(), node.noteY(), row.noteInk(), SMALL);
        }
        gc.setGlobalAlpha(1);
    }

    /** A name, and the sign of what it is for. */
    private static void named(Brush gc, Glyph.Kind sign, String name, NetworkPlan.Node node, Color colour, Color ink) {
        if (sign != null) {
            ProgramSign.draw(gc, sign, node.signX(), node.signY(), colour);
        }
        write(gc, cut(name, LABEL, node.room()), node.nameX(), node.nameY(), ink, LABEL);
    }

    /** Whether the pointer is on one of the ports of a line rather than on its first one or its name. */
    private boolean others(NetworkPlan.Node node) {
        return node.chips().stream().skip(1).anyMatch(chip -> under(chip.x(), chip.y() - MapSigns.PORT / 2, chip.wide(),
                MapSigns.PORT));
    }

    // What belongs together

    private boolean somethingPicked() {
        return selected != null || chosen != null && !(chosen instanceof Edge);
    }

    private Shown shown(Place place) {
        return focus == null ? Shown.PLAIN : focus.lines().contains(place) ? Shown.LIT : Shown.FAR;
    }

    /** A group is near as soon as one of its lines is, or when it is what was chosen. */
    private Shown shown(int group) {
        return focus == null ? Shown.PLAIN : focus.lines().stream().anyMatch(place -> place.group() == group)
                ? Shown.LIT : Shown.FAR;
    }

    /** What has to do with the port or the thing that was clicked. */
    private Focus focused() {
        if (selected != null) {
            Program program = programs.of(selected);
            return of(line -> holds(line, selected) || program.known() && program.equals(line.program()),
                    link -> link.to() != null && holds(lines.at(link.to()), selected), null, selected);
        }
        if (chosen instanceof Out out) {
            return of(line -> false, link -> link.out() >= 0 && same(lines.outs().get(link.out()), out), out, null);
        }
        if (chosen instanceof DockerNetwork network) {
            return on(network);
        }
        List<Edge.Passage> passages = ServerLines.passagesOf(chosen);
        return of(line -> lines.real(line).what().equals(chosen) || line.what() instanceof Edge.Passage passage
                && passages.contains(passage), link -> lines.at(link.from()) == null
                && chosen.equals(lines.groups().get(link.from().group()).of())
                || link.to() != null && lines.at(link.to()).what().equals(chosen), null, null);
    }

    /** Everybody on a network, wherever they are drawn, and what they ask of one another there. */
    private Focus on(DockerNetwork network) {
        Set<Place> near = new HashSet<>();
        for (int i = 0; i < lines.groups().size(); i++) {
            ServerLines.Group group = lines.groups().get(i);
            near.addAll(network.equals(group.of()) ? List.of(new Place(i, -1)) : List.of());
            for (int j = 0; j < group.lines().size(); j++) {
                Program program = group.lines().get(j).program();
                if (network.equals(group.of()) || program != null && program.kind() == ServiceOwner.Kind.DOCKER
                        && network.containers().contains(program.name())) {
                    near.add(new Place(i, j));
                }
            }
        }
        Set<Integer> links = new HashSet<>();
        for (int i = 0; i < lines.links().size(); i++) {
            Link link = lines.links().get(i);
            if (link.to() != null && near.contains(link.from()) && near.contains(link.to())) {
                links.add(i);
            }
        }
        return new Focus(links, near, Set.of());
    }

    /** The same for what is under the pointer: null when it talks to nobody. */
    private Focus pointed(Look now) {
        for (Map.Entry<Place, NetworkPlan.Node> one : now.plan().nodes().entrySet()) {
            if (pointed(one.getValue())) {
                Line on = lines.real(lines.at(one.getKey()));
                Focus found = of(line -> line == on || on.program() != null && on.program().known()
                        && on.program().equals(line.program()), link -> link.to() != null && lines.at(link.to()) == on,
                        null, null);
                return found.links().isEmpty() ? null : found;
            }
        }
        for (int i = 0; i < lines.outs().size(); i++) {
            if (pointed(now.plan().outs().get(i))) {
                int out = i;
                return of(line -> false, link -> link.out() == out, lines.outs().get(out), null);
            }
        }
        return null;
    }

    private boolean pointed(NetworkPlan.Node node) {
        return under(node.x() - 4, node.top() - 2, node.right() - node.x() + 8, node.bottom() - node.top() + 4);
    }

    /**
     * Everything that has to do with some lines: those they call, and those who call them.
     *
     * @param own  the lines it is about: whatever they call counts
     * @param also the calls that count besides
     * @param out  what is outside it is about, or null
     * @param port the port it is about, or null: a proxy that leads to it counts too
     */
    private Focus of(java.util.function.Predicate<Line> own, java.util.function.Predicate<Link> also, Out out,
                     Endpoint port) {
        Set<Place> near = new HashSet<>();
        Set<Integer> links = new HashSet<>();
        Set<Integer> outs = new HashSet<>();
        for (int i = 0; i < lines.groups().size(); i++) {
            ServerLines.Group group = lines.groups().get(i);
            for (int j = 0; j < group.lines().size(); j++) {
                Line line = group.lines().get(j);
                boolean leads = port != null && (line.what() instanceof Edge.Passage passage && leads(passage, port)
                        || line.endpoint() != null && (map.leads(line.endpoint(), port) || map.leads(port, line.endpoint())));
                if (own.test(line) || leads) {
                    near.add(new Place(i, j));
                }
            }
            if (group.of() != null && group.of().equals(chosen)) {
                near.add(new Place(i, -1));
            }
        }
        for (int i = 0; i < lines.links().size(); i++) {
            Link link = lines.links().get(i);
            Line from = lines.at(link.from());
            if (also.test(link) || from != null && own.test(from)) {
                links.add(i);
                near.add(link.from());
                if (link.to() != null) {
                    near.add(link.to());
                }
                if (link.out() >= 0) {
                    outs.add(link.out());
                }
            }
        }
        for (int i = 0; out != null && i < lines.outs().size(); i++) {
            if (same(lines.outs().get(i), out)) {
                outs.add(i);
            }
        }
        // The lines of one program call as one.
        for (Place place : List.copyOf(near)) {
            Line line = lines.at(place);
            if (line != null && line.program() != null && line.program().known()) {
                List<Line> group = lines.groups().get(place.group()).lines();
                for (int j = 0; j < group.size(); j++) {
                    if (line.program().equals(group.get(j).program()) && links.stream().map(lines.links()::get)
                            .anyMatch(link -> link.from().equals(place))) {
                        near.add(new Place(place.group(), j));
                    }
                }
            }
        }
        return new Focus(links, near, outs);
    }

    private static boolean leads(Edge.Passage passage, Endpoint port) {
        return passage.target().isEmpty() && passage.port() == port.port();
    }

    // Colours

    static Color colourOf(Endpoint endpoint) {
        return endpoint.reach() == Endpoint.Reach.LAN && Risk.alarming(endpoint) ? AMBER
                : colourOf(ServerLines.kindOf(endpoint));
    }

    static Color colourOf(Kind kind) {
        return switch (kind) {
            case TUNNEL -> TUNNEL;
            case EXPOSED -> ALERT;
            case OPEN -> AMBER;
            case LAN -> HOUSE;
            case UNREAD, CALLERS -> ClickMap.MUTED;
            case TRUSTED, MEMBERS -> SAPPHIRE;
            case SHIELDED -> CYAN;
            case PRIVATE, NETWORK, DOCKER -> VIOLET;
            case LOCAL -> GREEN;
        };
    }

    static Color colourOfFirewall(Firewall firewall) {
        return switch (firewall.state()) {
            case ACTIVE -> GREEN;
            case INACTIVE, ABSENT -> ALERT;
            case UNREADABLE, UNRECOGNISED, UNCHECKED -> AMBER;
        };
    }

    private static boolean same(Endpoint a, Endpoint b) {
        return a != null && b != null && a.port() == b.port()
                && a.socket().bindAddress().equals(b.socket().bindAddress())
                && a.socket().protocol() == b.socket().protocol();
    }

    static String web(Color color) {
        return String.format(Locale.ROOT, "#%02x%02x%02x", Math.round(color.getRed() * 255),
                Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }
}
