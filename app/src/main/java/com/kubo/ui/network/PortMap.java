package com.kubo.ui.network;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.docker.DockerNetwork;
import com.kubo.model.network.Edge;
import com.kubo.model.network.Endpoint;
import com.kubo.model.network.Firewall;
import com.kubo.model.network.FirewallRule;
import com.kubo.model.network.Naming;
import com.kubo.model.network.NetworkMap;
import com.kubo.model.network.PortNames;
import com.kubo.model.network.Program;
import com.kubo.model.network.ServiceOwner;
import com.kubo.model.network.Talks;
import com.kubo.model.network.Voice;
import com.kubo.model.network.Voice.Between;
import com.kubo.model.server.ListeningPort.Protocol;
import com.kubo.ui.ClickMap;
import com.kubo.ui.Earth;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.ProgramSign;
import com.kubo.ui.look.Brush;
import com.kubo.ui.look.Style;
import com.kubo.ui.look.Worn;
import com.kubo.ui.network.PortLines.From;
import com.kubo.ui.network.PortLines.Name;
import com.kubo.ui.network.PortLines.Other;
import com.kubo.ui.network.PortLines.Path;
import com.kubo.ui.network.PortLines.Row;
import com.kubo.ui.network.PortLines.Wall;
import com.kubo.ui.network.ServerLines.Out;
import javafx.scene.paint.Color;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * The map again, on one of its ports: the same horizon, the same shield, the same ports, and only what has to do with
 * the one that was clicked. Its way from outside comes down from the top, through every program that is on it; whoever
 * else calls it joins that line, and what it calls hangs under it.
 *
 * <p>How two of them talk is drawn beside each: the last minute of what was asked, under a line, and of what was
 * answered, over it. A click on any of them goes to its own picture.
 */
final class PortMap extends ClickMap {

    /** How much is said of each thing: less of it when there are many. */
    private enum Detail {
        /** How they talk, and in two lines of words. */
        WHOLE(13, 27, 3),
        /** The same in one line. */
        SHORT(10, 15, 2),
        /** How they talk at the end of the name, without a word. */
        LEAST(8, 0, 1);

        private final double apart;
        private final double voice;
        private final int sites;

        Detail(double apart, double voice, int sites) {
            this.apart = apart;
            this.voice = voice;
            this.sites = sites;
        }
    }

    /** Those that are only counted: a click brings them back. */
    private record Fold(int hidden) {
    }

    /**
     * What is written of one thing: its port, its name on as many lines as it takes, what is under it.
     *
     * @param sign what it is for, null when nobody knows
     * @param talk whose words are drawn beside it
     */
    private record Piece(Row row, String chip, Color colour, Glyph.Kind sign, List<String> name, List<Site> sites, List<String> under,
                         List<Between> talk) {
    }

    /** A line of small words that opens a site. */
    private record Site(String words, String url) {
    }

    /** One of those who come from outside. */
    private record Comer(String words, String count, boolean you) {
    }

    /** Another port of the same program, where it stands beside the others. */
    private record Beside(Other other, double x, int row, double wide) {
    }

    /** What is written of the thing itself. */
    private record Self(String plate, boolean numbered, Color colour, Glyph.Kind sign, List<String> name, List<String> under,
                        List<Beside> others, int rows, int hidden) {
    }

    /**
     * Everything laid out for one size of the tile.
     *
     * @param signs where the signs before the names start, or the names when there is none
     * @param left  where the names start
     * @param end   where the words have to end
     * @param away  what is outside, by the kind of place it is at
     */
    private record Look(double w, double h, Detail detail, double signs, double left, double end, List<Comer> comers, List<Piece> beside,
                        List<Piece> steps, Self self, List<Piece> here, List<List<Piece>> away, PortPlan plan) {

        /** In the order of the picture. */
        private List<Piece> called() {
            List<Piece> all = new ArrayList<>(here);
            away.forEach(all::addAll);
            return all;
        }
    }

    private static final Font TITLE = Font.font("Consolas", FontWeight.BOLD, 13.5);
    /** The horizon, a line nobody looks at more than another, one that is pointed at, one nothing goes through. */
    private static final double HORIZON = 0.42;
    private static final double PLAIN = 0.7;
    private static final double LIT = 1;
    private static final double HELD = 0.5;
    /** How long a new picture takes to draw itself, in seconds. */
    private static final double REVEAL = 0.45;

    /** How many addresses and ports are written before the others are counted. */
    private static final int MANY_COMERS = 8;
    private static final int MOST_COMERS = 4;
    private static final int MOST_LINES = 8;
    private static final int MOST_ROWS = 2;
    /** How many are left of a list at the least when it is cut for lack of room. */
    private static final int FEWEST = 3;
    /** How they talk: how wide one step of it is, and all of it at the end of a name. */
    private static final double PITCH = 3;
    private static final double WIDEST_PITCH = 5;
    private static final int SMALL_WAVE = 12;
    /** Bytes a second under which a wave is never as tall as it can be: a whisper is not a flood. */
    private static final double LOUD = 4096;
    private static final double EARTH = 13;

    private NetworkMap map = NetworkMap.empty();
    private PortLines told;
    private Path path;
    private Map<Between, Voice> voices = Map.of();
    private String you = "";
    private Look look;
    /** What its words were measured in. */
    private Style worn;
    /** Whether every one of a long list is shown, and not as many as there is room for. */
    private boolean unfolded;
    private double since = -1;

    private Consumer<Object> onPick = what -> {
    };
    private Consumer<String> onOpen = url -> {
    };
    private Runnable onFirewall = () -> {
    };
    private Runnable onVisits = () -> {
    };

    PortMap() {
        super(true);
    }

    /** Told what a port or a thing leads to: an {@link Endpoint}, or anything else the map is clicked on. */
    void setOnPick(Consumer<Object> onPick) {
        this.onPick = onPick;
    }

    /** Told the address of a site that was clicked. */
    void setOnOpen(Consumer<String> onOpen) {
        this.onOpen = onOpen;
    }

    void setOnFirewall(Runnable onFirewall) {
        this.onFirewall = onFirewall;
    }

    /** Told when somebody wants to know more of who is there. */
    void setOnVisits(Runnable onVisits) {
        this.onVisits = onVisits;
    }

    /** @param lines the same server as it is on the map */
    void show(Object what, NetworkMap map, ServerLines lines) {
        PortLines now = PortLines.of(what, map, lines);
        if (told == null || !alike(told.what(), now.what())) {
            since = System.nanoTime() / 1e9;
            unfolded = false;
            scrollTo(0);
        }
        this.map = map;
        told = now;
        path = now.path(map, lines);
        again();
    }

    /** @param you the address this computer comes from, empty when the server did not say */
    void know(String you) {
        this.you = you == null ? "" : you;
        again();
    }

    /** How they talk now, as far as it was heard. */
    void hear(Map<Between, Voice> voices) {
        this.voices = Map.copyOf(voices);
        paint();
    }

    /** Everybody on it whose words are drawn once somebody has listened. */
    List<Between> talks() {
        List<Between> all = new ArrayList<>();
        if (told != null) {
            if (heard()) {
                all.add(visits());
            }
            path.first().callers().forEach(row -> all.addAll(to(row, path.first())));
            for (int i = 0; i < path.steps().size(); i++) {
                all.addAll(to(path.steps().get(i).row(), after(i)));
            }
            Stream.concat(told.called().stream(), told.away().stream()).forEach(row -> all.addAll(from(row)));
        }
        return all;
    }

