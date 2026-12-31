package com.kubo.ui.files;

import static com.kubo.i18n.Words.t;

import com.kubo.command.CommandEntry;
import com.kubo.files.ArchiveIndex;
import com.kubo.files.FileCommands;
import com.kubo.files.FileFacts;
import com.kubo.files.FolderSize;
import com.kubo.files.FileFacts.Someone;
import com.kubo.files.FileFacts.Stat;
import com.kubo.files.Reach;
import com.kubo.model.files.ArchiveMember;
import com.kubo.model.files.PermissionMode;
import com.kubo.model.files.RemoteEntry;
import com.kubo.ui.Glyph;
import com.kubo.ui.KuboCard;
import com.kubo.ui.Parts;
import com.kubo.ui.look.Worn;
import com.kubo.ui.scope.Format;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Everything about one entry, in its card. On top, who can reach it, drawn lane by lane through the folders on the
 * way. Under it what the server says in one round trip: what it is, its sizes, its times, its rights down to ACLs,
 * attributes and capabilities, the disk it is on, the links it goes through. What takes time is read on a click and
 * shown in place: a folder sized to its depths, fingerprints, who has it open, where it comes from, what an archive
 * holds. A program the server lacks for one part is offered to install there.
 *
 * <p>Inside an archive, what the archive says about the entry, and its fingerprint read straight out of it.
 */
final class PropertiesForm {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("EEE d MMM yyyy  HH:mm:ss",
            Locale.ENGLISH).withZone(ZoneId.systemDefault());

    private PropertiesForm() {
    }

    /**
     * @param back    the step before, or null when the card opened on this
     * @param counted true to size the folder at once
     */
    static void show(ActionCard card, FilesView view, RemoteEntry entry, Runnable back, boolean counted) {
        card.form(Glyph.Kind.EYE, KuboCard.CYAN, ActionCard.displayName(entry), entry.path(), card.wideWidth());
        card.setMark(t("properties"));
        card.remember(() -> show(card, view, entry, back, counted));
        if (back != null) {
            card.secondary(t("back"), back);
        }
        card.secondary(t("copy path"), () -> view.copyPath(entry));
        if (view.archives().inside(entry.path())) {
            member(card, view, entry);
            return;
        }
        if (view.browser() == null) {
            return;
        }
        card.say(KuboCard.Tone.WORKING, t("reading {0}", ActionCard.displayName(entry)));
        view.run(() -> view.browser().facts(entry.path()), result -> {
            Optional<FileFacts> facts = result.success() ? FileFacts.parse(entry.path(), result.output())
                    : Optional.empty();
            if (facts.isEmpty()) {
                card.say(KuboCard.Tone.PROBLEM, ActionCard.lower(FileCommands.problem(result).lines().findFirst()
                        .orElse(t("no answer"))));
                return;
            }
            card.say(KuboCard.Tone.NOTE, "");
            Button measure = fill(card, view, entry, facts.get(), back);
            if (counted && measure != null) {
                measure.fire();
            }
        });
    }

    // A file or folder of the server

