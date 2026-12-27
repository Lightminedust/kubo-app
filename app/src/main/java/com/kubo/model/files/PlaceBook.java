package com.kubo.model.files;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.TreeMap;

/** What the folders of a server are for, looked up by path: what uses one itself, what is somewhere under it. */
public final class PlaceBook {

    public static final PlaceBook EMPTY = new PlaceBook(List.of());

    /** By path, in the order of paths, so what is under a folder follows it. */
    private final TreeMap<String, List<Place>> byPath = new TreeMap<>();
    private final List<Place> all;

    public PlaceBook(List<Place> places) {
        List<Place> kept = new ArrayList<>();
        for (Place place : places) {
            List<Place> there = byPath.computeIfAbsent(place.path(), path -> new ArrayList<>());
            if (there.stream().noneMatch(place::same)) {
                there.add(place);
                kept.add(place);
            }
        }
        byPath.values().forEach(list -> list.sort(Comparator.comparing(Place::kind)));
        kept.sort(Comparator.comparing(Place::kind).thenComparing(Place::name).thenComparing(Place::path));
        all = List.copyOf(kept);
    }

    /** Everything known, by what uses it, then by name. */
    public List<Place> all() {
        return all;
    }

    /** What uses this very path. */
    public List<Place> at(String path) {
        return List.copyOf(byPath.getOrDefault(path, List.of()));
    }

    /**
     * What uses something under this path, each thing once however many of its folders are there; not what uses the
     * path itself, whose own files are under it as well.
     */
    public List<Place> under(String path) {
        String inside = path.endsWith("/") ? path : path + "/";
        List<Place> found = new ArrayList<>();
        for (var entry : byPath.tailMap(inside).entrySet()) {
            if (!entry.getKey().startsWith(inside)) {
                break;
            }
            for (Place place : entry.getValue()) {
                if (found.stream().noneMatch(place::same) && at(path).stream().noneMatch(place::same)) {
                    found.add(place);
                }
            }
        }
        found.sort(Comparator.comparing(Place::kind));
        return found;
    }

    /** What the nearest folder around a path is for, when it is for something. */
    public Optional<Place> around(String path) {
        for (Optional<String> up = RemoteEntry.parentOf(path); up.isPresent() && !up.get().equals("/");
                up = RemoteEntry.parentOf(up.get())) {
            List<Place> there = byPath.get(up.get());
            if (there != null) {
                return Optional.of(there.get(0));
            }
        }
        return Optional.empty();
    }
}