    private void again() {
        look = null;
        paint();
    }

    private static boolean alike(Object one, Object other) {
        if (one instanceof Endpoint a && other instanceof Endpoint b) {
            return a.port() == b.port() && a.socket().protocol() == b.socket().protocol()
                    && a.socket().bindAddress().equals(b.socket().bindAddress());
        }
        return one instanceof Out a && other instanceof Out b ? a.port() == b.port() && a.where() == b.where()
                : one instanceof DockerNetwork a && other instanceof DockerNetwork b ? a.name().equals(b.name()) : one.equals(other);
    }

    // What there is to say

    @Override
    protected double content(double width) {
        return told == null || width <= 0 ? 0 : look(width, getHeight()).plan().tall();
    }

    /** With as much said of each as there is room for. */
    private Look look(double w, double h) {
        Style its = Worn.in(this);
        if (look == null || look.w() != w || look.h() != h || worn != its) {
            worn = its;
            look = Worn.as(this, () -> fitted(w, h));
        }
        return look;
    }

    private Look fitted(double w, double h) {
        Look one = laid(w, h, 0, Detail.WHOLE, MANY_COMERS);
        for (Detail detail : Detail.values()) {
            one = one.plan().tall() <= h + 1 ? one : laid(w, h, 0, detail, MOST_COMERS);
        }
        if (one.plan().tall() > h + 1) {
            // What moves its words aside is only there when it does not fit.
            one = unfolded ? laid(w, h, 8, Detail.LEAST, MOST_COMERS) : folded(one);
        }
        return one;
    }

    private Look laid(double w, double h, double aside, Detail detail, int most) {
        double chips = Stream.of(path.first().callers(), told.called(), told.away()).flatMap(List::stream)
                .mapToInt(Row::port).filter(port -> port > 0).mapToDouble(port -> MapSigns.port(String.valueOf(port))).max()
                .orElse(0);
        double plates = Stream.concat(Stream.of(told.port()), path.steps().stream().map(step -> step.row().port()))
                .filter(port -> port > 0).mapToDouble(port -> MapSigns.port(String.valueOf(port)) + 8).max().orElse(0);
        double signs = Math.max(PortPlan.CHIP + Math.max(chips, 40), PortPlan.PLATE + plates) + PortPlan.BESIDE;
        boolean signed = signOf(told) != null || Stream.of(path.first().callers(), told.called(), told.away(), path.steps()
                .stream().map(PortLines.Step::row).toList()).flatMap(List::stream).anyMatch(row -> signOf(row) != null);
        double left = signs + (signed ? ProgramSign.WIDE : 0);
        double end = w - aside;
        double room = end - left;
        List<Piece> steps = new ArrayList<>();
        for (int i = 0; i < path.steps().size(); i++) {
            steps.add(piece(path.steps().get(i).row(), to(path.steps().get(i).row(), after(i)), room, detail, true));
        }
        return planned(new Look(w, h, detail, signs, left, end, comers(most), path.first().callers().stream().map(row -> piece(row,
                to(row, path.first()), room, detail, true)).toList(), steps, self(room), told.called().stream()
                .map(row -> piece(row, from(row), room, detail, false)).toList(), shores(told.away().stream()
                .map(row -> piece(row, from(row), room, detail, false)).toList()), null));
    }

    private Look planned(Look all) {
        double voice = all.detail().voice;
        Self self = all.self();
        boolean sky = path.sky().from() != From.NOBODY;
        Wall wall = path.wall();
        PortPlan.Wishes wishes = new PortPlan.Wishes(all.detail().apart, !sky ? null : new PortPlan.Asked(0, 1 + under().size()
                + all.comers().size(), 0, heard() ? voice : 0), sky && path.sky().from() != From.CONTAINERS, wall == Wall.SHUT
                || wall == Wall.SOME || wall == Wall.UNREAD, asked(all, all.beside()), asked(all, all.steps()),
                !(told.what() instanceof Out), new PortPlan.Asked(self.name().size(), self.under().size(), self.rows() == 0
                ? 0 : self.rows() * 20 + 4, 0), new PortPlan.Shore(asked(all, all.here()), hues(all.here())), all.away()
                .stream().map(shore -> new PortPlan.Shore(asked(all, shore), hues(shore))).toList());
        return new Look(all.w(), all.h(), all.detail(), all.signs(), all.left(), all.end(), all.comers(), all.beside(), all.steps(), self,
                all.here(), all.away(), new PortPlan(wishes, all.h()));
    }

    private static List<PortPlan.Asked> asked(Look all, List<Piece> pieces) {
        return pieces.stream().map(piece -> new PortPlan.Asked(piece.name().size(), piece.sites().size() + piece.under()
                .size(), 0, piece.talk().isEmpty() ? 0 : all.detail().voice)).toList();
    }

    private static List<Integer> hues(List<Piece> pieces) {
        return pieces.stream().map(piece -> piece.colour().hashCode()).toList();
    }

    /** The same with its longest lists cut until it fits. */
    private Look folded(Look whole) {
        List<List<Piece>> lists = new ArrayList<>(List.of(whole.beside(), whole.here()));
        lists.addAll(whole.away());
        int[] kept = lists.stream().mapToInt(List::size).toArray();
        Look now = whole;
        while (now.plan().tall() > whole.h() + 1) {
            int longest = 0;
            for (int i = 1; i < kept.length; i++) {
                longest = kept[i] > kept[longest] ? i : longest;
            }
            if (kept[longest] <= FEWEST) {
                break;
            }
            kept[longest]--;
            List<List<Piece>> cut = new ArrayList<>();
            for (int i = 0; i < kept.length; i++) {
                cut.add(busiest(lists.get(i), kept[i]));
            }
            now = planned(new Look(whole.w(), whole.h(), whole.detail(), whole.signs(), whole.left(), whole.end(), whole.comers(),
                    cut.get(0), whole.steps(), whole.self(), cut.get(1), cut.subList(2, cut.size()), null));
        }
        return now;
    }

    /** That many of them, those with the most connections, in the order they were in; then how many are left out. */
    private static List<Piece> busiest(List<Piece> all, int kept) {
        if (kept >= all.size()) {
            return all;
        }
        Set<Object> stay = new HashSet<>();
        all.stream().sorted(Comparator.comparingInt((Piece piece) -> piece.row().count()).reversed()).limit(kept)
                .forEach(piece -> stay.add(piece.row().what()));
        List<Piece> shown = new ArrayList<>(all.stream().filter(piece -> stay.contains(piece.row().what())).toList());
        Fold fold = new Fold(all.size() - kept);
        shown.add(new Piece(new Row(fold, List.of(), 0, List.of(), 0), "", all.get(all.size() - 1).colour(), null,
                List.of(t("{0} more", fold.hidden())), List.of(), List.of(), List.of()));
        return shown;
    }

    /** What is outside, by the kind of place it is at. */
    private static List<List<Piece>> shores(List<Piece> away) {
        Map<Naming.Place, List<Piece>> by = new LinkedHashMap<>();
        away.forEach(piece -> by.computeIfAbsent(((Out) piece.row().what()).where(), any -> new ArrayList<>()).add(piece));
        return List.copyOf(by.values());
    }

