package com.kubo.wiring;

import com.kubo.docker.ComposeEdit;
import com.kubo.docker.ComposePen;
import com.kubo.docker.Jobs;
import com.kubo.docker.Remake;
import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Writes what was drawn in the Compose files of a stack: what is done to a container alone is lost the day it is made again from its
 * file.
 */
final class FileWork {

    private final String stack;
    private final List<Jobs.Text> files;
    private final Map<String, ComposePen> pens = new LinkedHashMap<>();

    private FileWork(String stack, List<Jobs.Text> files) throws ComposeEdit.Refused {
        this.stack = stack;
        this.files = files;
        for (Jobs.Text file : files) {
            pens.put(file.path(), ComposePen.of(file.content()));
        }
    }

    /**
     * @param owned the new networks this stack makes itself, by their names; the others are there before it
     * @return the files that are not the same any more
     */
    static List<Jobs.Text> written(String stack, List<Jobs.Text> files, List<Shift> shifts, List<String> owned) throws ComposeEdit.Refused {
        FileWork work = new FileWork(stack, files);
        for (Shift shift : shifts) {
            switch (shift) {
                case Shift.Turned its when its.net().stack().equals(stack) -> work.turn(its.net());
                case Shift.Plugged its when its.node().stack().equals(stack) -> work.plug(its.node(), its.net(), owned.contains(its.net().name()));
                case Shift.Unplugged its when its.node().stack().equals(stack) -> work.unplug(its.node(), its.net());
                default -> { }
            }
        }
        for (Shift shift : shifts) {
            if (shift instanceof Shift.Dropped its) {
                work.drop(its.net());
            }
        }
        List<Jobs.Text> now = new ArrayList<>();
        work.pens.forEach((path, pen) -> now.add(new Jobs.Text(path, pen.text())));
        Map<String, String> texts = new LinkedHashMap<>();
        now.forEach(one -> texts.put(one.path(), one.content()));
        for (Shift shift : shifts) {
            if (shift instanceof Shift.Opened its && its.node().stack().equals(stack) && its.node().container()) {
                List<Jobs.Text> all = new ArrayList<>();
                texts.forEach((path, text) -> all.add(new Jobs.Text(path, text)));
                Remake.written(all, List.of(its.node().called()), wishes(its.was(), its.now())).forEach(one -> texts.put(one.path(), one.content()));
            }
        }
        List<Jobs.Text> changed = new ArrayList<>();
        for (Jobs.Text file : files) {
            if (!texts.get(file.path()).equals(file.content())) {
                changed.add(new Jobs.Text(file.path(), texts.get(file.path())));
            }
        }
        return changed;
    }

    /** What is asked of a container whose port leads elsewhere, or is for others. */
    static List<Remake.Wish> wishes(Door was, Door now) {
        String address = switch (now.who()) {
            case SERVER -> "127.0.0.1";
            case AT -> now.from().get(0);
            default -> "";
        };
        List<Remake.Wish> all = new ArrayList<>();
        if (was.published() && was.outside() == now.outside()) {
            all.add(new Remake.Reach(address, now.outside(), now.port(), now.protocol()));
            return all;
        }
        if (was.published()) {
            all.add(new Remake.Close(was.outside(), was.protocol()));
        }
        if (now.published()) {
            all.add(new Remake.Open(address, now.outside(), now.port(), now.protocol()));
        }
        return all;
    }

    private void turn(Net net) throws ComposeEdit.Refused {
        ComposePen its = null;
        for (ComposePen pen : pens.values()) {
            its = its == null || pen.yaml().has("networks", net.key()) ? pen : its;
        }
        if (its != null) {
            its.network(net.key(), net.closed(), false);
        }
    }

    /** What the files of the stack call a network: its key when they make it, the one that names it otherwise. */
    private String key(Net net) {
        if (net.stack().equals(stack) && !net.key().isEmpty()) {
            return net.key();
        }
        for (ComposePen pen : pens.values()) {
            for (String key : pen.yaml().keys("networks")) {
                if (net.name().equals(pen.yaml().value("networks", key, "name"))) {
                    return key;
                }
            }
        }
        return net.name();
    }

    /** The file that has the last word on the networks of a service, else the first one it is in. */
    private ComposePen home(String service) throws ComposeEdit.Refused {
        ComposePen first = null;
        ComposePen last = null;
        for (ComposePen pen : pens.values()) {
            if (pen.has(service)) {
                first = first == null ? pen : first;
                last = pen.has(service, "networks") ? pen : last;
            }
        }
        if (first == null) {
            throw new ComposeEdit.Refused(ComposeEdit.Why.NO_SERVICE, service);
        }
        return last == null ? first : last;
    }

    private void plug(Node node, Net net, boolean owned) throws ComposeEdit.Refused {
        String service = node.called();
        String key = key(net);
        ComposePen pen = home(service);
        boolean known = key.equals("default") || pens.values().stream().anyMatch(one -> one.yaml().has("networks", key));
        if (node.mode().equals("none") && pen.has(service, "network_mode")) {
            pen.drop(service, "network_mode");
            pen.put(service, List.of(key), "networks");
        } else {
            pen.plug(service, key, true);
        }
        if (!known) {
            pen.network(key, net.closed(), !owned);
            if (owned) {
                pen.yaml().put(net.name(), "networks", key, "name");
            }
        }
    }

    private void unplug(Node node, Net net) throws ComposeEdit.Refused {
        String service = node.called();
        ComposePen pen = home(service);
        if (node.nets().isEmpty()) {
            if (pen.has(service, "networks")) {
                pen.drop(service, "networks");
            }
            pen.put(service, "none", "network_mode");
        } else {
            pen.plug(service, key(net), false);
        }
    }

    private void drop(Net net) throws ComposeEdit.Refused {
        String key = key(net);
        if (key.equals("default")) {
            return;
        }
        for (ComposePen pen : pens.values()) {
            if (pen.yaml().has("networks", key)) {
                pen.dropNetwork(key);
            }
        }
    }
}
