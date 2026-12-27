package com.kubo.model.docker;

import com.kubo.model.network.Way;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Everything known of the containers of a server at one moment.
 *
 * @param busy  how many cores the whole server keeps busy, negative when that is not known yet
 * @param disk  what Docker keeps on the disk, {@link DockerDisk#EMPTY} until it is measured
 * @param ways  the names people type that lead to a container
 * @param asleep the stacks with a file here and no container
 */
public record Yard(List<Box> boxes, Pulse.Machine machine, double busy, BoxTalks talks, Around around, DockerDisk disk, List<Way> ways,
                   List<Stack> asleep, Instant at) {

    public static final Yard EMPTY = new Yard(List.of(), Pulse.Machine.UNKNOWN, -1, BoxTalks.NONE, Around.NONE, DockerDisk.EMPTY, List.of(),
            List.of(), Instant.EPOCH);

    public Yard {
        boxes = List.copyOf(boxes);
        ways = List.copyOf(ways);
        List<Box> there = boxes;
        // One that was just started is no longer waiting, even before the disk is read again.
        asleep = asleep.stream().filter(stack -> there.stream().noneMatch(box -> box.stack().equals(stack.name()))).toList();
    }

    public Box box(String id) {
        return boxes.stream().filter(box -> box.id().equals(id)).findFirst().orElse(null);
    }

    public Box named(String name) {
        return boxes.stream().filter(box -> box.name().equals(name)).findFirst().orElse(null);
    }

    /** Those of one stack; of an empty name, those started by hand. */
    public List<Box> of(String stack) {
        return boxes.stream().filter(box -> box.stack().equals(stack)).toList();
    }

    /** The stacks by their name, with their containers; those started by hand are under the empty one, the last. */
    public Map<String, List<Box>> stacks() {
        Map<String, List<Box>> stacks = new LinkedHashMap<>();
        boxes.stream().filter(box -> !box.stack().isEmpty()).sorted((a, b) -> a.stack().compareToIgnoreCase(b.stack()))
                .forEach(box -> stacks.computeIfAbsent(box.stack(), any -> new ArrayList<>()).add(box));
        List<Box> alone = of("");
        if (!alone.isEmpty()) {
            stacks.put("", alone);
        }
        return stacks;
    }

    public List<Way> ways(String container) {
        return ways.stream().filter(way -> way.container().equals(container)).toList();
    }

    /** How big a volume is, negative when that was not measured. */
    public long size(String volume) {
        return disk.volumes().stream().filter(one -> one.name().equals(volume)).mapToLong(DockerDisk.Volume::size).findFirst().orElse(-1);
    }

    /** Whether nobody but Docker stops this port from being reached: it goes around the firewall, which does not let it in. */
    public boolean aroundTheWall(PortMapping port) {
        return port.exposure() == com.kubo.model.server.ListeningPort.Exposure.PUBLIC && around.walled() && !around.guarded()
                && !around.lets(port.hostPort());
    }

    public long memoryOfBoxes() {
        return boxes.stream().mapToLong(Box::memory).sum();
    }
}