    /** What a step on the way there calls: the next one, or the thing itself. */
    private PortLines after(int step) {
        return step + 1 < path.steps().size() ? path.steps().get(step + 1).its() : told;
    }

    /** Whether who comes from outside can be heard: over TCP, when the firewall lets anybody get there. */
    private boolean heard() {
        Endpoint door = path.first().endpoint();
        return door != null && door.socket().protocol() == Protocol.TCP && path.wall() != Wall.SHUT
                && path.sky().from() != From.CONTAINERS && path.sky().from() != From.NOBODY;
    }

    private Between visits() {
        return Between.visits(path.first().program(), path.first().port());
    }

    /** What is said between who calls and what they call. */
    private static List<Between> to(Row caller, PortLines called) {
        return caller.who().stream().map(who -> called.what() instanceof Out out ? Between.away(who, out.port(), out.where())
                : Between.programs(who, called.program(), called.port())).toList();
    }

    /** What is said between the thing itself and what it calls. */
    private List<Between> from(Row called) {
        return told.program() == null ? List.of() : called.what() instanceof Out out ? List.of(Between.away(told.program(),
                out.port(), out.where())) : called.who().stream().map(who -> Between.programs(told.program(), who,
                called.port())).toList();
    }

    private Piece piece(Row row, List<Between> talk, double room, Detail detail, boolean calls) {
        String said = calls || !(row.what() instanceof Edge.Passage passage) ? nameOf(row) : passage.target().isEmpty()
                ? t("nothing listens") : passage.target();
        List<Site> sites = new ArrayList<>();
        int names = row.names().size();
        int most = names > detail.sites ? Math.max(1, detail.sites - 1) : names;
        for (Name name : row.names().subList(0, most)) {
            String more = detail == Detail.LEAST && names > 1 ? " +" + (names - 1) : "";
            wrapped(name.host() + more, SMALL, room, 2).forEach(line -> sites.add(new Site(line, name.url())));
        }
        if (names > most && detail != Detail.LEAST) {
            sites.add(new Site(t("{0} more", names - most), ""));
        }
        List<String> under = new ArrayList<>();
        if (row.what() instanceof Out out) {
            if (!ServerMap.many(out).isEmpty()) {
                under.add(ServerMap.many(out));
            } else if (out.spots().size() == 1 && !said.equals(out.spots().get(0).address())) {
                under.addAll(wrapped(out.spots().get(0).address(), SMALL, room, 2));
            }
        } else if (calls && row.what() instanceof Edge.Passage passage) {
            under.add(tunnelOf(passage));
        } else if (told.what() instanceof DockerNetwork && row.what() instanceof Endpoint door) {
            under.addAll(wrapped(door.port() + " · " + NetworkTree.reachOf(door), SMALL, room, 2));
        }
        double wave = detail == Detail.LEAST && !talk.isEmpty() ? SMALL_WAVE * PITCH + 6 : 0;
        return new Piece(row, row.port() > 0 ? String.valueOf(row.port()) : "", !calls && row.what() instanceof Edge.Passage
                ? MUTED : colourOf(row.what()), signOf(row), wrapped(said, LABEL, room - wave, 2), sites, under, talk);
    }

    private Glyph.Kind signOf(Row row) {
        return row.what() instanceof Out out ? ServerMap.signOf(out) : row.who().isEmpty() ? null : ServerMap.signOf(row.what(),
                row.who().get(0), map.naming());
    }

    private Glyph.Kind signOf(PortLines its) {
        return its.what() instanceof Out out ? ServerMap.signOf(out) : ServerMap.signOf(its.what(), its.program(), map.naming());
    }

    private String nameOf(Row row) {
        return nameOf(row, map);
    }

    static String nameOf(Row row, NetworkMap map) {
        return row.what() instanceof Out out ? ServerMap.calledAs(out) : row.what() instanceof ServerLines.Several several
                ? t("{0} more", several.programs().size()) : row.what() instanceof Edge.Passage passage ? passage.host()
                : row.what() instanceof Edge.Tunnel tunnel ? t("{0} tunnel", tunnel.by())
                : row.what() instanceof Edge.Private network ? NetworkTree.makerOf(network)
                : row.who().isEmpty() ? t("unknown") : NetworkTree.name(row.who().get(0), map.naming());
    }

    /** Who publishes a name: a tunnel, or a private network to its members. */
    private String tunnelOf(Edge.Passage passage) {
        return map.edge().privates().stream().filter(one -> one.serves().contains(passage)).map(NetworkTree::makerOf)
                .findFirst().orElseGet(() -> map.edge().tunnels().stream().filter(one -> one.passages().contains(passage))
                .map(one -> t("{0} tunnel", one.by())).findFirst().orElse(""));
    }

    private Color colourOf(Object what) {
        return colourOf(what, map);
    }

    static Color colourOf(Object what, NetworkMap map) {
        if (what instanceof Endpoint port) {
            return NetworkTree.colourOf(port);
        }
        if (what instanceof Out out) {
            return NetworkTree.colourOf(out.where());
        }
        if (what instanceof Edge.Passage passage) {
            return map.edge().cut(passage) ? MUTED : map.edge().privates().stream().anyMatch(one -> one.serves()
                    .contains(passage)) ? MapSigns.SAPPHIRE : NetworkTree.TUNNEL;
        }
        return what instanceof ServerLines.Within || what instanceof DockerNetwork ? MapSigns.VIOLET
                : what instanceof Edge.Private ? MapSigns.SAPPHIRE
                : what instanceof Edge.Tunnel tunnel ? tunnel.cut() ? MUTED : NetworkTree.TUNNEL : MUTED;
    }

    private List<Comer> comers(int most) {
        // Somebody with several addresses is several: an address is all that is known of them.
        List<Talks.Visit> all = path.first().visits().stream().sorted(Comparator.comparing((Talks.Visit one) ->
                !one.address().equals(you)).thenComparing(Comparator.comparingInt(Talks.Visit::count).reversed())).toList();
        int shown = all.size() > most ? most - 1 : all.size();
        List<Comer> comers = new ArrayList<>();
        all.subList(0, shown).forEach(one -> comers.add(new Comer(one.address(), one.count() > 1 ? "×" + one.count() : "",
                !you.isEmpty() && one.address().equals(you))));
        if (shown < all.size()) {
            comers.add(new Comer(t("{0} more", all.size() - shown), "", false));
        }
        return comers;
    }

    /** What is said under where people come from. */
    private List<String> under() {
        return path.sky().from() == From.HOUSE && !path.sky().name().isEmpty() ? List.of(path.sky().name()) : List.of();
    }

    // The thing itself

    private boolean numbered() {
        return told.port() > 0;
    }

