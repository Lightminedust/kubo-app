package com.kubo.ui.secrets;

import static com.kubo.i18n.Words.t;

import com.kubo.i18n.Words;
import com.kubo.model.secrets.Secrets;
import com.kubo.model.secrets.Secrets.Kind;
import com.kubo.model.secrets.Secrets.Reach;
import com.kubo.model.secrets.Secrets.Secret;
import com.kubo.model.secrets.Secrets.Tone;
import com.kubo.secrets.SecretsService.Said;
import com.kubo.secrets.SecretsService.Tried;
import com.kubo.ui.FineSigns;
import com.kubo.ui.Glyph;
import com.kubo.ui.MapSigns;
import com.kubo.ui.drawn.SidePane;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.paint.Color;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Beside the wires: what to put right, what the server opens elsewhere and who commits as whom; or all there is to know of the one picked. */
final class KeysSide extends SidePane {

    interface Hands {
        void pick(Secret secret);

        /** Only what opens this place. */
        void place(String place);

        void cure(Secret secret, String flag);

        void restrict(List<Secret> all);

        /** Puts back the rights that were taken last. */
        void undo();

        void reveal(Secret secret);

        void read(String path);

        void repository(Secret secret);

        void copyPublic(Secret key);

        void copy(String words, String said);

        /** @param to a name of the ssh config, or user@host */
        void attempt(Secret key, String to);
    }

    private static final double FLAW = 40;
    private static final double LINE = 23;
    private static final double LABEL = 108;
    private static final int FIRST = 7;

    private final Hands hands;
    private Secrets read;
    private List<Secret> base = List.of();
    private Secret picked;
    private Map<String, Tried> tried = Map.of();
    private String undo = "";
    private boolean all;
    private double tall;
    private Instant now = Instant.now();

    KeysSide(Hands hands) {
        this.hands = hands;
    }

    void setNow(Instant now) {
        this.now = now;
    }

    /** @param undo what was changed last and can be put back, or empty */
    void show(Secrets read, List<Secret> base, Secret picked, Map<String, Tried> tried, String undo) {
        if (picked != this.picked) {
            scrollTo(0);
        }
        this.read = read;
        this.base = base;
        this.picked = picked;
        this.tried = tried;
        this.undo = undo;
        paint();
    }

    @Override
    protected double content(double width) {
        return tall;
    }

    @Override
    protected void draw(GraphicsContext gc, double w, double h, double t) {
        if (read == null) {
            tall = 0;
            return;
        }
        double start = 6 - Math.round(offset());
        double end = picked == null ? overview(gc, w, start) : one(gc, picked, w, start);
        tall = end - start + 14;
    }

    // All of them

    private double overview(GraphicsContext gc, double w, double y) {
        List<Secret> flaws = base.stream().filter(one -> one.tone() == Tone.BAD || one.tone() == Tone.WARN).toList();
        boolean grave = flaws.stream().anyMatch(one -> one.tone() == Tone.BAD);
        head(gc, flaws.isEmpty() ? t("nothing to fix") : t("to fix"), flaws.isEmpty() ? MapSigns.GREEN : grave ? FineSigns.FAULT : MapSigns.AMBER,
                flaws.isEmpty() ? "" : String.valueOf(flaws.size()), w, y);
        List<Secret> open = flaws.stream().filter(KeysSide::safeToShut).toList();
        if (!undo.isEmpty()) {
            wordTo(gc, t("put back"), w, y, MapSigns.AMBER, hands::undo);
        } else if (open.size() > 1) {
            wordTo(gc, t("keep {0} to their owner", open.size()), w, y, MapSigns.DIM, () -> hands.restrict(open));
        }
        y += TITLE + 3;
        if (!undo.isEmpty()) {
            for (String line : wrapped(undo, FineSigns.SAID, w, 2)) {
                write(gc, line, 0, y - 5, MUTED, FineSigns.SAID);
                y += 16;
            }
            y += 8;
        }
        int many = all || flaws.size() <= FIRST + 1 ? flaws.size() : FIRST;
        for (Secret one : flaws.subList(0, many)) {
            flaw(gc, one, w, y);
            y += FLAW;
        }
        if (many < flaws.size() || all && flaws.size() > FIRST + 1) {
            word(gc, all ? t("fewer") : t("{0} more", flaws.size() - many), 0, y - 4, MUTED, FineSigns.SAID, () -> {
                all = !all;
                paint();
            });
            y += LINE;
        }
        y += 14;

        Map<String, List<Secret>> places = new LinkedHashMap<>();
        base.forEach(one -> one.places().forEach(place -> places.computeIfAbsent(place, its -> new ArrayList<>()).add(one)));
        if (!places.isEmpty()) {
            head(gc, t("what opens from here"), MapSigns.CYAN, String.valueOf(places.size()), w, y);
            y += TITLE;
            List<Map.Entry<String, List<Secret>>> sorted = places.entrySet().stream()
                    .sorted(Comparator.comparingInt((Map.Entry<String, List<Secret>> one) -> one.getValue().size()).reversed()).toList();
            for (Map.Entry<String, List<Secret>> place : sorted) {
                place(gc, place.getKey(), place.getValue(), w, y);
                y += LINE;
            }
            y += 16;
        }
        return identities(gc, w, y);
    }

