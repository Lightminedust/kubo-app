package com.kubo.ui.wiring;

import static com.kubo.i18n.Words.t;

import com.kubo.model.wiring.Door;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.ui.drawn.WorkFrame;
import com.kubo.ui.wiring.WiringMap.Dock;
import com.kubo.ui.wiring.WiringMap.Grip;
import com.kubo.ui.wiring.WiringMap.Place;
import com.kubo.ui.wiring.WiringPick.OfCall;
import com.kubo.ui.wiring.WiringPick.OfNet;
import com.kubo.ui.wiring.WiringPick.OfNode;
import com.kubo.ui.wiring.WiringSide.Part;
import com.kubo.wiring.Draft;
import com.kubo.wiring.Fallout;
import com.kubo.wiring.Refusal;
import com.kubo.wiring.Shift;
import java.util.List;
import java.util.function.Consumer;

/**
 * Where the networks of a server are drawn again: the drawing, and beside it what is looked at. Nothing of it reaches the server from
 * here; what the server would become is shown first.
 */
final class WiringWork extends WorkFrame implements WiringDesk, WiringMap.Hands {

    private final Draft draft;
    private final WiringMap map = new WiringMap();
    private final WiringSide side = new WiringSide(this);
    private final Runnable out;
    private final Runnable root;
    private WiringPick pick;

    /**
     * @param preview what is done with the drawing
     * @param out     leads back to where one came from, null for nowhere
     * @param root    asks for root, for what only root may read
     */
    WiringWork(Draft draft, Consumer<WiringWork> preview, Runnable out, Runnable root) {
        this.draft = draft;
        this.out = out;
        this.root = root;
        map.setHands(this);
        fill(List.of(map), side, this::undo, () -> preview.accept(this));
        tell(null);
        title(t("networks"));
        map.show(draft.was(), draft.now());
        side.show(null, null);
        foot();
    }

    @Override
    public Draft draft() {
        return draft;
    }

    @Override
    protected boolean away() {
        return pick != null || out != null;
    }

    @Override
    protected void retreat() {
        if (pick != null) {
            pick(null);
        } else {
            out.run();
        }
    }

    // What is looked at

    @Override
    public void pick(WiringPick pick) {
        pick(pick, null);
    }

    @Override
    public void pick(WiringPick pick, Part part) {
        this.pick = there(pick);
        map.pick(this.pick);
        side.show(this.pick, part);
        title(switch (this.pick) {
            case null -> t("networks");
            case OfNet its -> its.net();
            case OfNode its -> its.node();
            case OfCall its -> its.from() + " → " + its.to();
        });
    }

    /** Null once it is gone. */
    private WiringPick there(WiringPick pick) {
        Wiring now = draft.now();
        return switch (pick) {
            case null -> null;
            case OfNet its -> now.net(its.net()) == null ? null : its;
            case OfNode its -> now.node(its.node()) == null ? null : its;
            case OfCall its -> now.calls().stream().noneMatch(its::is) ? null : its;
        };
    }

    // What is changed

    @Override
    public boolean change(Act act) {
        try {
            act.on(draft);
        } catch (Refusal refusal) {
            tell(WiringWords.said(refusal));
            return false;
        }
        tell(null);
        changed();
        return true;
    }

    private void changed() {
        map.show(draft.was(), draft.now());
        WiringPick its = there(pick);
        if (its != pick) {
            pick(its);
        } else if (side.isDisable()) {
            side.setDisable(false);
        } else {
            side.refresh();
        }
        foot();
    }

    private void undo() {
        draft.undo();
        tell(null);
        WiringPick its = there(pick);
        map.show(draft.was(), draft.now());
        pick(its);
        foot();
    }

    private void foot() {
        int many = Shift.between(draft.was(), draft.now()).size();
        // How many there are is one of the lines above.
        foot(-1, many > 0, draft.undoes(), false, t("see the new map"));
        over(this::again, many > 1);
    }

    /** Back to what the server has; one step back finds what was drawn again. */
    private void again() {
        draft.again();
        tell(null);
        map.show(draft.was(), draft.now());
        pick(null);
        foot();
    }