    /** @return what sizes the folder, null for a file */
    static Button fill(ActionCard card, FilesView view, RemoteEntry entry, FileFacts facts, Runnable back) {
        Stat stat = facts.stat();
        Stat shown = facts.target() != null ? facts.target() : stat;
        boolean folder = shown.isDirectory();
        Runnable again = () -> show(card, view, entry, back, false);
        card.pin(new AccessNest(facts.walk(), walkers(facts, shown)));

        // What it is
        VBox what = rows();
        if (facts.fileTool()) {
            what.getChildren().add(Parts.fact(t("kind"), facts.kind().isEmpty() ? stat.type() : facts.kind(), null));
            if (!facts.mime().isEmpty()) {
                what.getChildren().add(Parts.fact(t("mime"), facts.mime() + (facts.encoding().isEmpty() ? ""
                        : "  ·  " + facts.encoding()), null));
            }
        } else {
            what.getChildren().add(Parts.fact(t("kind"), stat.type(), null, install(card, view, "file", again,
                    entry)));
        }
        if (facts.text() != null && facts.isText()) {
            FileFacts.Text text = facts.text();
            what.getChildren().add(Parts.fact(t("lines"), Format.count(text.lines()), null));
            String endings = text.carriageReturns() == 0 ? "lf"
                    : text.carriageReturns() >= text.lines() ? "crlf"
                    : t("mixed  ·  {0} crlf", Format.count(text.carriageReturns()));
            what.getChildren().add(Parts.fact(t("endings"), endings + (text.bom() ? "  ·  bom" : ""),
                    text.carriageReturns() > 0 && text.carriageReturns() < text.lines() ? KuboCard.AMBER : null));
            if (!text.endsWithNewline() && shown.size() > 0) {
                what.getChildren().add(Parts.fact(t("last line"), t("no newline at the end"), KuboCard.AMBER));
            }
            if (!text.shebang().isEmpty()) {
                what.getChildren().add(Parts.fact(t("runs with"), text.shebang(), null));
            }
        }
        card.section(t("what"), what);

        // Its sizes
        VBox size = rows();
        size.getChildren().add(Parts.fact(t("size"), Format.bytes(shown.size()) + (shown.size() >= 1024
                ? "  ·  " + Format.count(shown.size()) + " B" : ""), null));
        boolean sparse = shown.isFile() && shown.size() > 65536 && shown.onDisk() < shown.size() * 0.9;
        size.getChildren().add(Parts.fact(t("on disk"), Format.bytes(shown.onDisk()) + (sparse ? "  ·  "
                + t("sparse") : ""), null));
        size.getChildren().add(Parts.fact("inode", shown.inode() + "  ·  " + t("{0} links", shown.links())
                + "  ·  " + t("device {0}", shown.device()), null));
        Button measure = folder ? KuboCard.smallQuiet(t("size it, all the way down"), () -> { }) : null;
        if (folder) {
            VBox measured = rows();
            measure.setOnAction(event -> folderSize(view, entry.path(), measure, measured));
            size.getChildren().addAll(measure, measured);
        }
        card.section(t("size"), size);

        // Its times
        VBox times = rows();
        times.getChildren().addAll(
                Parts.fact(t("modified"), when(shown.modified()), null),
                Parts.fact(t("inode changed"), when(shown.changed()), null),
                Parts.fact(t("last read"), when(shown.accessed()), null),
                Parts.fact(t("born"), when(shown.born()), null));
        card.section(t("times"), times);

        // Its rights
        VBox rights = rows();
        Button change = KuboCard.smallQuiet(t("change…"), () -> card.showPermissions(entry));
        change.setDisable(PermissionMode.parseSymbolic(entry.permissions()).isEmpty()
                || entry.type() == RemoteEntry.Type.LINK);
        rights.getChildren().add(Parts.fact(t("mode"), shown.octal() + "  ·  " + shown.symbolic(), null, change));
        rights.getChildren().add(Parts.fact(t("owner"), shown.owner() + "  ·  uid " + shown.uid(), null));
        rights.getChildren().add(Parts.fact(t("group"), shown.group() + "  ·  gid " + shown.gid(), null));
        if (!facts.aclTool()) {
            rights.getChildren().add(Parts.fact("acl", t("unknown"), KuboCard.AMBER, install(card, view, "getfacl",
                    again, entry)));
        } else if (facts.extendedAcl()) {
            for (String line : facts.acl()) {
                if (line.matches("(default:)?(user|group):[^:]+:.*") || line.startsWith("default:")
                        || line.startsWith("mask:")) {
                    rights.getChildren().add(Parts.fact("acl", line, KuboCard.AMBER));
                }
            }
        } else {
            rights.getChildren().add(Parts.fact("acl", t("none beyond the mode"), null));
        }
        if (!facts.attrTool()) {
            rights.getChildren().add(Parts.fact(t("attributes"), t("unknown"), KuboCard.AMBER, install(card, view,
                    "lsattr", again, entry)));
        } else if (!facts.attributes().isEmpty()) {
            String notable = attributes(facts.attributes());
            rights.getChildren().add(Parts.fact(t("attributes"), facts.attributes() + (notable.isEmpty() ? ""
                    : "  ·  " + notable), notable.isEmpty() ? null : KuboCard.AMBER));
        }
        if (!folder) {
            if (!facts.capTool()) {
                rights.getChildren().add(Parts.fact(t("capabilities"), t("unknown"), KuboCard.AMBER, install(card,
                        view, "getcap", again, entry)));
            } else if (!facts.capabilities().isEmpty()) {
                rights.getChildren().add(Parts.fact(t("capabilities"), facts.capabilities(), KuboCard.AMBER));
            }
        }
        if (!facts.selinux().isEmpty()) {
            rights.getChildren().add(Parts.fact("selinux", facts.selinux(), null));
        }
        card.section(t("rights"), rights);

        // The way there, when it is a link
        if (stat.isLink()) {
            VBox link = rows();
            String from = entry.path();
            for (String hop : facts.chain()) {
                link.getChildren().add(Parts.fact("→", hop, null));
                from = hop;
            }
            link.getChildren().add(Parts.fact(t("ends at"), facts.finalPath().isEmpty() ? from : facts.finalPath(),
                    facts.broken() ? KuboCard.RED : null));
            if (facts.broken()) {
                link.getChildren().add(Parts.fact(t("state"), t("broken: nothing there"), KuboCard.RED));
            }
            card.section(t("link"), link);
        }

        // The disk it is on
        if (facts.mount() != null || facts.diskSize() > 0) {
            VBox disk = rows();
            FileFacts.Mount mount = facts.mount();
            if (mount != null) {
                disk.getChildren().add(Parts.fact(t("mount"), mount.target() + "  ·  " + mount.source()
                        + "  ·  " + mount.type(), null));
                List<String> flags = new ArrayList<>();
                if (mount.has("ro")) {
                    flags.add(t("read only"));
                }
                if (mount.has("noexec")) {
                    flags.add(t("no program runs from it"));
                }
                if (mount.has("nosuid")) {
                    flags.add("nosuid");
                }
                if (mount.has("nodev")) {
                    flags.add("nodev");
                }
                if (!flags.isEmpty()) {
                    disk.getChildren().add(Parts.fact(t("options"), String.join("  ·  ", flags),
                            mount.has("ro") ? KuboCard.RED : KuboCard.AMBER));
                }
            }
            if (facts.diskSize() > 0) {
                double used = 1 - (double) Math.max(0, facts.diskFree()) / facts.diskSize();
                disk.getChildren().add(Parts.fact(t("free"), t("{0} of {1}", Format.bytes(facts.diskFree()),
                        Format.bytes(facts.diskSize())), used > 0.95 ? KuboCard.RED : used > 0.85 ? KuboCard.AMBER
                        : null, Parts.bar(used, used > 0.95 ? KuboCard.RED : used > 0.85 ? KuboCard.AMBER
                        : KuboCard.GREEN, 120)));
            }
            card.section(t("disk"), disk);
        }

        // What an archive holds
        if (view.archives().opens(entry)) {
            VBox held = rows();
            Button look = KuboCard.smallQuiet(t("read the listing"), () -> { });
            look.setOnAction(event -> archive(card, view, entry, look, held));
            held.getChildren().add(look);
            view.archives().fresh(entry).ifPresent(index -> {
                held.getChildren().clear();
                archiveFacts(card, view, entry, index, held);
            });
            card.section(t("archive"), held);
        }

        // Its fingerprint
        if (shown.isFile()) {
            card.section(t("fingerprint"), fingerprints(algorithm -> () -> view.browser().fingerprint(entry.path(),
                    algorithm), true));
        }

        // Who has it open
        VBox holders = rows();
        Button holdersLook = KuboCard.smallQuiet(t("look"), () -> { });
        holdersLook.setOnAction(event -> holders(card, view, entry, holdersLook, holders, again));
        holders.getChildren().add(holdersLook);
        card.section(t("in use"), holders);

        // Where it comes from
        VBox origin = rows();
        Button originLook = KuboCard.smallQuiet(t("look"), () -> { });
        originLook.setOnAction(event -> origin(view, entry, originLook, origin));
        origin.getChildren().add(originLook);
        card.section(t("origin"), origin);
        return measure;
    }

