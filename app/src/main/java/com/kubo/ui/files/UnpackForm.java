package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.files.ArchiveCommands;
import com.kubo.files.ArchiveCommands.Placement;
import com.kubo.files.ArchiveFormat;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.FileCommands;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.scope.Format;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.util.List;

/**
 * Extracting an archive, or one entry of it, into a folder of the server: what comes out, where and how it lands,
 * drawn as it will be. What climbs out of the archive or runs through one of its links is never written, and said.
 * Files already there are kept unless replacing them is picked; owners are kept only as root, asked for.
 */
final class UnpackForm {

    private final ActionCard card;
    private final FilesView view;
    private final RemoteEntry archive;
    private final ArchiveIndex index;
    private final ArchiveMember member;
    private final Button go;
    private final ArchivePicture picture = ArchivePicture.unpack();
    private final KuboCard.Field name;
    private final Label into = KuboCard.mono("");
    private final VBox how = new VBox(10);
    private final VBox facts = new VBox(6);
    private boolean whole;
    private String destination;
    private Placement placement = Placement.AUTO;
    private boolean replace;
    private boolean keepOwners;

    private UnpackForm(ActionCard card, FilesView view, RemoteEntry archive, ArchiveIndex index, ArchiveMember member,
                       String destination, Button go) {
        this.card = card;
        this.view = view;
        this.archive = archive;
        this.index = index;
        this.member = member;
        this.whole = member == null;
        this.destination = destination;
        this.go = go;
        this.name = KuboCard.Field.text(null, t("folder name"), folderName(archive.name()));
    }

    /**
     * @param inner the entry inside the archive to extract, or null for all of it
     * @param back  the menu before
     */
    static void show(ActionCard card, FilesView view, RemoteEntry archive, String inner, Runnable back) {
        card.form(Glyph.Kind.BOX, ArchivePicture.ARCHIVE, inner == null || inner.isEmpty() ? archive.name()
                : RemoteEntry.folder("/" + inner).name(), archive.path(), card.wideWidth());
        card.setMark(t("extract"));
        if (back != null) {
            card.secondary(t("back"), back);
        }
        Button go = card.primary(t("extract it"), () -> { });
        go.setDisable(true);
        card.say(KuboCard.Tone.WORKING, t("reading {0}", archive.name()));
        String beside = view.archives().inside(archive.path()) ? view.archives().serverFolder(archive.path())
                : RemoteEntry.parentOf(archive.path()).orElse("/");
        view.withArchive(archive, index -> {
            card.say(KuboCard.Tone.NOTE, "");
            ArchiveMember member = inner == null || inner.isEmpty() ? null : index.member(inner).orElse(null);
            new UnpackForm(card, view, archive, index, member, beside, go).fill();
        }, listing -> {
            if (!listing.missing().isEmpty()) {
                InstallForm.show(card, view, listing.missing(), back, () -> view.cardFor(archive.path(),
                        next -> next.showUnpack(archive, inner)));
                return;
            }
            card.say(KuboCard.Tone.PROBLEM, ActionCard.lower(listing.error()));
        });
    }

    private void fill() {
        card.pin(picture);
        if (member != null) {
            KuboCard.Choice<Boolean> what = new KuboCard.Choice<>(List.of(
                    new KuboCard.Option<>(false, member.isDirectory() ? Glyph.Kind.FOLDER : Glyph.Kind.FILE,
                            member.name(), member.isDirectory() ? t("{0} entries", Format.count(count(index, member)))
                            : sizeOf(member), BranchStyle.color(index.entry(member))),
                    new KuboCard.Option<>(true, Glyph.Kind.BOX, t("everything"), t("{0} entries",
                            Format.count(index.listing().members().size())), ArchivePicture.ARCHIVE)),
                    false, chosen -> {
                        whole = chosen;
                        changed();
                    });
            card.section(t("what"), what);
        }

        into.setWrapText(true);
        into.setMinHeight(Region.USE_PREF_SIZE);
        into.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(into, Priority.ALWAYS);
        Button browse = KuboCard.smallQuiet(t("browse…"), () -> view.pickFolder(t("where it goes"), destination,
                path -> {
                    destination = path;
                    changed();
                }));
        HBox intoRow = new HBox(10, Glyph.of(Glyph.Kind.SERVER, 15, BranchStyle.FOLDER), into, browse);
        intoRow.setAlignment(Pos.CENTER_LEFT);
        card.section(t("into"), intoRow);

        card.section(t("how"), how);
        card.section(t("check"), facts);
        name.input().textProperty().addListener((observable, before, now) -> changed());
        go.setOnAction(event -> start());
        ActionCard.enter(name, go);
        buildHow();
        changed();
    }