    /** Files only their owner uses: nothing stops working when nobody else reads them. */
    private static boolean safeToShut(Secret one) {
        return one.tooOpen() && one.kind() != Kind.DOTENV && one.kind() != Kind.CERTIFICATE && one.kind() != Kind.TLS_KEY
                && one.kind() != Kind.REMOTE;
    }

    private void flaw(GraphicsContext gc, Secret one, double w, double y) {
        Color ink = KeysWords.ink(one.tone());
        String flag = one.flags().isEmpty() ? "" : one.flags().get(0);
        boolean hot = hit(0, y - 18, w, FLAW - 4, () -> hands.pick(one));
        FineSigns.sign(gc, 0, y, 30, 22, KeysWords.sign(one.kind()), ink, hot);
        String cure = KeysWords.cure(one, flag);
        String words = cure == null ? "" : cure;
        double end = w - (words.isEmpty() ? 0 : width(words, FineSigns.SAID) + 14);
        String name = KeysMap.Shorter.path(one.name(), NAME, end - 42);
        double x = 42 + write(gc, name, 42, y - 8, hot ? Color.WHITE : TEXT, NAME) + 9;
        String who = KeysWords.holder(one);
        if (!who.isEmpty() && width(who, FineSigns.SAID) <= end - x) {
            write(gc, who, x, y - 8, QUIET, FineSigns.SAID);
        }
        write(gc, cut(KeysWords.fault(one, flag), FineSigns.SAID, w - 42), 42, y + 9, ink, FineSigns.SAID);
        if (cure != null) {
            wordTo(gc, words, w, y - 8, MapSigns.DIM, () -> hands.cure(one, flag));
        }
    }

    private void place(GraphicsContext gc, String place, List<Secret> its, double w, double y) {
        boolean hot = hit(0, y - 11, w, 22, () -> hands.place(place));
        Glyph.drawThin(gc, KeysWords.placeSign(place), 1, Math.round(y - 7), 14, KeysWords.placeInk(place));
        double each = Math.min(9, 90.0 / Math.max(1, its.size()));
        double ribs = w - its.size() * each;
        write(gc, KeysMap.Shorter.path(KeysWords.place(place), FineSigns.LINE, ribs - 36), 24, y, hot ? Color.WHITE : TEXT, FineSigns.LINE);
        for (int i = 0; i < its.size(); i++) {
            gc.setFill(faded(KeysWords.ink(its.get(i).tone()), 0.85));
            gc.fillRect(ribs + i * each, y - 5, Math.max(1, each - 2.5), 10);
        }
    }

