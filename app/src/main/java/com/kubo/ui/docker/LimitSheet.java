package com.kubo.ui.docker;

import static com.kubo.i18n.Words.t;

import com.kubo.docker.Remake;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.Moment;
import com.kubo.model.docker.Yard;
import com.kubo.ui.FineSigns;
import com.kubo.ui.docker.YardStrip.Stop;
import com.kubo.ui.docker.YardStrip.Tie;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** What a container may take of the server, whether it comes back by itself, how long its log gets: at once, or in its file. */
final class LimitSheet extends MakeSheet {

    private static final long MEGA = 1L << 20;
    private static final Pattern SIZE = Pattern.compile("(\\d+(?:[.,]\\d+)?)\\s*(k|m|g|t)?[boi]*", Pattern.CASE_INSENSITIVE);

    /** The sizes that are offered, five of them at a time. */
    private static final List<Long> STEPS = java.util.stream.LongStream.of(128, 256, 512, 1024, 2048, 4096, 8192, 16_384, 32_768, 65_536)
            .map(size -> size * MEGA)
            .boxed().toList();
    private static final int OFFERED = 5;

    /** How big the log may get: one file of it, and how many. */
    private record Kept(String most, String files) {
    }

    private final BoxFacts.Rights rights;
    private final String policy;
    private final Kept keeps;
    private final Pick memory;
    private final Pick cores;
    private final Segments<String> comes;
    private final Segments<Kept> log;
    private final Segments<Boolean> where;