    private Self self(double room) {
        Object what = told.what();
        List<String> under = new ArrayList<>();
        String plate = numbered() ? String.valueOf(told.port()) : t("no port");
        String name;
        if (what instanceof Endpoint port) {
            name = NetworkTree.name(told.program(), map.naming());
            under.addAll(wrapped(held(port), SMALL, room, 2));
            under.addAll(wrapped(bound(port), SMALL, room, 2));
            if (port.socket().protocol() == Protocol.UDP) {
                under.addAll(wrapped(t("udp: callers unknown"), SMALL, room, 2));
            } else if (told.uncalled() && (told.sky().from() == From.NOBODY || told.wall() == Wall.SHUT)) {
                under.add(t("no call seen"));
            }
        } else if (what instanceof Out out) {
            name = ServerMap.calledAs(out);
            int shown = out.spots().size() > MOST_LINES ? MOST_LINES - 1 : out.spots().size();
            out.spots().subList(0, shown).stream().filter(spot -> !spot.address().equals(ServerMap.calledAs(out)))
                    .forEach(spot -> under.addAll(wrapped(spot.address() + (spot.count() > 1 ? " ×" + spot.count() : ""), SMALL,
                            room, 2)));
            if (shown < out.spots().size()) {
                under.add(t("{0} more", out.spots().size() - shown));
            }
            plate = numbered() ? plate : t("other ports");
        } else if (what instanceof ServerLines.Several several) {
            name = t("{0} more", several.programs().size());
            several.programs().forEach(program -> under.addAll(wrapped(NetworkTree.name(program, map.naming()), SMALL, room,
                    2)));
        } else if (what instanceof Edge.Passage passage) {
            name = passage.host();
            plate = publisher(passage);
            if (map.edge().cut(passage)) {
                under.add(t("not connected"));
            }
        } else if (what instanceof Edge.Tunnel tunnel) {
            plate = tunnel.by();
            int names = tunnel.passages().size();
            name = !tunnel.told() ? t("names not read") : names == 1 ? t("1 name") : t("{0} names", names);
            if (tunnel.cut()) {
                under.add(t("not connected"));
            }
        } else if (what instanceof Edge.Private network) {
            plate = network.maker().name().toLowerCase(Locale.ROOT);
            name = network.address();
            if (!network.name().isEmpty()) {
                under.addAll(wrapped(network.name(), SMALL, room, 2));
            }
            under.add(network.link());
        } else if (what instanceof DockerNetwork network) {
            plate = network.subnet().isEmpty() ? network.driver() : network.subnet();
            int many = network.containers().size();
            name = many == 0 ? t("no container") : many == 1 ? t("1 container") : t("{0} containers", many);
            under.addAll(network.gateway().isEmpty() ? List.of() : wrapped(t("gateway") + " " + network.gateway(), SMALL, room, 2));
        } else {
            Program program = told.program();
            name = program == null ? "" : NetworkTree.name(program, map.naming());
            under.add(what instanceof ServerLines.Within ? networkOf(program, map.naming()) : kindOf(program));
            if (program != null && program.kind() == ServiceOwner.Kind.DOCKER && !program.name().equals(name)) {
                under.addAll(wrapped(program.name(), SMALL, room, 2));
            }
        }
        double fits = 2 * PortPlan.CHIP;
        String shown = width(plate, SMALL) > fits ? cut(plate, SMALL, fits) : plate;
        return beside(new Self(shown, numbered(), colourOf(what), signOf(told), wrapped(name, TITLE, room, 3), under, List.of(), 0, 0),
                room);
    }

    /** The network a container is reached on: by its name when somebody set it apart. */
    static String networkOf(Program program, Naming naming) {
        List<DockerNetwork> apart = program == null ? List.of() : naming.apart(program.name());
        return apart.isEmpty() ? t("docker network") : apart.stream().map(DockerNetwork::name).collect(
                java.util.stream.Collectors.joining(" · "));
    }

    private String publisher(Edge.Passage passage) {
        return map.edge().privates().stream().filter(one -> one.serves().contains(passage)).map(one -> one.maker().name()
                .toLowerCase(Locale.ROOT)).findFirst().orElseGet(() -> map.edge().tunnels().stream().filter(one ->
                one.passages().contains(passage)).map(Edge.Tunnel::by).findFirst().orElse(""));
    }

    private static String kindOf(Program program) {
        return program == null ? "" : switch (program.kind()) {
            case PM2 -> "pm2";
            case DOCKER -> t("container");
            case SYSTEM -> t("process");
            case UNKNOWN -> t("needs root");
        };
    }

    /** What the program is, when its name does not say it, and its number. */
    private String held(Endpoint port) {
        ServiceOwner owner = port.owner();
        if (owner.kind() == ServiceOwner.Kind.UNKNOWN) {
            return t("needs root");
        }
        List<String> said = new ArrayList<>();
        String process = port.socket().processName();
        if (owner.kind() == ServiceOwner.Kind.DOCKER) {
            said.add(owner.detail().isEmpty() ? t("container") : owner.detail());
        } else if (owner.kind() == ServiceOwner.Kind.PM2) {
            said.add(process.isEmpty() || process.startsWith("PM2") || process.equalsIgnoreCase(owner.label()) ? "pm2"
                    : process);
        }
        String usual = PortNames.of(port.port());
        if (!usual.isEmpty() && owner.kind() == ServiceOwner.Kind.SYSTEM && !owner.label().toLowerCase(Locale.ROOT)
                .contains(usual.toLowerCase(Locale.ROOT))) {
            said.add(usual);
        }
        if (port.socket().hasPid() && owner.kind() != ServiceOwner.Kind.DOCKER) {
            said.add("pid " + port.socket().pid());
        }
        return String.join(" · ", said);
    }

    private static String bound(Endpoint port) {
        String address = port.socket().bindAddress();
        return address.equals("0.0.0.0") || address.equals("*") || address.equals("::") || address.equals("[::]")
                ? t("every address") : address;
    }

    /** The other ports of the program, one beside the other, on two lines at the most. */
    private Self beside(Self self, double room) {
        List<Beside> placed = new ArrayList<>();
        double x = 0;
        int row = 0;
        for (Other other : told.others()) {
            double wide = MapSigns.chip(other.words());
            if (x > 0 && x + wide > room) {
                x = 0;
                row++;
            }
            if (row == MOST_ROWS) {
                break;
            }
            placed.add(new Beside(other, x, row, wide));
            x += wide + 6;
        }
        int hidden = told.others().size() - placed.size();
        while (hidden > 0 && !placed.isEmpty() && placed.get(placed.size() - 1).x() + placed.get(placed.size() - 1).wide()
                + 8 + width("+" + hidden, SMALL) > room) {
            placed.remove(placed.size() - 1);
            hidden++;
        }
        return new Self(self.plate(), self.numbered(), self.colour(), self.sign(), self.name(), self.under(), placed, placed.isEmpty() ? 0
                : placed.get(placed.size() - 1).row() + 1, hidden);
    }

    // The firewall, for this port

    private String wallName() {
        return ServerMap.calledAs(map.firewall());
    }

    private String wallSays() {
        return says(map.firewall(), path.wall(), path.first().port());
    }

    /** What it does to a port, in the words of its rule. */
    static String says(Firewall firewall, Wall wall, int port) {
        if (wall == Wall.AROUND) {
            return t("not on its way");
        }
        if (wall == Wall.UNREAD) {
            return t("rules need root");
        }
        if (!firewall.isEnforcing()) {
            return firewall.state() == Firewall.State.INACTIVE ? t("off, lets everything in") : firewall.isKnown()
                    ? t("none") : Words.context("firewall", "not checked");
        }
        List<FirewallRule> trusted = firewall.trusted(port);
        if (wall == Wall.SOME && !trusted.isEmpty()) {
            FirewallRule first = trusted.get(0);
            return t("only {0}", trusted.size() == 1 ? first.whom() + left(first)
                    : FirewallFlow.some(trusted.stream().map(FirewallRule::whom).toList()));
        }
        return firewall.ruleFor(port).map(rule -> switch (rule.action()) {
            case ALLOW -> t("allowed");
            case LIMIT -> t("limited");
            case DENY, REJECT, OTHER -> t("denied");
        } + " · " + (rule.place().zone().isEmpty() ? t("rule {0}", rule.index()) : t("zone {0}", rule.place().zone())))
                .orElse(wall == Wall.SHUT ? t("no rule lets it in") : t("no rule"));
    }