    private double identities(GraphicsContext gc, double w, double y) {
        head(gc, t("who commits as whom"), FineSigns.VIOLET, "", w, y);
        y += TITLE;
        if (read.identities().isEmpty()) {
            write(gc, t("no git identity set"), 0, y, QUIET, FineSigns.LINE);
            return y + LINE;
        }
        for (Secrets.Identity one : read.identities()) {
            boolean keyed = !one.signingKey().isBlank();
            Glyph.drawThin(gc, Glyph.Kind.COMMIT, 1, Math.round(y - 7), 14, FineSigns.VIOLET);
            write(gc, one.owner().equals("*") ? t("everyone") : one.owner(), 24, y, TEXT, NAME);
            writeTo(gc, !keyed ? t("commits not signed") : one.signs() ? t("commits signed") : t("signing off"), w, y,
                    !keyed ? QUIET : one.signs() ? MapSigns.GREEN : MapSigns.AMBER, FineSigns.SAID);
            y += 19;
            String name = one.name().isBlank() && one.email().isBlank() ? t("no name set") : (one.name() + "  " + one.email()).strip();
            for (String line : wrapped(name, FineSigns.LINE, w - 24, 2)) {
                write(gc, line, 24, y, MUTED, FineSigns.LINE);
                y += 16;
            }
            if (keyed) {
                String key = keyPath(one);
                String said = one.signingKey().startsWith("key::") ? one.format() : one.signingKey();
                double x = 24 + write(gc, one.format().isBlank() ? t("signs with") : t("signs with {0}", one.format()), 24, y + 2, QUIET,
                        FineSigns.SAID) + 8;
                word(gc, KeysMap.Shorter.path(said, FineSigns.SAID, w - x), x, y + 2, MUTED, FineSigns.SAID, key.isEmpty() ? null : () ->
                        hands.read(key));
                y += 19;
            }
            if (!one.helper().isBlank()) {
                double x = 24 + write(gc, t("passwords kept by"), 24, y + 2, QUIET, FineSigns.SAID) + 8;
                write(gc, cut(one.helper().equals("store") ? t("a file in clear") : one.helper(), FineSigns.SAID, w - x), x, y + 2,
                        one.helper().equals("store") ? MapSigns.AMBER : MUTED, FineSigns.SAID);
                y += 19;
            }
            word(gc, KeysMap.Shorter.path(one.file(), FineSigns.SAID, w - 24), 24, y + 3, MUTED, FineSigns.SAID, () -> hands.read(one.file()));
            y += 30;
        }
        return y;
    }

    /** Where the signing key is as a path, or empty when it is an id kept by gpg. */
    static String keyPath(Secrets.Identity identity) {
        String key = identity.signingKey().strip();
        if (key.startsWith("key::")) {
            return "";
        }
        if (key.startsWith("~/")) {
            String file = identity.file();
            String home = file.endsWith("/.gitconfig") ? file.substring(0, file.length() - "/.gitconfig".length())
                    : file.endsWith("/.config/git/config") ? file.substring(0, file.length() - "/.config/git/config".length()) : "";
            return home.isEmpty() ? "" : home + key.substring(1);
        }
        return key.startsWith("/") ? key : "";
    }

    // One of them

    private double one(GraphicsContext gc, Secret one, double w, double y) {
        Color ink = KeysWords.ink(one.tone());
        FineSigns.sign(gc, 0, y + 12, 40, 32, KeysWords.sign(one.kind()), ink, true);
        double x = 54;
        for (String line : wrapped(one.name(), FineSigns.WHO, w - x, 2)) {
            write(gc, line, x, y + 3, TEXT, FineSigns.WHO);
            y += 18;
        }
        write(gc, KeysWords.state(one.tone()), x, y + 3, ink, FineSigns.LINE);
        y += 34;
        for (String line : wrapped(one.path(), FineSigns.LINE, w, 3)) {
            write(gc, line, 0, y, MapSigns.DIM, FineSigns.LINE);
            y += 16;
        }
        y += 6;
        Map<String, Runnable> verbs = new LinkedHashMap<>();
        verbs.put(t("in the files"), () -> hands.reveal(one));
        String text = text(one);
        if (text != null) {
            verbs.put(t("read it"), () -> hands.read(text));
        }
        if (one.kind() == Kind.REMOTE) {
            verbs.put(t("its repository"), () -> hands.repository(one));
        }
        verbs.put(t("copy the path"), () -> hands.copy(one.path(), t("path copied")));
        x = 0;
        for (Map.Entry<String, Runnable> verb : verbs.entrySet()) {
            if (x > 0 && x + width(verb.getKey(), FineSigns.SAID) > w) {
                x = 0;
                y += LINE;
            }
            x += word(gc, verb.getKey(), x, y, MUTED, FineSigns.SAID, verb.getValue()) + 20;
        }
        y += 34;

        if (!one.flags().isEmpty()) {
            head(gc, t("to fix"), ink, one.flags().size() > 1 ? String.valueOf(one.flags().size()) : "", w, y);
            y += TITLE;
            for (String flag : one.flags()) {
                String cure = KeysWords.cure(one, flag);
                double end = w - (cure == null ? 0 : width(cure, FineSigns.SAID) + 14);
                FineSigns.dot(gc, 5, y, ink, 2.6);
                double top = y;
                for (String line : wrapped(KeysWords.fault(one, flag), FineSigns.LINE, end - 18, 2)) {
                    write(gc, line, 18, y, TEXT, FineSigns.LINE);
                    y += 16;
                }
                if (cure != null) {
                    wordTo(gc, cure, w, top, MapSigns.DIM, () -> hands.cure(one, flag));
                }
                y += 9;
            }
            y += 10;
        }
        y = reads(gc, one, w, y);
        y = opens(gc, one, w, y);
        return about(gc, one, w, y);
    }