    /** You, its owner, the services found, anyone, root: each placed where the path leaves it. */
    private static List<AccessNest.Walker> walkers(FileFacts facts, Stat shown) {
        List<AccessNest.Walker> walkers = new ArrayList<>();
        Optional<Someone> you = facts.you();
        you.ifPresent(me -> walkers.add(new AccessNest.Walker(Reach.walk(who(me, t("you")), facts.walk()),
                KuboCard.CYAN)));
        for (Someone other : facts.others().stream().limit(5).toList()) {
            boolean owner = other.name().equals(shown.owner());
            walkers.add(new AccessNest.Walker(Reach.walk(who(other, other.name()), facts.walk()),
                    owner ? KuboCard.VIOLET : KuboCard.LIGHT));
        }
        walkers.add(new AccessNest.Walker(Reach.walk(new Reach.Who(t("anyone"), -1, Set.of(), false),
                facts.walk()), KuboCard.GREY));
        if (you.map(me -> me.uid() != 0).orElse(true)) {
            walkers.add(new AccessNest.Walker(Reach.walk(Reach.Who.superuser(), facts.walk()), KuboCard.AMBER));
        }
        return walkers;
    }

    private static Reach.Who who(Someone someone, String label) {
        return new Reach.Who(label, someone.uid(), Set.copyOf(someone.groups()), someone.uid() == 0);
    }