    /** How long a rule Kubo opened for a time still holds. */
    private static String left(FirewallRule rule) {
        Instant end = rule.expiresAt();
        return end == null ? "" : " · " + t("{0} left", ago(Math.max(0, Duration.between(Instant.now(), end)
                .toSeconds())));
    }

    // Drawing

    @Override
    protected void draw(Brush gc, double w, double h, double t) {
        if (told == null) {
            return;
        }
        gc.setLineCap(StrokeLineCap.BUTT);
        gc.setLineJoin(StrokeLineJoin.ROUND);
        Look now = look(w, h);
        PortPlan plan = now.plan();
        double done = since < 0 || t < since ? 1 : Math.min(1, (t - since) / REVEAL);
        gc.save();
        gc.translate(0, -offset());
        ground(gc, now);
        if (plan.door() >= 0) {
            edge(gc, now, plan.door(), MapSigns.CYAN, "");
        }
        if (plan.edge() >= 0) {
            Out out = (Out) told.what();
            edge(gc, now, plan.edge(), NetworkTree.colourOf(out.where()), where(out.where()));
        }
        for (int i = 0; i < now.away().size(); i++) {
            Naming.Place where = ((Out) now.away().get(i).get(0).row().what()).where();
            edge(gc, now, plan.edges().get(i), NetworkTree.colourOf(where), where(where));
        }
        List<Piece> called = now.called();
        way(gc, now, t, done);
        beside(gc, now, t, done);
        calls(gc, now, called, t, done);
        if (done >= 1) {
            arrivals(gc, now);
        }
        sky(gc, now, t);
        door(gc, now);
        for (int i = 0; i < now.beside().size(); i++) {
            row(gc, now, now.beside().get(i), plan.beside().get(i), true);
        }
        for (int i = 0; i < now.steps().size(); i++) {
            step(gc, now, i);
        }
        for (int i = 0; i < called.size(); i++) {
            row(gc, now, called.get(i), plan.called().get(i), false);
        }
        self(gc, now);
        gc.restore();
    }

    private static String where(Naming.Place place) {
        return place == Naming.Place.INTERNET ? t("internet") : t("private network");
    }

    private boolean at(double x, double y, double wide, double tall, Runnable act) {
        return hit(x, y - offset(), wide, tall, act);
    }

    private boolean under(PortPlan.Spot spot) {
        return over(PortPlan.CHIP - 6, spot.top() - 4 - offset(), getWidth() - PortPlan.CHIP + 6, spot.bottom() - spot.top()
                + 8);
    }

    private static Color mixed(Color colour, double strength) {
        return Worn.over(colour, strength);
    }

    /** Where one kind of place ends and another begins. */
    private static void edge(Brush gc, Look now, double y, Color colour, String words) {
        line(gc, 0, y, now.w(), y, mixed(colour, HORIZON));
        if (!words.isEmpty()) {
            MapSigns.onEdge(gc, words, PortPlan.CHIP + 6, y, colour, HEADING);
        }
    }

    // Who comes from outside

    static Color skyOf(PortLines.Sky sky) {
        return switch (sky.from()) {
            case INTERNET -> MapSigns.MAGENTA;
            case MEMBERS -> MapSigns.SAPPHIRE;
            case CONTAINERS -> MapSigns.VIOLET;
            case HOUSE, PRIVATE, NOBODY -> MapSigns.HOUSE;
        };
    }

    private String skyName() {
        return nameOf(path.sky(), told.port() > 0);
    }

    /** @param port whether they come to a port, and not to the network itself */
    static String nameOf(PortLines.Sky sky, boolean port) {
        return switch (sky.from()) {
            case INTERNET -> t("internet");
            case HOUSE -> t("local network");
            case MEMBERS -> port ? NetworkTree.makerOf((Edge.Private) sky.way()) : t("members");
            case CONTAINERS -> sky.name().isEmpty() ? t("docker network") : sky.name();
            case PRIVATE -> sky.name().isEmpty() ? t("private network") : t("private network") + " " + sky.name();
            case NOBODY -> "";
        };
    }

    private void sky(Brush gc, Look now, double t) {
        PortPlan.Spot spot = now.plan().sky();
        if (spot == null) {
            return;
        }
        PortLines.Sky sky = path.sky();
        Color colour = skyOf(sky);
        double x = PortPlan.TRUNK;
        boolean acts = sky.way() != null || path.first().endpoint() != null;
        boolean hot = acts && at(0, spot.top() - 3, now.end(), spot.bottom() - spot.top() + 6, sky.way() != null
                ? () -> onPick.accept(sky.way()) : onVisits);
        double y = spot.y();
        switch (sky.from()) {
            case INTERNET -> Earth.draw(gc, x, y, EARTH, t, colour);
            case HOUSE -> small(gc, x, y + 4, 0.52, () -> MapSigns.router(gc, 0, 0, false, hot));
            case MEMBERS -> MapSigns.mesh(gc, x, y, 30, false, hot);
            case CONTAINERS -> small(gc, x, y, 0.55, () -> MapSigns.inside(gc, 0, 0, false, hot));
            case PRIVATE, NOBODY -> small(gc, x, y, 0.9, () -> MapSigns.apart(gc, 0, 0, true, false, hot));
        }
        List<String> under = under();
        double left = PortPlan.CHIP;
        double line = under.isEmpty() && now.comers().isEmpty() && spot.voice() == 0 ? y : spot.top() + 7;
        write(gc, cut(skyName(), HEADING, now.end() - left), left, line, hot ? colour.interpolate(TEXT, 0.4) : colour,
                HEADING);
        if (heard()) {
            int count = path.first().visits().stream().mapToInt(Talks.Visit::count).sum();
            if (now.detail() == Detail.LEAST) {
                small(gc, now, line, voice(List.of(visits())), colourOf(now, 0));
            } else {
                talk(gc, now, left, spot.bottom() - spot.voice(), spot.voice(), voice(List.of(visits())), count,
                        path.first().program().known() ? t("nobody now") : t("nobody seen"), colourOf(now, 0));
            }
        }
        for (String words : under) {
            line += PortPlan.WORDS;
            write(gc, words, left, line, MUTED, SMALL);
        }
        for (Comer comer : now.comers()) {
            line += PortPlan.WORDS;
            double end = left + write(gc, comer.words(), left, line, MapSigns.DIM, SMALL);
            if (!comer.count().isEmpty()) {
                end += 5 + write(gc, comer.count(), end + 5, line, MUTED, SMALL);
            }
            if (comer.you()) {
                write(gc, t("you"), end + 8, line, MapSigns.CYAN, SMALL);
            }
        }
    }