    /** What reading it opens, or null when there is no text in it. */
    private static String text(Secret one) {
        return switch (one.kind()) {
            case GPG, HOST_KEY -> null;
            case CERTIFICATE -> one.path().replaceFirst("/?$", "/") + "fullchain.pem";
            default -> one.file();
        };
    }

    /** The three doors of a file: its owner, its group, everyone. */
    private double reads(GraphicsContext gc, Secret one, double w, double y) {
        if (one.mode().isEmpty()) {
            return y;
        }
        head(gc, t("its file"), MapSigns.CYAN, one.mode(), w, y);
        y += TITLE + 4;
        String bits = one.mode().substring(one.mode().length() - 3);
        boolean shared = one.lying().reach() == Reach.GROUP || one.lying().reach() == Reach.EVERYONE && (bits.charAt(1) - '0' & 4) != 0;
        List<String> with = one.lying().with();
        String group = one.lying().group().isEmpty() ? t("its group") : one.lying().group();
        y = door(gc, t("owner"), one.lying().group().isEmpty() ? one.owner() : owner(one), bits.charAt(0) - '0', MapSigns.GREEN, w, y);
        boolean empty = !one.lying().group().isEmpty() && with.isEmpty();
        double room = w - LABEL - width(t("reads and writes"), FineSigns.SAID) - 14;
        y = door(gc, t("group"), empty && width(group + "  \u00b7  " + t("nobody else"), FineSigns.LINE) > room ? t("nobody else")
                : group + (empty ? "  \u00b7  " + t("nobody else") : with.isEmpty() ? "" : "  \u00b7  " + (with.size() > 3
                ? t("{0} accounts", with.size()) : String.join(", ", with))), bits.charAt(1) - '0', shared && !empty ? MapSigns.AMBER : QUIET, w, y);
        y = door(gc, t("the others"), t("every account"), bits.charAt(2) - '0', (bits.charAt(2) - '0' & 6) != 0 ? FineSigns.FAULT : QUIET, w, y);
        return y + 14;
    }

    private static String owner(Secret one) {
        return one.kind() == Kind.CERTIFICATE || one.kind() == Kind.HOST_KEY ? "root" : one.owner();
    }

    private double door(GraphicsContext gc, String name, String who, int bits, Color ink, double w, double y) {
        boolean open = (bits & 6) != 0;
        write(gc, name, 0, y, QUIET, FineSigns.LINE);
        String can = (bits & 6) == 6 ? t("reads and writes") : (bits & 4) != 0 ? t("reads") : (bits & 2) != 0 ? t("writes") : t("nothing");
        double said = width(can, FineSigns.SAID);
        write(gc, KeysMap.Shorter.path(who, FineSigns.LINE, w - LABEL - said - 14), LABEL, y, open ? TEXT : FineSigns.DEAD, FineSigns.LINE);
        write(gc, can, w - said, y, open ? ink : FineSigns.DEAD, FineSigns.SAID);
        return y + LINE;
    }

    /** Where it goes, and what the place said when it was tried. */
    private double opens(GraphicsContext gc, Secret one, double w, double y) {
        List<String> places = one.places();
        boolean key = one.kind() == Kind.SSH_KEY;
        // A locked key asks for its passphrase, which only its owner knows.
        boolean tries = key && !"yes".equals(one.facts().get("passphrase"));
        if (places.isEmpty() && !tries) {
            return y;
        }
        head(gc, Words.context("key", "opens"), KeysWords.placeInk(places.isEmpty() ? "" : places.get(0)), places.isEmpty() ? t("not known") : "",
                w, y);
        y += TITLE;
        List<String> called = one.facts().containsKey("ssh name") ? List.of(one.facts().get("ssh name").split(", ")) : List.of();
        for (int i = 0; i < places.size(); i++) {
            String place = places.get(i);
            Glyph.drawThin(gc, KeysWords.placeSign(place), 1, Math.round(y - 7), 14, KeysWords.placeInk(place));
            String to = i < called.size() ? called.get(i) : "";
            double end = w;
            if (tries && !to.isEmpty()) {
                end -= wordTo(gc, t("try it"), w, y, MapSigns.DIM, () -> hands.attempt(one, to)) + 14;
            }
            List<String> lines = wrapped(KeysWords.place(place), FineSigns.LINE, end - 24, 2);
            for (String line : lines) {
                write(gc, line, 24, y, TEXT, FineSigns.LINE);
                y += 16;
            }
            y = told(gc, tried.get(one.path() + " " + to), w, y) + 8;
        }
        if (tries && called.isEmpty()) {
            String to = "git@github.com";
            write(gc, "github.com", 24, y, MUTED, FineSigns.LINE);
            Glyph.drawThin(gc, Glyph.Kind.BRANCH, 1, Math.round(y - 7), 14, QUIET);
            wordTo(gc, t("try it"), w, y, MapSigns.DIM, () -> hands.attempt(one, to));
            y = told(gc, tried.get(one.path() + " " + to), w, y + 16) + 8;
        }
        return y + 12;
    }