    /**
     * @param more it is short of memory: the next size is chosen
     * @param back it does not come back with the server: that it does is chosen
     */
    LimitSheet(YardDesk desk, Box box, boolean more, boolean back) {
        super(desk, box, t("settings of {0}", box.called()), t("apply"));
        rights = box.facts().rights();
        policy = box.facts().life().policy().isEmpty() ? "no" : box.facts().life().policy();
        Yard yard = desk.yard();
        long all = yard.machine().memory();
        long most = Math.max(rights.memory(), box.memory());
        long wanted = more ? STEPS.stream().filter(size -> size >= 1.5 * most && (all <= 0 || size < all)).findFirst().orElse(0L) : rights.memory();
        memory = new Pick(sizes(all, wanted, Math.max(most, 512 * MEGA)), wanted, "1.5 GB", LimitSheet::size, this::planned);
        section(t("memory"), memory);
        cores = new Pick(shares(yard.machine().cores()), rights.cores(), "1.5", text -> {
            try {
                double figure = Double.parseDouble(text.replace(',', '.'));
                return figure > 0 && figure <= 1024 ? figure : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }, this::planned);
        section(t("cores"), cores);
        boolean always = policy.equals("always");
        comes = new Segments<>(List.of(new Cell<>(always ? "always" : "unless-stopped", t("always"),
                        always ? "" : t("but not after somebody stopped it")), new Cell<>("on-failure", t("when it fails")),
                        new Cell<>("no", t("never"))),
                back ? "unless-stopped" : policy, value -> planned());
        section(t("starts again"), comes);
        keeps = new Kept(box.facts().log().most(), box.facts().log().files());
        boolean limits = List.of("json-file", "local").contains(box.facts().log().driver());
        List<Cell<Kept>> kinds = new ArrayList<>(List.of(new Cell<>(new Kept("", ""), t("no limit"), "",
                limits ? null : t("docker does not keep it here")),
                new Cell<>(new Kept("10m", "3"), whole(30 * MEGA)), new Cell<>(new Kept("20m", "5"), whole(100 * MEGA))));
        if (!keeps.most().isEmpty() && kinds.stream().noneMatch(one -> one.value().equals(keeps))) {
            Double one = size(keeps.most());
            int files = keeps.files().matches("[1-9]\\d{0,3}") ? Integer.parseInt(keeps.files()) : 1;
            kinds.add(1, new Cell<>(keeps, one == null ? keeps.most() : whole((long) (one * files))));
        }
        log = new Segments<>(kinds, keeps, value -> planned());
        section(t("log"), log);
        boolean stack = !box.stack().isEmpty();
        where = new Segments<>(List.of(new Cell<>(false, t("now, nothing stops"),
                stack ? t("its file does not know: gone the next time it is applied") : ""),
                new Cell<>(true, stack ? t("in its file") : t("made again"), t("made again, cut while it starts"))), false, value -> planned());
        section(t("applied"), where);
        begin();
    }

    private static String whole(long bytes) {
        return BoxWords.whole(bytes);
    }

    /** Those that are near what it needs: a line of them, with the limit it has and the one it would be given. */
    private List<Cell<Double>> sizes(long all, long wanted, long near) {
        List<Long> own = java.util.stream.Stream.of(rights.memory(), wanted).filter(size -> size > 0).distinct().toList();
        List<Long> sizes = new ArrayList<>(own);
        STEPS.stream().filter(size -> (all <= 0 || size < all) && !own.contains(size))
                .sorted(java.util.Comparator.comparingDouble(size -> Math.abs(Math.log((double) size / near)))).limit(OFFERED - own.size())
                .forEach(sizes::add);
        List<Cell<Double>> cells = new ArrayList<>();
        cells.add(new Cell<>(0.0, t("no limit"), all > 0 ? t("up to the {0} of the server", whole(all)) : ""));
        sizes.stream().sorted().forEach(size -> cells.add(new Cell<>((double) size, whole(size))));
        return cells;
    }

    private List<Cell<Double>> shares(int all) {
        List<Cell<Double>> cells = new ArrayList<>();
        cells.add(new Cell<>(0.0, t("no limit"), all == 1 ? t("up to the only core") : all > 1 ? t("up to the {0} cores", all) : ""));
        List<Double> shares = new ArrayList<>(List.of(0.5, 1.0, 2.0, 4.0));
        if (rights.cores() > 0 && !shares.contains(rights.cores())) {
            shares.add(rights.cores());
        }
        shares.stream().filter(share -> all <= 0 || share < all || share == rights.cores()).sorted()
                .forEach(share -> cells.add(new Cell<>(share, BoxWords.cores(share, 2))));
        return cells;
    }

    /** A size as people write it: 512 MB, 1.5g, 2 Go. */
    static Double size(String text) {
        Matcher its = SIZE.matcher(text.strip());
        if (!its.matches()) {
            return null;
        }
        double figure = Double.parseDouble(its.group(1).replace(',', '.'));
        String unit = its.group(2) == null ? "m" : its.group(2).toLowerCase(Locale.ROOT);
        double bytes = figure * (1L << 10 * ("kmgt".indexOf(unit) + 1));
        return bytes < 1 || bytes > 1L << 50 ? null : (double) (long) bytes;
    }

    private long wanted() {
        return (long) memory.chosen();
    }

    private boolean limited() {
        return wanted() != rights.memory() || cores.chosen() != rights.cores();
    }

    private boolean logged() {
        return !log.chosen().equals(keeps);
    }

    private boolean comesOtherwise() {
        return !comes.chosen().equals(policy);
    }

    @Override
    protected List<Remake.Wish> wishes() {
        List<Remake.Wish> all = new ArrayList<>();
        if (limited()) {
            all.add(new Remake.Limit(wanted(), cores.chosen()));
        }
        if (comesOtherwise()) {
            all.add(new Remake.Comes(comes.chosen()));
        }
        if (logged()) {
            all.add(new Remake.Log(log.chosen().most(), log.chosen().files()));
        }
        return all;
    }

    /** Docker changes the memory, the cores and the coming back of one that runs; its log is set once and for all when it is made. */
    @Override
    protected boolean light() {
        return !where.chosen() && !logged() && (limited() || comesOtherwise());
    }

    @Override
    protected String refusal() {
        if (memory.wrong() || cores.wrong()) {
            return t("a figure is missing");
        }
        if (wanted() > 0 && wanted() < 6 * MEGA) {
            return t("docker gives {0} at least", whole(6 * MEGA));
        }
        return limited() && wanted() > 0 && box.runs() && wanted() < box.memory() ? t("it takes {0} now", BoxWords.size(box.memory())) : "";
    }

    @Override
    protected String note() {
        return logged() && !where.chosen() ? t("its log is only set when it is made: it is made again") : "";
    }

    @Override
    protected void send() {
        primaryButton().setDisable(true);
        say(Tone.WORKING, t("sending"));
        desk.send(this, t("settings of {0}", box.called()), () -> desk.docker().limits(box.id(), wanted(), cores.chosen(), comes.chosen()),
                told(null), done(null), why -> {
                    if (why != null) {
                        say(Tone.PROBLEM, why);
                        primaryButton().setDisable(false);
                    }
                });
    }

    @Override
    protected void draw() {
        Yard yard = desk.yard();
        List<Stop> stops = new ArrayList<>();
        stops.add(Stop.box(BoxWords.colour(box), box.called(), limit(box.memory(), rights.memory(), rights.cores()), BoxWords.share(yard, box))
                .over(limited() ? t("now") : ""));
        if (limited() && refusal().isEmpty()) {
            long most = wanted() > 0 ? wanted() : yard.machine().memory();
            double share = most <= 0 ? 0 : wanted() > 0 ? (double) box.memory() / most : Math.sqrt((double) box.memory() / most);
            stops.add(Stop.box(FineSigns.VIOLET, box.called(), limit(box.memory(), wanted(), cores.chosen()), share).over(t("then")));
        }
        strip.show(stops, List.of(Tie.of(FineSigns.VIOLET)));
    }

    private static String limit(long takes, long memory, double cores) {
        String its = memory > 0 ? t("{0} of {1}", BoxWords.size(takes), whole(memory)) : t("{0}, no limit", BoxWords.size(takes));
        return cores > 0 ? its + "  ·  " + (cores == 1 ? t("1 core") : t("{0} cores", BoxWords.cores(cores, 2))) : its;
    }

    /** What was changed, in a few words. */
    private String changes() {
        List<String> all = new ArrayList<>();
        if (wanted() != rights.memory()) {
            all.add(wanted() == 0 ? t("memory without a limit") : t("{0} of memory", whole(wanted())));
        }
        if (cores.chosen() != rights.cores()) {
            all.add(cores.chosen() == 0 ? t("cores without a limit") : cores.chosen() == 1 ? t("1 core")
                    : t("{0} cores", BoxWords.cores(cores.chosen(), 2)));
        }
        if (comesOtherwise()) {
            all.add(switch (comes.chosen()) {
                case "no" -> t("no longer starts again");
                case "on-failure" -> t("starts again when it fails");
                default -> t("starts again by itself");
            });
        }
        if (logged()) {
            all.add(log.chosen().most().isEmpty() ? t("log without a limit") : t("log limited"));
        }
        return String.join(", ", all);
    }

    @Override
    protected Moment done(YardJobs.Outcome outcome) {
        return desk.moment(Moment.What.CHANGED, box, changes(), 0);
    }

    @Override
    protected String told(YardJobs.Outcome outcome) {
        String cut = outcome == null ? "" : JobWords.cut(outcome.away());
        return box.called() + "  ·  " + changes() + (cut.isEmpty() ? "" : "  ·  " + cut);
    }

    /** Only for the previews. */
    void chooseForPreview(double size, double share, boolean file) {
        memory.choose(size);
        cores.choose(share);
        where.choose(file);
        planned();
    }
}