    /** How it lands, for everything: its own folder, a new one, or beside what is there. */
    private void buildHow() {
        how.getChildren().clear();
        if (!whole && member != null || index.format().isSingle()) {
            how.getChildren().add(KuboCard.line(t("beside what is there, under a name of its own")));
            return;
        }
        String auto = index.singleTop().map(top -> t("as {0}", top)).orElse(t("in a new folder"));
        KuboCard.Choice<Placement> choice = new KuboCard.Choice<>(List.of(
                new KuboCard.Option<>(Placement.AUTO, Glyph.Kind.FOLDER, t("its own folder"), auto,
                        BranchStyle.FOLDER),
                new KuboCard.Option<>(Placement.FOLDER, Glyph.Kind.PLUS, t("a new folder"), t("named below"),
                        BranchStyle.FOLDER),
                new KuboCard.Option<>(Placement.MERGE, Glyph.Kind.ARROWS, t("beside the rest"),
                        t("in {0} as it is", RemoteEntry.folder(destination).name().isEmpty() ? "/"
                                : RemoteEntry.folder(destination).name()), KuboCard.AMBER)),
                placement, chosen -> {
                    placement = chosen;
                    buildHow();
                    changed();
                });
        how.getChildren().add(choice);
        if (placement != Placement.MERGE) {
            how.getChildren().add(name);
        } else {
            KuboCard.Choice<Boolean> existing = new KuboCard.Choice<>(List.of(
                    new KuboCard.Option<>(false, Glyph.Kind.SHIELD, t("keep them"), t("files already there"),
                            KuboCard.GREEN),
                    new KuboCard.Option<>(true, Glyph.Kind.RESTART, t("replace them"), t("files already there"),
                            KuboCard.RED)),
                    replace, chosen -> {
                        replace = chosen;
                        changed();
                    });
            how.getChildren().add(existing);
        }
        if (!index.format().isZip()) {
            KuboCard.Toggles<Boolean> owners = new KuboCard.Toggles<>(List.of(new KuboCard.Option<>(true,
                    Glyph.Kind.USER, t("keep its owners"), t("as the archive names them"), KuboCard.VIOLET,
                    view.elevated() ? null : t("needs root"))), keepOwners && view.elevated() ? List.of(true)
                    : List.of(), (value, on) -> keepOwners = on);
            how.getChildren().add(owners);
        }
    }

    private void changed() {
        into.setText(destination);
        boolean one = !whole && member != null;
        List<RemoteEntry> out = one ? List.of(index.entry(member))
                : index.children("").stream().map(index::entry).toList();
        String landing = one ? member.name() : index.format().isSingle() ? ArchiveFormat.baseName(archive.name())
                : switch (placement) {
                    case AUTO -> index.singleTop().orElse(name.text());
                    case FOLDER -> name.text();
                    default -> "";
                };
        String detail = index.format().tag() + (archive.sizeBytes() >= 0 && !view.archives().inside(archive.path())
                ? "  ·  " + Format.bytes(archive.sizeBytes()) : "");
        picture.set(out, 0, archive.name(), detail, destination, landing, refused().size());
        paint();
    }

    private void paint() {
        facts.getChildren().clear();
        boolean one = !whole && member != null;
        long bytes = one ? (member.isDirectory() ? index.bytesUnder(member.path()) : member.size()) : index.bytes();
        long entries = one ? count(index, member) : index.listing().members().size();
        facts.getChildren().add(Parts.fact(t("takes"), (index.sizesKnown() ? Format.bytes(bytes) : "?") + "  ·  "
                + t("{0} entries", Format.count(entries)), null));
        int kept = refused().size();
        if (kept > 0) {
            facts.getChildren().add(Parts.fact(t("kept out"), t("{0} entries climb out or run through a link",
                    Format.count(kept)), KuboCard.RED));
        }
        if (index.encrypted() > 0 && !one) {
            facts.getChildren().add(Parts.fact(t("encrypted"), t("{0} entries, left out",
                    Format.count(index.encrypted())), KuboCard.AMBER));
        }
        if (index.listing().truncated()) {
            facts.getChildren().add(Parts.fact(t("listing"), t("first {0} entries only",
                    Format.count(index.listing().members().size())), KuboCard.AMBER));
        }
        String problem = null;
        if (!one && !index.format().isSingle() && placement != Placement.MERGE) {
            problem = FileCommands.nameProblem(name.text()).map(ActionCard::lower).orElse(null);
            name.say(problem == null ? "" : problem, false);
        }
        if (!one && placement == Placement.MERGE && replace) {
            facts.getChildren().add(Parts.fact(t("files there"), t("written over"), KuboCard.RED));
        }
        go.setText(!one && placement == Placement.MERGE && replace ? t("extract over them") : t("extract it"));
        go.setDisable(problem != null);
    }