    private static double told(GraphicsContext gc, Tried tried, double w, double y) {
        if (tried == null) {
            return y;
        }
        String words = switch (tried.said()) {
            case OPENS -> tried.who().isEmpty() ? t("it opens") : t("it opens, as {0}", tried.who());
            case REFUSED -> t("it is refused");
            case UNKNOWN_HOST -> t("this server has never seen its host key");
            case TOO_OPEN -> t("ssh does not use it as long as others can read it");
            case UNREACHED -> tried.words().isBlank() ? t("no answer") : tried.words();
        };
        Color ink = tried.said() == Said.OPENS ? MapSigns.GREEN : tried.said() == Said.REFUSED ? FineSigns.FAULT : MapSigns.AMBER;
        for (String line : wrapped(words, FineSigns.SAID, w - 24, 3)) {
            write(gc, line, 24, y + 1, ink, FineSigns.SAID);
            y += 16;
        }
        return y;
    }

    private double about(GraphicsContext gc, Secret one, double w, double y) {
        head(gc, t(one.kind().word()), FineSigns.VIOLET, "", w, y);
        y += TITLE;
        if (one.kind() == Kind.SSH_KEY) {
            write(gc, t("public half"), 0, y, QUIET, FineSigns.LINE);
            word(gc, t("copy"), LABEL, y, MapSigns.DIM, FineSigns.LINE, () -> hands.copyPublic(one));
            y += LINE;
        }
        if (one.kind() == Kind.AUTHORIZED) {
            for (Secrets.LetIn key : read.letIn()) {
                if (key.account().equals(one.owner())) {
                    Glyph.drawThin(gc, Glyph.Kind.KEY, 1, Math.round(y - 7), 14, MapSigns.CYAN);
                    double said = writeTo(gc, key.type(), w, y, QUIET, FineSigns.SAID);
                    write(gc, KeysMap.Shorter.path(key.name().isEmpty() ? key.fingerprint() : key.name(), FineSigns.LINE, w - said - 38), 24, y, TEXT,
                            FineSigns.LINE);
                    y += LINE;
                }
            }
        }
        for (Map.Entry<String, String> fact : one.facts().entrySet()) {
            if (fact.getKey().equals("user") && fact.getValue().equals("token")) {
                continue;
            }
            boolean print = fact.getKey().equals("fingerprint");
            write(gc, cut(t(fact.getKey()), FineSigns.LINE, LABEL - 8), 0, y, QUIET, FineSigns.LINE);
            double end = w;
            if (print) {
                end -= wordTo(gc, t("copy"), w, y, MUTED, () -> hands.copy(fact.getValue(), t("fingerprint copied"))) + 12;
            }
            String value = fact.getKey().equals("passphrase") ? Words.context("passphrase", fact.getValue())
                    : fact.getKey().equals("token") ? t(fact.getValue()) : fact.getValue();
            for (String line : wrapped(value, FineSigns.LINE, end - LABEL, 4)) {
                write(gc, line, LABEL, y, TEXT, FineSigns.LINE);
                y += 16;
            }
            y += LINE - 16;
        }
        if (one.lying().written() != null) {
            write(gc, t("written"), 0, y, QUIET, FineSigns.LINE);
            String age = KeysWords.age(one.lying().written(), now);
            write(gc, one.lying().written().toString().substring(0, 10) + "  \u00b7  " + age, LABEL, y, TEXT, FineSigns.LINE);
            y += LINE;
        }
        List<Secret> same = !one.facts().containsKey("fingerprint") ? List.of() : read.secrets().stream().filter(other -> other != one
                && one.facts().get("fingerprint").equals(other.facts().get("fingerprint"))).toList();
        for (Secret other : same) {
            write(gc, t("same key"), 0, y, MapSigns.AMBER, FineSigns.LINE);
            word(gc, KeysMap.Shorter.path(other.path(), FineSigns.LINE, w - LABEL), LABEL, y, TEXT, FineSigns.LINE, () -> hands.pick(other));
            y += LINE;
        }
        return y;
    }
}
