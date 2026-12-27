package com.kubo.docker;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.kubo.files.ShellQuote;
import com.kubo.model.docker.Box;
import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Which versions there are of an image, against the one that is on the server. */
public final class Versions {

    /** What there is to say of one image. */
    public enum State {
        /** Nothing newer. */
        NEWEST,
        NEWER,
        /** Made on this server: nobody else has it. */
        MADE_HERE,
        /** Asked for by its digest: it is that one and no other. */
        PINNED,
        /** Only for those who have an account. */
        PRIVATE,
        BUSY, UNREACHABLE
    }

    /**
     * @param next    the newest that goes on from this one, or empty
     * @param leap    the newest that is a big step away, or empty
     * @param step    what that big step asks for
     * @param again   the same name is another image now: it was made again
     * @param made    when the newer one was made, null when it does not say or was not asked
     * @param version what the one made again says it is, or empty
     * @param size    how much there is to fetch of the one made again, 0 when it is not known
     */
    public record Found(String image, State state, String next, String leap, Tags.Step step, boolean again, Instant made, String version,
                        long size) {

        /** What it can be given without a second thought, or null. */
        public String to() {
            return !next.isEmpty() ? ImageName.with(image, next) : again ? image : null;
        }

        /** The short of what is newer: 16.4, or the version that hides behind "latest". */
        public String tag() {
            return !next.isEmpty() ? next : again ? version.isEmpty() ? Box.tag(image) : version : "";
        }
    }

    /**
     * An image as the server has it.
     *
     * @param digests what the places it came from call it, empty when it was made here
     * @param source  where its code is, or empty
     */
    public record Local(String id, List<String> digests, String os, String arch, List<String> layers, String source, String version) {
        public Local {
            digests = List.copyOf(digests);
            layers = List.copyOf(layers);
        }

        public static final Local UNKNOWN = new Local("", List.of(), "linux", "amd64", List.of(), "", "");
    }

    /** What there is to fetch of a version, for a server that has some of it already. */
    public record Load(long size, int layers, Instant made, String version) {
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private Versions() {
    }

    /** One line an image, by its id: only what can be compared. */
    public static String read(Collection<String> ids) {
        return "docker image inspect --format '{\"id\":{{json .Id}},\"digests\":{{json .RepoDigests}},\"os\":{{json .Os}},\"arch\":{{json .Architecture}},"
                + "\"layers\":{{json .RootFS.Layers}},\"labels\":{{json .Config.Labels}}}' "
                + String.join(" ", ids.stream().distinct().map(ShellQuote::quote).toList());
    }

    public static Map<String, Local> parse(String output) {
        Map<String, Local> all = new HashMap<>();
        for (String line : output.split("\n")) {
            if (!line.startsWith("{")) {
                continue;
            }
            try {
                JsonNode one = MAPPER.readTree(line);
                List<String> digests = new ArrayList<>();
                one.path("digests").forEach(digest -> digests.add(digest.asText()));
                List<String> layers = new ArrayList<>();
                one.path("layers").forEach(layer -> layers.add(layer.asText()));
                JsonNode labels = one.path("labels");
                all.put(one.path("id").asText(""), new Local(one.path("id").asText(""), digests, one.path("os").asText("linux"),
                        one.path("arch").asText("amd64"), layers, labels.path("org.opencontainers.image.source").asText(""),
                        labels.path("org.opencontainers.image.version").asText("")));
            } catch (com.fasterxml.jackson.core.JacksonException notOurs) {
                // A warning of Docker's.
            }
        }
        return all;
    }

    /** Asks the place an image comes from. Never throws: that it does not answer is an answer. */
    public static Found look(Registry registry, String image, Local local) {
        ImageName name = ImageName.of(image);
        if (name == null || name.tag().isEmpty()) {
            return found(image, State.PINNED);
        }
        if (local.digests().isEmpty()) {
            return found(image, State.MADE_HERE);
        }
        Tags.Step step = Tags.step(Box.program(image));
        try {
            List<String> tags = Tags.numbered(name.tag()) ? registry.tags(name) : List.of();
            String next = Tags.next(name.tag(), tags);
            String leap = Tags.leap(name.tag(), tags, step);
            boolean again = false;
            Registry.Remote remote = null;
            if (next == null) {
                String digest = registry.digest(name);
                again = !digest.isEmpty() && local.digests().stream().noneMatch(one -> one.endsWith("@" + digest));
                if (again) {
                    remote = registry.look(name, local.os(), local.arch());
                }
            }
            return new Found(image, next != null || again ? State.NEWER : State.NEWEST, next == null ? "" : next, leap == null ? "" : leap, step,
                    again, remote == null ? null : remote.made(), remote == null ? "" : remote.version(),
                    remote == null ? 0 : load(remote, local).size());
        } catch (Registry.Refused refused) {
            boolean ours = name.registry().equals(ImageName.HUB) && name.repository().startsWith("library/");
            return found(image, switch (refused.why()) {
                // What Docker itself keeps there is open to everybody: a name it does not know is one given here.
                case PRIVATE, ABSENT -> ours ? State.MADE_HERE : State.PRIVATE;
                case BUSY -> State.BUSY;
                case UNREACHABLE -> State.UNREACHABLE;
            });
        } catch (IOException | IllegalArgumentException failed) {
            return found(image, State.UNREACHABLE);
        }
    }

    private static Found found(String image, State state) {
        return new Found(image, state, "", "", Tags.Step.FREE, false, null, "", 0);
    }

    /** What there is to fetch, without the layers the server has. */
    public static Load load(Registry.Remote remote, Local local) {
        long size = 0;
        int layers = 0;
        for (Registry.Layer layer : remote.layers()) {
            if (layer.diff().isEmpty() || !local.layers().contains(layer.diff())) {
                size += layer.size();
                layers++;
            }
        }
        return new Load(size, layers, remote.made(), remote.version());
    }

    /** Where what changed is told, for the places that keep the code of their images; empty when nothing says it. */
    public static String notes(String source) {
        String place = source.strip().replaceFirst("\\.git$", "").replaceFirst("/+$", "");
        return place.matches("https://(github|gitlab|codeberg)\\.(com|org)/[A-Za-z0-9._/-]+") ? place + (place.contains("gitlab")
                ? "/-/releases" : "/releases") : place.startsWith("https://") ? place : "";
    }
}