    private static void folderSize(FilesView view, String path, Button measure, VBox into) {
        measure.setDisable(true);
        measure.setText(t("sizing…"));
        view.run(() -> view.browser().folderSize(path), result -> {
            measure.setVisible(false);
            measure.setManaged(false);
            if (!result.ran()) {
                into.getChildren().setAll(Parts.fact(t("size"), t("no answer"), KuboCard.RED));
                return;
            }
            FolderSize sized = FolderSize.parse(path, result.output());
            if (sized.nowhere() || sized.late() || sized.bytes() < 0) {
                into.getChildren().setAll(Parts.fact(t("in all"), DetailsPanel.words(sized),
                        sized.nowhere() ? null : KuboCard.AMBER));
                return;
            }
            into.getChildren().setAll(Parts.fact(t("in all"), (sized.closed() > 0 ? t("over {0}",
                    Format.bytes(sized.bytes())) : Format.bytes(sized.bytes())) + (sized.onDisk() < 0 ? "" : "  ·  "
                    + t("{0} on disk", Format.bytes(sized.onDisk()))), null));
            if (sized.files() >= 0) {
                into.getChildren().add(Parts.fact(t("inside"), t("{0} files  ·  {1} folders",
                        Format.count(sized.files()), Format.count(sized.folders())), null));
            }
            if (sized.closed() > 0) {
                into.getChildren().add(Parts.fact(t("unread"), t("{0} entries, no rights", Format.count(
                        sized.closed())), KuboCard.AMBER));
            }
            if (sized.mounted() > 0) {
                into.getChildren().add(Parts.fact(t("not counted"), t("{0} mounted in it", Format.count(
                        sized.mounted())), null));
            }
            long most = sized.largest().stream().mapToLong(Map.Entry::getValue).max().orElse(1);
            for (Map.Entry<String, Long> largest : sized.largest()) {
                into.getChildren().add(Parts.fact(largest.getKey(), Format.bytes(largest.getValue()), null,
                        Parts.bar((double) largest.getValue() / Math.max(1, most), BranchStyle.FOLDER, 90)));
            }
            long kinds = sized.kinds().stream().mapToLong(FolderSize.Kind::bytes).max().orElse(1);
            for (FolderSize.Kind kind : sized.kinds()) {
                into.getChildren().add(Parts.fact(kind.ending().equals("-") ? t("no ending") : "." + kind.ending(),
                        Format.bytes(kind.bytes()) + "  ·  " + t("{0} files", Format.count(kind.count())), null,
                        Parts.bar((double) kind.bytes() / Math.max(1, kinds), BranchStyle.CODE, 90)));
            }
        });
    }