    @Override
    public void make(boolean closed) {
        String name = Draft.free(draft.now(), closed ? "private" : "public");
        if (change(its -> its.make(name, closed))) {
            pick(new OfNet(name), Part.NAME);
        }
    }

    @Override
    public void again(WiringItem item) {
        change(its -> its.plug(item.node.name(), item.net.name()));
    }

    @Override
    public void again(Net net) {
        change(its -> its.back(net.name()));
    }

    @Override
    public void root() {
        root.run();
    }

    // What is taken from one place to another

    @Override
    public void drop(Grip grip, Place place) {
        switch (place) {
            case Place.OnItem its -> onItem(grip, its);
            case Place.OnZone its -> onZone(grip, its.zone().net);
            case Place.OnDock its -> onDock(grip, its.dock());
        }
    }

    private Door door(Node node, WiringItem.Chip chip) {
        Node its = draft.now().node(node.name());
        if (chip != null) {
            return its.doors().stream().filter(door -> door.port() == chip.door.port() && door.outside() == chip.door.outside()
                    && door.protocol().equals(chip.door.protocol())).findFirst().orElse(chip.door);
        }
        // The one somebody calls already, or the first that answers.
        return its.doors().stream().filter(door -> draft.now().calls().stream().anyMatch(call -> call.to().equals(its.name())
                && call.port() == door.port())).findFirst().or(() -> its.doors().stream().filter(door -> door.ear() == Door.Ear.ANY).findFirst())
                .orElse(its.doors().isEmpty() ? null : its.doors().get(0));
    }

    private void onItem(Grip grip, Place.OnItem its) {
        Node to = its.item().node;
        if (grip.item() == null) {
            internet(to, door(to, its.chip()));
            return;
        }
        Node from = grip.item().node;
        Door door = door(to, its.chip());
        boolean turned = its.chip() == null && grip.chip() != null || door == null;
        if (turned && door(from, grip.chip()) != null) {
            // A port that is given to somebody who has none, or by its name: that one calls it.
            tie(to.name(), from.name(), door(from, grip.chip()));
        } else if (door != null) {
            tie(from.name(), to.name(), door);
        } else {
            tell(t("neither of them answers on a port"));
        }
    }

    private void tie(String from, String to, Door door) {
        if (change(its -> its.link(from, to, door.port(), door.protocol(), null))) {
            pick(new OfCall(from, to, door.port()));
        }
    }

    private void onZone(Grip grip, Net net) {
        if (grip.item() == null || net == null) {
            return;
        }
        Node node = grip.item().node;
        if (node.container()) {
            if (change(its -> its.plug(node.name(), net.name()))) {
                pick(OfNode.of(node.name()), Part.ON);
            }
            return;
        }
        Door door = door(node, grip.chip());
        if (door != null && change(its -> its.let(node.name(), door, net.name(), true))) {
            pick(OfNode.of(node.name(), door), Part.LET);
        }
    }

    private void onDock(Grip grip, Dock dock) {
        if (grip.item() == null) {
            return;
        }
        Node node = grip.item().node;
        if (dock == Dock.INTERNET) {
            internet(node, door(node, grip.chip()));
        } else if (dock == Dock.OFF) {
            if (change(its -> its.unplug(node.name(), grip.item().net.name()))) {
                pick(OfNode.of(node.name()), Part.ON);
            }
        } else {
            String name = Draft.free(draft.now(), node.called() + (dock == Dock.CLOSED ? "-private" : "-public"));
            if (change(its -> its.gather(name, dock == Dock.CLOSED, List.of(node.name())))) {
                pick(new OfNet(name), Part.NAME);
            }
        }
    }

    private void internet(Node node, Door door) {
        if (door == null) {
            tell(t("{0} answers on no port", node.name()));
        } else if (change(its -> its.open(node.name(), door, Who.WORLD, List.of(), 0))) {
            pick(OfNode.of(node.name(), door), Part.DOORS);
        }
    }

    // Only for the previews

    WiringMap mapForPreview() {
        return map;
    }

    List<Fallout> falloutForPreview() {
        return Fallout.of(draft.was(), draft.now());
    }
}