    private static void small(Brush gc, double x, double y, double scale, Runnable draw) {
        gc.save();
        gc.translate(x, y);
        gc.scale(scale, scale);
        draw.run();
        gc.restore();
    }

    /** The edge of the server and the firewall on it: on the way, or beside what goes round it. */
    private void door(Brush gc, Look now) {
        double y = now.plan().door();
        if (y < 0) {
            return;
        }
        Firewall firewall = map.firewall();
        Color colour = NetworkTree.colourOfFirewall(firewall);
        Color comes = colourOf(now, 0);
        double x = PortPlan.TRUNK;
        Wall wall = path.wall();
        if (wall == Wall.ABSENT || wall == Wall.AROUND) {
            MapSigns.mouth(gc, x, y, comes, true);
        }
        if (wall == Wall.ABSENT) {
            return;
        }
        boolean around = wall == Wall.AROUND;
        double stands = around ? PortPlan.CHIP + PortPlan.SHIELD / 2 + 4 : x;
        double words = stands + PortPlan.SHIELD / 2 + 11;
        double name = width(wallName(), HEADING);
        double room = now.end() - words - name - 14;
        boolean hot = at(stands - PortPlan.SHIELD / 2 - 2, y - PortPlan.SHIELD_TALL / 2, words + name + 14
                + Math.min(room, width(wallSays(), SMALL)) - stands + PortPlan.SHIELD / 2, PortPlan.SHIELD_TALL, onFirewall);
        Color lit = hot ? colour.interpolate(TEXT, 0.35) : colour;
        gc.setFill(WELL);
        gc.fillRect(stands - PortPlan.SHIELD / 2 - 4, y - 1, PortPlan.SHIELD + 8, 3);
        MapSigns.shield(gc, stands, y, PortPlan.SHIELD, PortPlan.SHIELD_TALL, lit, firewall.isEnforcing(),
                firewall.isKnown());
        MapSigns.onEdge(gc, wallName(), words, y, lit, HEADING);
        MapSigns.onEdge(gc, cut(wallSays(), SMALL, room), words + name + 8, y, hot ? TEXT : MUTED, SMALL);
        double under = y + PortPlan.SHIELD_TALL / 2 + 9;
        switch (wall) {
            case SHUT -> stop(gc, x, under, comes);
            case SOME -> ServerMap.forSome(gc, x, under, comes);
            case UNREAD -> {
                gc.setFill(WELL);
                gc.fillRect(x - 5, under - 8, 10, 16);
                write(gc, "?", x - width("?", HEADING) / 2, under, comes, HEADING);
            }
            default -> {
            }
        }
    }

    // The way there: what stands on the line, from the top, the thing itself last

    private static Color colourOf(Look now, int node) {
        return node < now.steps().size() ? now.steps().get(node).colour() : now.self().colour();
    }

    /** Where the line arrives on it, and where it leaves. */
    private static double top(Look now, int node) {
        return node < now.steps().size() ? now.plan().steps().get(node).y() - half(now.steps().get(node))
                : now.plan().self().y() - PortPlan.PLATE_TALL / 2;
    }

    private static double bottom(Look now, int node) {
        return now.plan().steps().get(node).y() + half(now.steps().get(node));
    }

    private static double half(Piece step) {
        return step.chip().isEmpty() ? 4 : MapSigns.PORT / 2;
    }

    private void way(Brush gc, Look now, double t, double done) {
        PortPlan plan = now.plan();
        double x = PortPlan.TRUNK;
        Color first = colourOf(now, 0);
        double arrives = top(now, 0);
        Wall wall = path.wall();
        if (plan.sky() != null) {
            double from = plan.sky().y() + EARTH;
            double to = plan.door() < 0 ? arrives : plan.door();
            strand(gc, Strand.line(x, from, x, to).upTo(done), plan.door() < 0 ? first : skyOf(path.sky()), PLAIN, false);
            if (plan.door() >= 0) {
                boolean held = wall == Wall.SHUT || wall == Wall.UNREAD;
                double joins = plan.beside().isEmpty() || !held ? arrives : plan.beside().get(0).y();
                strand(gc, Strand.line(x, to, x, joins).upTo(done), first, held ? HELD : PLAIN, held);
            }
            Voice voice = heard() ? voice(List.of(visits())) : null;
            if (done >= 1 && wall != Wall.SHUT && (voice == null ? !path.first().visits().isEmpty() : voice.talks()
                    || voice.calls())) {
                light(gc, Strand.line(x, from, x, arrives), first, 1, t, 0);
            }
        }
        for (int i = 0; i < now.steps().size(); i++) {
            Color colour = colourOf(now, i + 1);
            Strand strand = Strand.line(x, bottom(now, i), x, top(now, i + 1) - 1);
            strand(gc, strand.upTo(done), colour, PLAIN, false);
            if (done >= 1) {
                exchange(gc, strand, colour, now.steps().get(i), t, i * 0.31);
            }
        }
    }

    /** Where the line arrives on each of those that stand on it. */
    private void arrivals(Brush gc, Look now) {
        boolean comes = now.plan().sky() != null && path.wall() != Wall.SHUT && path.wall() != Wall.UNREAD;
        for (int i = comes || !now.beside().isEmpty() ? 0 : 1; i <= now.steps().size(); i++) {
            double x = PortPlan.TRUNK;
            double y = top(now, i);
            gc.setFill(colourOf(now, i));
            gc.fillPolygon(new double[]{x, x - 4, x + 4}, new double[]{y, y - 7, y - 7}, 3);
        }
    }

    /** Whoever else calls the first of them. */
    private void beside(Brush gc, Look now, double t, double done) {
        Color colour = colourOf(now, 0);
        for (int i = 0; i < now.beside().size(); i++) {
            Piece piece = now.beside().get(i);
            if (piece.row().what() instanceof Fold) {
                continue;
            }
            Strand strand = Strand.bent(PortPlan.ROUND, now.plan().from(i, piece.chip().isEmpty() ? now.signs() - 12
                    : PortPlan.CHIP, top(now, 0)));
            strand(gc, strand.upTo(done), colour, under(now.plan().beside().get(i)) ? LIT : PLAIN, false);
            if (done >= 1) {
                exchange(gc, strand, colour, piece, t, i * 0.37);
            }
        }
    }

    /** What the thing itself calls: whatever is pointed at is over the others. */
    private void calls(Brush gc, Look now, List<Piece> called, double t, double done) {
        PortPlan plan = now.plan();
        List<Integer> order = new ArrayList<>();
        for (int i = called.size() - 1; i >= 0; i--) {
            if (!(called.get(i).row().what() instanceof Fold)) {
                order.add(i);
            }
        }
        order.sort(Comparator.comparing(i -> under(plan.called().get(i))));
        for (int i : order) {
            strand(gc, Strand.bent(PortPlan.ROUND, plan.to(i, reached(now, called.get(i)) - 2)).upTo(done), called.get(i).colour(),
                    under(plan.called().get(i)) ? LIT : PLAIN, false);
        }
        for (int i : done < 1 ? List.<Integer>of() : order) {
            double[] line = plan.to(i, reached(now, called.get(i)));
            exchange(gc, Strand.bent(PortPlan.ROUND, line), called.get(i).colour(), called.get(i), t, i * 0.37 + 0.2);
            MapSigns.arrow(gc, line[4], line[5], 1, called.get(i).colour());
        }
    }