    private static void holders(ActionCard card, FilesView view, RemoteEntry entry, Button look, VBox into,
                                Runnable again) {
        look.setDisable(true);
        look.setText(t("looking…"));
        view.run(() -> view.browser().holders(entry.path()), result -> {
            into.getChildren().clear();
            if (!result.ran()) {
                into.getChildren().add(Parts.fact(t("in use"), t("no answer"), KuboCard.RED));
                return;
            }
            Optional<List<FileFacts.Holder>> found = FileFacts.parseUsers(result.output());
            if (found.isEmpty()) {
                into.getChildren().add(Parts.fact(t("in use"), t("unknown"), KuboCard.AMBER,
                        install(card, view, "lsof", again, entry)));
                return;
            }
            if (found.get().isEmpty()) {
                into.getChildren().add(Parts.fact(t("in use"), view.elevated() ? t("by nobody")
                        : t("by none of yours, needs root for the others"), null));
                return;
            }
            for (FileFacts.Holder holder : found.get()) {
                into.getChildren().add(Parts.fact(String.valueOf(holder.pid()), holder.command() + "  ·  "
                        + holder.user(), KuboCard.LIGHT));
            }
        });
    }

    private static void origin(FilesView view, RemoteEntry entry, Button look, VBox into) {
        look.setDisable(true);
        look.setText(t("looking…"));
        view.run(() -> view.browser().origin(entry.path()), result -> {
            into.getChildren().clear();
            if (!result.ran()) {
                into.getChildren().add(Parts.fact(t("origin"), t("no answer"), KuboCard.RED));
                return;
            }
            FileFacts.Origin origin = FileFacts.parseOrigin(entry.path(), result.output());
            if (!origin.packageName().isEmpty()) {
                into.getChildren().add(Parts.fact(t("package"), origin.packageName() + "  ·  " + origin.manager(),
                        null));
                if (!origin.modified().isEmpty()) {
                    into.getChildren().add(Parts.fact(t("since installed"), t("changed  ·  {0}", origin.modified()),
                            KuboCard.AMBER));
                }
            }
            if (!origin.repository().isEmpty()) {
                into.getChildren().add(Parts.fact("git", origin.repository() + (origin.branch().isEmpty() ? ""
                        : "  ·  " + origin.branch()), null));
                String status = origin.status().strip();
                into.getChildren().add(Parts.fact(t("state"), status.isEmpty() ? t("as committed")
                        : status.equals("??") ? t("not tracked") : t("changed  ·  {0}", status),
                        status.isEmpty() ? null : KuboCard.AMBER));
                if (!origin.lastCommit().isEmpty()) {
                    String[] parts = origin.lastCommit().split("\\|", 4);
                    into.getChildren().add(Parts.fact(t("last commit"), parts.length == 4
                            ? parts[0] + "  ·  " + parts[2] + "  ·  " + parts[1] + "  ·  " + parts[3]
                            : origin.lastCommit(), null));
                }
            }
            for (String container : origin.containers()) {
                into.getChildren().add(Parts.fact("docker", container, KuboCard.CYAN));
            }
            if (origin.dockerDenied()) {
                into.getChildren().add(Parts.fact("docker", t("no rights to ask docker"), KuboCard.AMBER));
            }
            if (into.getChildren().isEmpty()) {
                into.getChildren().add(Parts.fact(t("origin"), t("no package, no repository, no container"), null));
            }
        });
    }

    private static void archive(ActionCard card, FilesView view, RemoteEntry entry, Button look, VBox into) {
        look.setDisable(true);
        look.setText(t("reading…"));
        view.withArchive(entry, index -> {
            into.getChildren().clear();
            archiveFacts(card, view, entry, index, into);
        }, listing -> {
            look.setVisible(false);
            look.setManaged(false);
            if (!listing.missing().isEmpty()) {
                into.getChildren().add(Parts.fact(t("listing"), t("needs {0}", listing.missing()), KuboCard.AMBER,
                        install(card, view, listing.missing(), () -> show(card, view, entry, null, false), entry)));
            } else {
                into.getChildren().add(Parts.fact(t("listing"), ActionCard.lower(listing.error()), KuboCard.RED));
            }
        });
    }