    private List<ArchiveMember> refused() {
        if (whole || member == null) {
            return index.refused();
        }
        return index.refused().stream().filter(found -> found.path().equals(member.path())
                || found.path().startsWith(member.path() + "/")).toList();
    }

    private void start() {
        if (go.isDisabled()) {
            return;
        }
        boolean one = !whole && member != null;
        ArchiveCommands.Extraction what;
        try {
            what = one ? member(index, member, destination, keepOwners && view.elevated())
                    : whole(index, archive.name(), destination, placement, name.text(), replace,
                    keepOwners && view.elevated());
        } catch (IllegalArgumentException refused) {
            card.say(KuboCard.Tone.PROBLEM, ActionCard.lower(refused.getMessage()));
            return;
        }
        view.closeCard();
        view.extract(archive.path(), what, one ? count(index, member) : index.listing().members().size());
    }

    // Extractions

    /** The new folder's name for an archive: its name without its ending. */
    static String folderName(String archiveName) {
        String base = ArchiveFormat.baseName(archiveName);
        return FileCommands.nameProblem(base).isPresent() ? "extracted" : base;
    }

    /**
     * Everything an archive holds. One file packed alone, a ".gz", lands beside the rest under a name of its own.
     */
    static ArchiveCommands.Extraction whole(ArchiveIndex index, String archiveName, String destination,
                                            Placement placement, String name, boolean replace, boolean keepOwners) {
        long bytes = index.sizesKnown() ? index.bytes() : 0;
        if (index.format().isSingle()) {
            String landed = ArchiveFormat.baseName(archiveName);
            String[] parts = split(landed);
            ArchiveMember only = index.listing().members().isEmpty()
                    ? new ArchiveMember(landed, landed, RemoteEntry.Type.FILE, 0, false, Instant.EPOCH, "", "", "", "",
                    false, false, -1)
                    : index.listing().members().get(0);
            return new ArchiveCommands.Extraction(destination, Placement.MEMBER, parts[0], parts[1], List.of(only),
                    List.of(), bytes, false, keepOwners);
        }
        String folder = placement == Placement.MERGE ? "" : FileCommands.nameProblem(name).isPresent()
                ? "extracted" : name;
        return new ArchiveCommands.Extraction(destination, placement, folder, "", List.of(), index.refused(), bytes,
                replace, keepOwners);
    }

    /** One entry, file or folder, beside what is there under a free name. */
    static ArchiveCommands.Extraction member(ArchiveIndex index, ArchiveMember member, String destination,
                                             boolean keepOwners) {
        String[] parts = member.isDirectory() ? new String[]{member.name(), ""} : split(member.name());
        if (FileCommands.nameProblem(parts[0] + parts[1]).isPresent()) {
            parts = new String[]{"extracted", ""};
        }
        long bytes = !index.sizesKnown() ? 0 : member.isDirectory() ? index.bytesUnder(member.path()) : member.size();
        List<ArchiveMember> refused = index.refused().stream().filter(found -> found.path().equals(member.path())
                || found.path().startsWith(member.path() + "/")).toList();
        return new ArchiveCommands.Extraction(destination, Placement.MEMBER, parts[0], parts[1], List.of(member),
                refused, bytes, false, keepOwners);
    }

    /** Entries one extraction of an entry writes, for its progress. */
    static long count(ArchiveIndex index, ArchiveMember member) {
        return member.isDirectory() ? Math.max(1, index.under(member.path()).size()) : 1;
    }

    /** "access.log" gives "access" and ".log"; a name without an ending, or a hidden one, keeps it all. */
    static String[] split(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? new String[]{name.substring(0, dot), name.substring(dot)} : new String[]{name, ""};
    }

    private static String sizeOf(ArchiveMember member) {
        return member.sizeKnown() ? Format.bytes(member.size()) : "?";
    }
}