    /** Where the line to it ends: at its port, or at its name when it has none. */
    private static double reached(Look now, Piece piece) {
        return piece.chip().isEmpty() ? now.signs() - 5 : PortPlan.CHIP;
    }

    private static void strand(Brush gc, Strand strand, Color colour, double strength, boolean dashed) {
        gc.setLineDashes();
        if (!dashed) {
            gc.setStroke(mixed(colour, strength * 0.2));
            gc.setLineWidth(3.4);
            strand.stroke(gc);
        }
        gc.setStroke(mixed(colour, strength));
        gc.setLineWidth(strength >= 1 ? 1.4 : 1);
        if (dashed) {
            gc.setLineDashes(3, 5);
        }
        strand.stroke(gc);
        gc.setLineDashes();
    }

    /** Light on a line while something goes through: what is asked goes with the arrow, what is answered comes back. */
    private void exchange(Brush gc, Strand strand, Color colour, Piece piece, double t, double offset) {
        Voice voice = voice(piece.talk());
        if (voice == null) {
            if (piece.row().count() > 0) {
                light(gc, strand, colour, 1, t, offset % 1);
            }
            return;
        }
        if (voice.asked() > 0 || voice.calls()) {
            light(gc, strand, colour, 1, t, offset % 1);
        }
        if (voice.answered() > 0 || voice.calls()) {
            light(gc, strand.reversed(), colour, 1, t, (offset + 0.5) % 1);
        }
    }

    // Who calls and who is called

    /** On the line itself. */
    private void step(Brush gc, Look now, int index) {
        Piece piece = now.steps().get(index);
        PortPlan.Spot spot = now.plan().steps().get(index);
        boolean hot = pointed(gc, now, piece, spot, 0);
        if (!piece.chip().isEmpty()) {
            MapSigns.port(gc, piece.chip(), PortPlan.PLATE, spot.y(), now.signs() - PortPlan.BESIDE - PortPlan.PLATE,
                    piece.colour(), false, false, hot);
        } else {
            source(gc, piece, PortPlan.TRUNK, spot.y(), hot);
        }
        words(gc, now, piece, spot, hot, colourOf(now, index + 1));
    }

    /** Beside the line, or under what it is called by. */
    private void row(Brush gc, Look now, Piece piece, PortPlan.Spot spot, boolean calls) {
        boolean hot = pointed(gc, now, piece, spot, PortPlan.CHIP - 4);
        if (!piece.chip().isEmpty()) {
            MapSigns.port(gc, piece.chip(), PortPlan.CHIP, spot.y(), now.signs() - PortPlan.BESIDE - PortPlan.CHIP,
                    piece.colour(), false, false, hot);
        } else if (calls && !(piece.row().what() instanceof Fold)) {
            source(gc, piece, now.signs() - 12, spot.y(), hot);
        }
        words(gc, now, piece, spot, hot, calls ? colourOf(now, 0) : piece.colour());
    }

    /** What has no port to start from: a program that only calls, or a way in. */
    private static void source(Brush gc, Piece piece, double x, double y, boolean hot) {
        Object what = piece.row().what();
        if (what instanceof Edge.Passage || what instanceof Edge.Tunnel || what instanceof Edge.Private) {
            MapSigns.mouth(gc, x, y, piece.colour(), hot);
        } else {
            MapSigns.start(gc, x, y, TEXT);
        }
    }

    private boolean pointed(Brush gc, Look now, Piece piece, PortPlan.Spot spot, double left) {
        double gap = now.detail() == Detail.LEAST ? 2 : 4;
        double top = spot.top() - gap;
        double tall = spot.bottom() - spot.top() + 2 * gap;
        boolean hot = at(left, top, now.end() - left, tall, () -> {
            if (piece.row().what() instanceof Fold) {
                unfolded = true;
                again();
            } else {
                onPick.accept(piece.row().what());
            }
        });
        if (hot) {
            gc.setFill(HOVER);
            gc.fillRoundRect(left, top, now.end() - left, tall, 6, 6);
        }
        return hot;
    }

    /** @param talks the colour of what they say */
    private void words(Brush gc, Look now, Piece piece, PortPlan.Spot spot, boolean hot, Color talks) {
        double x = now.left();
        double y = spot.y();
        List<Program> who = piece.row().who();
        boolean plain = !(piece.row().what() instanceof Fold) && (who.isEmpty() || who.get(0).known());
        if (piece.sign() != null) {
            ProgramSign.draw(gc, piece.sign(), now.signs(), y, piece.colour());
        }
        double end = name(gc, piece.name(), x, y, hot ? TEXT : plain ? MapSigns.DIM : MUTED, LABEL);
        y += (piece.name().size() - 1) * PortPlan.NAME;
        boolean least = now.detail() == Detail.LEAST && !piece.talk().isEmpty();
        // Under the name it is in words, for as long as there is nothing else to say.
        boolean counted = spot.voice() > 0 && !told(voice(piece.talk()));
        String many = piece.row().count() > 1 && !counted ? "×" + piece.row().count() : "";
        if (!many.isEmpty() && end + 7 + width(many, SMALL) <= now.end() - (least ? SMALL_WAVE * PITCH + 6 : 0)) {
            write(gc, many, end + 7, y, MUTED, SMALL);
        }
        if (least) {
            small(gc, now, spot.y(), voice(piece.talk()), talks);
        }
        y += (PortPlan.NAME + PortPlan.WORDS) / 2;
        for (Site site : piece.sites()) {
            boolean opens = !site.url().isEmpty();
            boolean on = opens && at(x - 3, y - 7, width(site.words(), SMALL) + 6, 14, () -> onOpen.accept(site.url()));
            write(gc, site.words(), x, y, on ? TEXT : MapSigns.CYAN, SMALL);
            if (on) {
                line(gc, x, y + 6, x + width(site.words(), SMALL), y + 6, MapSigns.CYAN);
            }
            y += PortPlan.WORDS;
        }
        for (String words : piece.under()) {
            write(gc, words, x, y, MUTED, SMALL);
            y += PortPlan.WORDS;
        }
        if (spot.voice() > 0) {
            talk(gc, now, x, spot.bottom() - spot.voice(), spot.voice(), voice(piece.talk()), piece.row().count(),
                    t("no connection"), talks);
        }
    }

    /** Gives back where its last line ends. */
    private static double name(Brush gc, List<String> lines, double x, double y, Color colour, Font font) {
        double end = x;
        for (String line : lines) {
            end = x + write(gc, line, x, y, colour, font);
            y += PortPlan.NAME;
        }
        return end;
    }

    // How they talk

    /** Null when nobody has listened to any of them. */
    private Voice voice(List<Between> which) {
        return which.stream().map(voices::get).filter(Objects::nonNull).reduce(Voice::and).orElse(null);
    }