    private static void archiveFacts(ActionCard card, FilesView view, RemoteEntry entry, ArchiveIndex index,
                                     VBox into) {
        into.getChildren().add(Parts.fact(t("kind"), index.format().tag() + "  ·  " + engineName(
                index.listing().engine()), null));
        into.getChildren().add(Parts.fact(t("holds"), t("{0} files  ·  {1} folders  ·  {2} links",
                Format.count(index.files()), Format.count(index.folders()), Format.count(index.links())), null));
        String out = index.sizesKnown() ? Format.bytes(index.bytes()) : "?";
        String ratio = index.sizesKnown() && index.bytes() > 0 && entry.sizeBytes() > 0
                ? "  ·  " + t("{0} %", Math.round(100.0 * entry.sizeBytes() / index.bytes())) : "";
        into.getChildren().add(Parts.fact(t("extracted"), out + ratio, null));
        if (index.encrypted() > 0) {
            into.getChildren().add(Parts.fact(t("encrypted"), t("{0} entries", Format.count(index.encrypted())),
                    KuboCard.AMBER));
        }
        if (!index.refused().isEmpty()) {
            into.getChildren().add(Parts.fact(t("kept out"), t("{0} entries climb out or run through a link",
                    Format.count(index.refused().size())), KuboCard.RED));
        }
        if (index.listing().truncated()) {
            into.getChildren().add(Parts.fact(t("listing"), t("first {0} entries only",
                    Format.count(index.listing().members().size())), KuboCard.AMBER));
        }
        if (!index.listing().warning().isEmpty()) {
            into.getChildren().add(Parts.fact(t("listing"), ActionCard.lower(index.listing().warning()),
                    KuboCard.AMBER));
        }
        Button test = KuboCard.smallQuiet(t("test it"), () -> {
            view.closeCard();
            view.test(entry.path());
        });
        Button explore = KuboCard.smallQuiet(t("explore"), () -> {
            view.closeCard();
            view.openFolder(entry);
        });
        HBox actions = new HBox(10, explore, test);
        actions.setAlignment(Pos.CENTER_LEFT);
        into.getChildren().add(actions);
    }

    private static String engineName(String engine) {
        return switch (engine) {
            case "gnu" -> "GNU tar";
            case "busybox" -> "BusyBox tar";
            case "zipinfo" -> "unzip";
            case "python" -> "python3";
            case "single" -> t("one file");
            default -> engine;
        };
    }

    // An entry of an archive

