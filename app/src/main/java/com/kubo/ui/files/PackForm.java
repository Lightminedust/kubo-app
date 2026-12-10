package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.FileCommands;
import com.kubo.files.ServerTools;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.scope.Format;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Packing entries of one folder into an archive: what goes in, its kind, its name and where it goes, drawn as it will
 * be. Measured on the server before anything is written, so the rights, the room and a name already taken are told
 * first; nothing is written over without a click that says so. A kind the server has no program for is offered to
 * install.
 */
final class PackForm {

    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.ROOT);
    /** Entries of the folder offered as tiles at most; the picked ones always are. */
    private static final int OFFERED = 30;

    private final ActionCard card;
    private final FilesView view;
    private final String folder;
    private final ServerTools tools;
    private final Button go;
    private final Set<String> picked;
    private final List<RemoteEntry> entries;
    private final ArchivePicture picture = ArchivePicture.pack();
    private final KuboCard.Field name;
    private final Label ending = KuboCard.mono("");
    private final Label into = KuboCard.mono("");
    private final VBox checked = new VBox(6);
    private final PauseTransition settle = new PauseTransition(Duration.millis(350));
    private ArchiveFormat format = ArchiveFormat.TAR_GZ;
    private String destination;
    private boolean replace;
    private ArchiveCommands.Measure measure;
    private boolean measuring;
    private int asked;

    private PackForm(ActionCard card, FilesView view, String folder, List<String> picked, ServerTools tools,
                     Button go) {
        this.card = card;
        this.view = view;
        this.folder = folder;
        this.tools = tools;
        this.go = go;
        this.picked = new LinkedHashSet<>(picked);
        this.entries = view.entriesOf(folder);
        this.destination = folder;
        String base = picked.size() == 1 ? entries.stream().filter(entry -> entry.name().equals(picked.get(0)))
                .findFirst().map(PackForm::base).orElse(picked.get(0))
                : RemoteEntry.folder(folder).name().isEmpty() ? "archive" : RemoteEntry.folder(folder).name();
        this.name = KuboCard.Field.text(null, t("name"), stamped(base));
    }

    /**
     * @param picked entries of the folder picked to start with
     * @param back   the menu before
     */
    static void show(ActionCard card, FilesView view, String folder, List<String> picked, Runnable back) {
        card.form(Glyph.Kind.PACKAGE, ArchivePicture.ARCHIVE, picked.size() == 1 ? picked.get(0)
                : t("{0} entries", picked.size()), folder, card.wideWidth());
        card.setMark(t("pack"));
        if (back != null) {
            card.secondary(t("back"), back);
        }
        Button go = card.primary(t("archive it"), () -> { });
        go.setDisable(true);
        card.say(KuboCard.Tone.WORKING, t("reading the server…"));
        view.withTools(tools -> {
            card.say(KuboCard.Tone.NOTE, "");
            new PackForm(card, view, folder, picked, tools, go).fill(back);
        });
    }

    private void fill(Runnable back) {
        card.pin(picture);

        // What goes in: the folder's entries, the picked ones first.
        List<RemoteEntry> offered = new ArrayList<>();
        for (String chosen : picked) {
            offered.add(entries.stream().filter(entry -> entry.name().equals(chosen)).findFirst()
                    .orElse(RemoteEntry.folder(RemoteEntry.join(folder, chosen))));
        }
        for (RemoteEntry entry : entries) {
            if (offered.size() >= OFFERED) {
                break;
            }
            if (!picked.contains(entry.name())) {
                offered.add(entry);
            }
        }
        List<KuboCard.Option<String>> options = offered.stream().map(entry -> new KuboCard.Option<>(entry.name(),
                entry.isDirectory() ? Glyph.Kind.FOLDER : entry.type() == RemoteEntry.Type.LINK ? Glyph.Kind.LINK
                        : Glyph.Kind.FILE, entry.name(), entry.isDirectory() ? ""
                        : Format.bytes(Math.max(0, entry.sizeBytes())), BranchStyle.color(entry),
                entry.type() == RemoteEntry.Type.OTHER ? t("not a regular file") : null)).toList();
        KuboCard.Toggles<String> what = new KuboCard.Toggles<>(options, picked, (value, on) -> {
            if (on) {
                picked.add(value);
            } else {
                picked.remove(value);
            }
            changed();
        });
        VBox whatBox = new VBox(8, what);
        int left = entries.size() - (int) offered.stream().filter(entries::contains).count();
        if (left > 0) {
            whatBox.getChildren().add(KuboCard.line(t("+{0} more in this folder", left)));
        }
        card.section(t("what goes in"), whatBox);

        // Its kind
        List<KuboCard.Option<ArchiveFormat>> kinds = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (ArchiveFormat kind : ArchiveFormat.WRITABLE) {
            String lacks = tools.missingToWrite(kind);
            if (!lacks.isEmpty() && !missing.contains(lacks)) {
                missing.add(lacks);
            }
            kinds.add(new KuboCard.Option<>(kind, Glyph.Kind.PACKAGE, kind.tag(), kindLine(kind),
                    ArchivePicture.ARCHIVE, lacks.isEmpty() ? null : t("needs {0}", lacks)));
        }
        if (!tools.missingToWrite(format).isEmpty()) {
            format = ArchiveFormat.WRITABLE.stream().filter(kind -> tools.missingToWrite(kind).isEmpty())
                    .findFirst().orElse(format);
        }
        KuboCard.Choice<ArchiveFormat> kind = new KuboCard.Choice<>(kinds, format, chosen -> {
            format = chosen;
            changed();
        });
        VBox kindBox = new VBox(8, kind);
        if (!missing.isEmpty()) {
            FlowPane installs = new FlowPane(8, 8);
            for (String program : missing) {
                List<String> now = List.copyOf(picked);
                installs.getChildren().add(KuboCard.smallQuiet(t("install {0}", program), () -> InstallForm.show(
                        card, view, program, () -> show(card, view, folder, now, back),
                        () -> view.cardFor(RemoteEntry.join(folder, now.isEmpty() ? "" : now.get(0)),
                                next -> next.showPack(folder, now)))));
            }
            kindBox.getChildren().add(installs);
        }
        card.section(t("kind"), kindBox);

        // Its name and where it goes
        HBox nameRow = new HBox(8, name, ending);
        nameRow.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(name, Priority.ALWAYS);
        ending.setPadding(new javafx.geometry.Insets(7, 0, 0, 0));
        name.input().textProperty().addListener((observable, before, now) -> changed());
        card.section(t("name"), nameRow);

        into.setWrapText(true);
        into.setMinHeight(Region.USE_PREF_SIZE);
        HBox.setHgrow(into, Priority.ALWAYS);
        into.setMaxWidth(Double.MAX_VALUE);
        Button browse = KuboCard.smallQuiet(t("browse…"), () -> view.pickFolder(t("where it goes"), destination,
                path -> {
                    destination = path;
                    changed();
                }));
        Button here = KuboCard.smallQuiet(t("here"), () -> {
            destination = folder;
            changed();
        });
        HBox intoRow = new HBox(10, Glyph.of(Glyph.Kind.SERVER, 15, BranchStyle.FOLDER), into, here, browse);
        intoRow.setAlignment(Pos.CENTER_LEFT);
        card.section(t("into"), intoRow);

        card.section(t("check"), checked);
        settle.setOnFinished(event -> measure());
        go.setOnAction(event -> start());
        ActionCard.enter(name, go);
        changed();
        measure();
    }

    private static String kindLine(ArchiveFormat kind) {
        return switch (kind) {
            case TAR_GZ -> t("usual");
            case ZIP -> t("opens anywhere");
            case TAR_XZ -> t("smallest");
            case TAR_ZST -> t("fastest");
            case TAR -> t("not compressed");
            default -> kind.compressor();
        };
    }

    // What changed

    private void changed() {
        ending.setText(format.extension());
        into.setText(destination);
        List<RemoteEntry> shown = picked.stream().map(chosen -> entries.stream()
                .filter(entry -> entry.name().equals(chosen)).findFirst()
                .orElse(RemoteEntry.folder(RemoteEntry.join(folder, chosen)))).toList();
        String detail = format.tag() + (measure != null && measure.bytes() > 0 ? "  ·  " + Format.bytes(measure.bytes())
                : "");
        picture.set(shown, 0, output().map(path -> RemoteEntry.folder(path).name()).orElse(format.extension()),
                detail, destination, "", 0);
        Optional<String> problem = FileCommands.nameProblem(name.text() + format.extension());
        name.say(problem.map(ActionCard::lower).orElse(""), false);
        // A new measure, once the typing settles: the name may be taken, the room is another folder's.
        measure = null;
        settle.playFromStart();
        paint();
    }

    private Optional<String> output() {
        String typed = name.text().strip();
        if (typed.isEmpty() || FileCommands.nameProblem(typed + format.extension()).isPresent()) {
            return Optional.empty();
        }
        return Optional.of(RemoteEntry.join(destination, typed + format.extension()));
    }

    private void measure() {
        settle.stop();
        Optional<String> output = output();
        if (picked.isEmpty() || output.isEmpty() || view.browser() == null) {
            measuring = false;
            paint();
            return;
        }
        int token = ++asked;
        measuring = true;
        paint();
        List<String> names = List.copyOf(picked);
        String where = destination;
        view.work(() -> view.browser().measure(folder, names, where, output.get()), found -> {
            if (token != asked) {
                return;
            }
            measuring = false;
            measure = found == null ? null : found.orElse(null);
            if (measure == null) {
                card.say(KuboCard.Tone.PROBLEM, t("could not measure it"));
            } else {
                card.say(KuboCard.Tone.NOTE, "");
            }
            picture.set(picked.stream().map(chosen -> entries.stream().filter(entry -> entry.name().equals(chosen))
                            .findFirst().orElse(RemoteEntry.folder(RemoteEntry.join(folder, chosen)))).toList(), 0,
                    RemoteEntry.folder(output.get()).name(), format.tag() + (measure != null && measure.bytes() > 0
                            ? "  ·  " + Format.bytes(measure.bytes()) : ""), destination, "", 0);
            paint();
        });
    }

    /** The check section and the button, from what is known now. */
    private void paint() {
        checked.getChildren().clear();
        String blocked = null;
        if (picked.isEmpty()) {
            blocked = t("nothing picked");
        } else if (output().isEmpty()) {
            blocked = t("no name");
        } else if (!tools.missingToWrite(format).isEmpty()) {
            blocked = t("needs {0}", tools.missingToWrite(format));
        } else if (packsItself() && !tools.gnuTar() && !format.isZip()) {
            // GNU tar leaves the archive being written out, zip too; another tar would pack it into itself.
            blocked = t("it would go inside what it packs");
        }
        if (blocked != null) {
            checked.getChildren().add(Parts.fact(t("state"), blocked, KuboCard.AMBER));
            go.setDisable(true);
            return;
        }
        if (measuring || measure == null) {
            checked.getChildren().add(Parts.fact(t("state"), measuring ? t("measuring…") : t("not measured"),
                    null));
            go.setDisable(true);
            return;
        }
        checked.getChildren().add(Parts.fact(t("packs"), Format.bytes(measure.bytes()) + "  ·  "
                + t("{0} entries", Format.count(Math.max(0, measure.entries()))), null));
        if (measure.unreadable() > 0) {
            checked.getChildren().add(Parts.fact(t("unreadable"), t("{0} entries, left out",
                    Format.count(measure.unreadable())), KuboCard.AMBER));
        }
        if (measure.freeBytes() >= 0) {
            boolean tight = measure.freeBytes() < measure.bytes();
            checked.getChildren().add(Parts.fact(t("free there"), Format.bytes(measure.freeBytes())
                    + (tight ? "  ·  " + t("less than it packs") : ""), tight ? KuboCard.AMBER : null));
        }
        boolean stop = false;
        if (!measure.writable()) {
            checked.getChildren().add(Parts.fact(t("writes"), view.elevated() ? t("not writable")
                    : t("not writable, root may"), KuboCard.RED));
            stop = true;
        }
        if (measure.exists()) {
            String taken = output().map(path -> RemoteEntry.folder(path).name()).orElse("");
            KuboCard.Toggles<Boolean> over = new KuboCard.Toggles<>(List.of(new KuboCard.Option<>(true,
                    Glyph.Kind.RESTART, t("replace it"), t("{0} is lost", taken), KuboCard.RED)),
                    replace ? List.of(true) : List.of(), (value, on) -> {
                        replace = on;
                        paint();
                    });
            checked.getChildren().addAll(Parts.fact(t("name"), t("{0} is already there", taken), KuboCard.AMBER),
                    over);
            stop |= !replace;
        } else {
            replace = false;
        }
        go.setText(measure.exists() && replace ? t("replace it") : t("archive it"));
        go.setDisable(stop);
    }

    /** True when the archive would be written inside a folder it packs. */
    private boolean packsItself() {
        for (String chosen : picked) {
            String path = RemoteEntry.join(folder, chosen);
            if (destination.equals(path) || destination.startsWith(path + "/")) {
                return true;
            }
        }
        return false;
    }

    private void start() {
        Optional<String> output = output();
        if (output.isEmpty() || measure == null || go.isDisabled()) {
            return;
        }
        view.closeCard();
        view.pack(folder, List.copyOf(picked), output.get(), format, replace && measure.exists(),
                Math.max(0, measure.entries()));
    }

    // Names

    /** What an archive of one entry is named after: a folder's name, a file's without its ending. */
    static String base(RemoteEntry entry) {
        if (entry.isDirectory()) {
            return entry.name();
        }
        String name = ArchiveFormat.ofName(entry.name()).isPresent() ? ArchiveFormat.baseName(entry.name())
                : entry.name();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    /** A name and the time: "site-20261209-1412". */
    static String stamped(String base) {
        return stamped(base, LocalDateTime.now());
    }

    static String stamped(String base, LocalDateTime now) {
        return base + "-" + STAMP.format(now);
    }

    /** "site-20261209-1412.tar.gz", or with "-2" and up when that one is taken in the folder as read. */
    static String freeName(List<RemoteEntry> there, String base, ArchiveFormat format) {
        return freeName(there, base, format, LocalDateTime.now());
    }

    static String freeName(List<RemoteEntry> there, String base, ArchiveFormat format, LocalDateTime now) {
        Set<String> taken = there.stream().map(RemoteEntry::name).collect(Collectors.toSet());
        String stem = stamped(base, now);
        String name = stem + format.extension();
        for (int i = 2; taken.contains(name); i++) {
            name = stem + "-" + i + format.extension();
        }
        return FileCommands.nameProblem(name).isPresent() ? stamped("archive", now) + format.extension() : name;
    }
}