    /**
     * The last minute between the two: over the line what was answered, under it what was asked, the newest on the right.
     *
     * @param count how many connections were open at the last reading of the whole server, for when nobody listens
     * @param none  what is said when there is not one
     */
    private static void talk(Brush gc, Look now, double x, double top, double tall, Voice voice, int count,
                             String none, Color colour) {
        List<String> said = said(voice, count, none, now.detail());
        if (voice == null) {
            write(gc, said.get(0), x, top + PortPlan.WORDS / 2, MUTED, SMALL);
            return;
        }
        double words = said.stream().mapToDouble(line -> width(line, SMALL)).max().orElse(0);
        double room = now.end() - x - Math.max(words, width(t("reply {0}", "00.0 KB/s"), SMALL)) - 9;
        double pitch = Math.max(PITCH, Math.min(WIDEST_PITCH, Math.floor(room / Voice.BEATS)));
        int bars = (int) Math.max(6, Math.min(Voice.BEATS, Math.floor(room / pitch)));
        double axis = Math.round(top + tall / 2) + 0.5;
        wave(gc, voice, x, bars, pitch, axis, tall / 2 - 2, colour);
        double apart = Math.max(6.5, tall / 5);
        double y = said.size() == 1 ? axis : axis - apart;
        for (String one : said) {
            write(gc, one, x + bars * pitch + 8, y, voice.talks() || voice.calls() ? MapSigns.DIM : MUTED, SMALL);
            y += 2 * apart;
        }
    }

    /** The same at the end of a name, the last moments only. */
    private static void small(Brush gc, Look now, double y, Voice voice, Color colour) {
        if (voice != null) {
            wave(gc, voice, now.end() - SMALL_WAVE * PITCH, SMALL_WAVE, PITCH, Math.round(y) + 0.5, 6, colour);
        }
    }

    private static void wave(Brush gc, Voice voice, double x, int bars, double pitch, double axis, double tall,
                             Color colour) {
        List<Voice.Beat> beats = voice.beats().subList(voice.beats().size() - bars, voice.beats().size());
        boolean calls = voice.calls();
        double loudest = Math.max(LOUD, beats.stream().mapToDouble(beat -> Math.max(beat.asked(), beat.answered())).max()
                .orElse(0));
        int most = Math.max(4, beats.stream().mapToInt(Voice.Beat::ended).max().orElse(0));
        for (int i = 0; i < bars; i++) {
            Voice.Beat beat = beats.get(i);
            double left = x + i * pitch;
            boolean known = beat.heard() || calls;
            gc.setFill(faded(colour, known ? 0.42 : 0.16));
            gc.fillRect(left, axis - 0.5, known ? pitch : pitch - 1, 1);
            if (calls) {
                bar(gc, left, axis, pitch - 1, tall * Math.sqrt(beat.ended() / (double) most), true, colour);
            } else {
                bar(gc, left, axis, pitch - 1, tall * loud(beat.answered(), loudest), true, colour);
                bar(gc, left, axis, pitch - 1, tall * loud(beat.asked(), loudest), false, faded(colour, 0.6));
            }
        }
    }

    private static void bar(Brush gc, double x, double axis, double wide, double tall, boolean over, Color colour) {
        if (tall > 0) {
            double shown = Math.max(1.5, tall);
            gc.setFill(colour);
            gc.fillRect(x, over ? axis - 0.5 - shown : axis + 0.5, wide, shown);
        }
    }

    /** What is ten times louder is some three times taller, so that a word is still seen beside a flood. */
    private static double loud(double bytes, double loudest) {
        return bytes <= 0 ? 0 : Math.pow(bytes / loudest, 0.45);
    }

    private static List<String> said(Voice voice, int count, String none, Detail detail) {
        if (voice == null) {
            return List.of(open(count, none));
        }
        if (voice.calls()) {
            return detail != Detail.WHOLE ? List.of(t("{0} a minute", voice.ended())) : List.of(voice.ended() == 1
                    ? t("1 call") : t("{0} calls", voice.ended()), t("in a minute"));
        }
        if (voice.talks()) {
            String reply = t("reply {0}", MachineMap.perSecond(voice.answered()));
            String ask = t("ask {0}", MachineMap.perSecond(voice.asked()));
            return detail == Detail.WHOLE ? List.of(reply, ask) : List.of(voice.answered() >= voice.asked() ? reply : ask);
        }
        return List.of(!told(voice) ? open(voice.open(), none) : voice.quiet() < 0 ? Words.context("talk", "quiet")
                : t("quiet {0}", ago(voice.quiet())));
    }

    /** Whether there is more to say than how many connections are open: how much they talk, or that nobody does. */
    private static boolean told(Voice voice) {
        return voice != null && (voice.calls() || voice.open() > 0 && voice.asked() >= 0 || voice.talks());
    }

    private static String open(int count, String none) {
        return count == 0 ? none : count == 1 ? t("1 connection") : t("{0} connections", count);
    }

    private static String ago(double seconds) {
        long whole = Math.round(seconds);
        return whole < 60 ? whole + " s" : whole < 3600 ? whole / 60 + " min" : whole < 172800 ? whole / 3600 + " h"
                : t("{0} d", whole / 86400);
    }

    // The thing itself

    private static void ground(Brush gc, Look now) {
        PortPlan.Spot spot = now.plan().self();
        gc.setFill(PICKED);
        gc.fillRoundRect(0, spot.top() - 5, now.end(), spot.bottom() - spot.top() + 10, 8, 8);
    }

    private void self(Brush gc, Look now) {
        Self self = now.self();
        PortPlan.Spot spot = now.plan().self();
        double left = PortPlan.PLATE;
        double wide = now.signs() - PortPlan.BESIDE - left;
        double tall = PortPlan.PLATE_TALL;
        double top = spot.y() - tall / 2;
        gc.setFill(WELL);
        gc.fillRoundRect(left, top, wide, tall, 7, 7);
        gc.setFill(faded(self.colour(), self.numbered() ? 0.34 : 0.1));
        gc.fillRoundRect(left, top, wide, tall, 7, 7);
        gc.setStroke(self.colour());
        gc.setLineWidth(self.numbered() ? 1.6 : 1.1);
        if (!self.numbered() && told.program() != null) {
            gc.setLineDashes(3, 3);
        }
        gc.strokeRoundRect(left + 0.5, top + 0.5, wide - 1, tall - 1, 7, 7);
        gc.setLineDashes();
        Font font = self.numbered() ? TITLE : SMALL;
        write(gc, self.plate(), left + (wide - width(self.plate(), font)) / 2, spot.y() + 0.5, self.numbered() ? TEXT
                : self.colour(), font);
        double x = now.left();
        double y = spot.y();
        if (self.sign() != null) {
            ProgramSign.draw(gc, self.sign(), now.signs(), y, self.colour());
        }
        name(gc, self.name(), x, y, TEXT, TITLE);
        y += (self.name().size() - 1) * PortPlan.NAME + (PortPlan.NAME + PortPlan.WORDS) / 2 + 1;
        for (String words : self.under()) {
            write(gc, words, x, y, MUTED, SMALL);
            y += PortPlan.WORDS;
        }
        y += 6;
        for (Beside one : self.others()) {
            double middle = y + one.row() * 20;
            Endpoint port = one.other().port();
            boolean hot = at(x + one.x() - 2, middle - 9, one.wide() + 4, 18, () -> onPick.accept(port));
            MapSigns.chip(gc, one.other().words(), x + one.x(), middle, one.wide(), NetworkTree.colourOf(port), false, hot);
        }
        if (self.hidden() > 0 && !self.others().isEmpty()) {
            Beside last = self.others().get(self.others().size() - 1);
            write(gc, "+" + self.hidden(), x + last.x() + last.wide() + 8, y + last.row() * 20, MUTED, SMALL);
        }
    }
}