    private static void member(ActionCard card, FilesView view, RemoteEntry entry) {
        Optional<Archives.Located> found = view.archives().locate(entry.path());
        RemoteEntry holder = view.archives().knownHolder(entry.path());
        if (found.isEmpty()) {
            card.say(KuboCard.Tone.PROBLEM, t("the archive is being read again"));
            return;
        }
        Archives.Located located = found.get();
        ArchiveMember member = located.member();
        ArchiveIndex index = located.index();
        card.pin(memberPicture(entry, holder, located));

        VBox where = rows();
        where.getChildren().add(Parts.fact(t("archive"), holder == null ? index.path() : holder.path(), null));
        where.getChildren().add(Parts.fact(t("inside"), member.path(), null));
        if (!ArchiveMember.clean(member.stored()).equals(member.path()) || member.stored().startsWith("/")) {
            where.getChildren().add(Parts.fact(t("stored as"), member.stored(), KuboCard.AMBER));
        }
        ArchiveIndex.Risk risk = index.risk(member);
        if (risk != ArchiveIndex.Risk.NONE) {
            where.getChildren().add(Parts.fact(t("kept out"), switch (risk) {
                case PARENT -> t("climbs out with ..");
                case THROUGH_LINK -> t("under a link of the archive");
                case LINK_OUT -> t("a link leading out of it");
                case ABSOLUTE -> t("an absolute path, written inside all the same");
                case NONE -> "";
            }, risk == ArchiveIndex.Risk.ABSOLUTE ? KuboCard.AMBER : KuboCard.RED));
        }
        card.section(t("where"), where);

        VBox size = rows();
        if (member.isDirectory()) {
            List<ArchiveMember> under = index.under(member.path());
            size.getChildren().add(Parts.fact(t("in all"), Format.bytes(index.bytesUnder(member.path())), null));
            size.getChildren().add(Parts.fact(t("inside"), t("{0} entries", Format.count(Math.max(0,
                    under.size() - 1))), null));
        } else {
            size.getChildren().add(Parts.fact(t("size"), member.sizeKnown() ? Format.bytes(member.size())
                    + (member.size() >= 1024 ? "  ·  " + Format.count(member.size()) + " B" : "") : "?", null));
            if (member.packed() >= 0) {
                String ratio = member.size() > 0 ? "  ·  " + t("{0} %", Math.round(100.0 * member.packed()
                        / member.size())) : "";
                size.getChildren().add(Parts.fact(t("packed"), Format.bytes(member.packed()) + ratio, null));
            }
        }
        if (member.encrypted()) {
            size.getChildren().add(Parts.fact(t("encrypted"), t("yes"), KuboCard.AMBER));
        }
        card.section(t("size"), size);

        VBox rights = rows();
        rights.getChildren().add(Parts.fact(t("modified"), member.modified().getEpochSecond() > 0
                ? when(member.modified()) : t("not kept"), null));
        if (!member.permissions().isEmpty()) {
            String octal = PermissionMode.parseSymbolic(member.permissions()).map(PermissionMode::octal).orElse("");
            rights.getChildren().add(Parts.fact(t("mode"), (octal.isEmpty() ? "" : octal + "  ·  ")
                    + member.permissions(), null));
        }
        if (!member.owner().isEmpty()) {
            rights.getChildren().add(Parts.fact(t("owner"), member.owner() + (member.group().isEmpty() ? ""
                    : "  ·  " + member.group()), null));
        }
        card.section(t("as stored"), rights);

        if (member.type() == RemoteEntry.Type.LINK || member.hardLink()) {
            VBox link = rows();
            link.getChildren().add(Parts.fact(member.hardLink() ? t("same as") : "→", member.linkTarget(), null));
            Optional<ArchiveMember> target = index.resolve(member);
            link.getChildren().add(Parts.fact(t("ends at"), target.map(ArchiveMember::path)
                    .orElse(t("out of the archive")), target.isEmpty() ? KuboCard.AMBER : null));
            card.section(t("link"), link);
        }

        ArchiveMember readable = FilesView.followed(located);
        if (readable != null && !readable.isDirectory()) {
            card.section(t("fingerprint"), fingerprints(algorithm -> () -> {
                Optional<String> sum = view.browser().fingerprintMember(located.source(), located.engine(), readable,
                        algorithm);
                return sum.map(value -> new CommandEntry(Instant.now(), algorithm, false, 0, value, "",
                        java.time.Duration.ZERO)).orElseGet(() -> new CommandEntry(Instant.now(), algorithm, false, 1,
                        "", "Could not read it whole", java.time.Duration.ZERO));
            }, false));
            Button read = card.primary(t("read"), () -> {
                view.closeCard();
                view.readMember(entry);
            });
            read.setDisable(com.kubo.model.media.MediaKind.of(entry.name()).isPresent());
        }
        if (holder != null) {
            card.secondary(t("extract to…"), () -> card.showUnpack(holder, member.path()));
        }
    }

    private static Node memberPicture(RemoteEntry entry, RemoteEntry holder, Archives.Located located) {
        ArchivePicture picture = ArchivePicture.unpack();
        ArchiveIndex index = located.index();
        List<RemoteEntry> shown = located.member().isDirectory()
                ? index.children(located.member().path()).stream().map(index::entry).toList() : List.of(entry);
        picture.set(shown, 0, holder == null ? index.path() : holder.name(), index.format().tag(),
                RemoteEntry.parentOf(entry.path()).orElse("/"), entry.name(), 0);
        return picture;
    }

    // Pieces

    /**
     * Three fingerprints on a click each, and a field to paste the one it should have: same or not, said at once.
     *
     * @param server true when the server's own sum programs read it; false for a file read out of an archive
     */
    private static VBox fingerprints(java.util.function.Function<String, Supplier<CommandEntry>> sum,
                                     boolean server) {
        VBox box = rows();
        KuboCard.Field compare = KuboCard.Field.text(null, t("paste a fingerprint to compare"), "");
        List<String> sums = new ArrayList<>();
        for (String algorithm : List.of("sha256", "sha1", "md5")) {
            Label value = KuboCard.mono("");
            value.setWrapText(true);
            value.setMinHeight(Region.USE_PREF_SIZE);
            HBox.setHgrow(value, Priority.ALWAYS);
            value.setMaxWidth(Double.MAX_VALUE);
            Button copy = KuboCard.smallQuiet(t("copy"), () -> { });
            copy.setVisible(false);
            copy.setManaged(false);
            Button go = KuboCard.smallQuiet(algorithm, () -> { });
            go.setMinWidth(64);
            go.setOnAction(event -> {
                go.setDisable(true);
                value.setText(t("reading…"));
                Supplier<CommandEntry> work = sum.apply(algorithm);
                java.util.concurrent.CompletableFuture.supplyAsync(work).whenComplete((result, error) ->
                        javafx.application.Platform.runLater(() -> {
                            go.setDisable(false);
                            String got = result == null ? "" : result.output().strip();
                            if (result == null || !result.success() || !got.matches("[0-9a-f]{32,64}")) {
                                value.setText(result == null ? t("no answer") : ActionCard.lower(
                                        FileCommands.problem(result).lines().findFirst().orElse(t("no answer"))));
                                Worn.style(value, "-fx-text-fill: #ff8095;");
                                return;
                            }
                            Worn.style(value, "");
                            value.setText(got);
                            sums.add(got);
                            copy.setVisible(true);
                            copy.setManaged(true);
                            copy.setOnAction(click -> {
                                ClipboardContent content = new ClipboardContent();
                                content.putString(got);
                                Clipboard.getSystemClipboard().setContent(content);
                            });
                            check(compare, sums);
                        }));
            });
            HBox row = new HBox(10, go, value, copy);
            row.setAlignment(Pos.CENTER_LEFT);
            box.getChildren().add(row);
        }
        compare.input().textProperty().addListener((observable, before, now) -> check(compare, sums));
        box.getChildren().add(compare);
        return box;
    }

    private static void check(KuboCard.Field compare, List<String> sums) {
        String wanted = compare.text().strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) {
            compare.say("", true);
            return;
        }
        if (sums.isEmpty()) {
            compare.say(t("read one first"), false);
            return;
        }
        boolean same = sums.stream().anyMatch(sum -> sum.equals(wanted));
        compare.say(same ? t("same") : t("differs"), same);
    }

    /** A button that offers a program the server lacks for one part, then shows the card again. */
    private static Button install(ActionCard card, FilesView view, String program, Runnable again,
                                  RemoteEntry entry) {
        return KuboCard.smallQuiet(t("install {0}", program), () -> InstallForm.show(card, view, program, again,
                () -> view.showProperties(entry)));
    }

    /** What lsattr's letters say that matters. */
    static String attributes(String flags) {
        List<String> said = new ArrayList<>();
        if (flags.indexOf('i') >= 0) {
            said.add(t("cannot be changed, even by root"));
        }
        if (flags.indexOf('a') >= 0) {
            said.add(t("can only grow"));
        }
        return String.join("  ·  ", said);
    }

    private static String when(Instant instant) {
        if (instant == null) {
            return t("not kept");
        }
        DateTimeFormatter format = com.kubo.i18n.Words.french() ? DATE.withLocale(Locale.FRANCE) : DATE;
        return format.format(instant) + "  ·  " + Parts.ago(instant);
    }

    private static VBox rows() {
        VBox rows = new VBox(6);
        rows.setFillWidth(true);
        return rows;
    }
}
