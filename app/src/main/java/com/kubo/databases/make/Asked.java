package com.kubo.databases.make;

import com.kubo.databases.make.Flavour.Extra;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * All that is asked of a new database.
 *
 * @param service  its name in the file
 * @param tag      its version
 * @param root     the password of the one who may do everything, where that is somebody else
 * @param reach    who comes in by a port of the server
 * @param port     which one, when somebody does
 * @param memory   how much it may take, in bytes, 0 for no limit
 * @param folder   the folder of the server it keeps its data in, empty for a volume
 * @param users    the services of the project that need it: they get its address
 */
public record Asked(Flavour flavour, Extra extra, String tag, String service, String base, String user, String password, String root, Reach reach,
        int port,
                    long memory, String folder, Map<Knob, String> knobs, List<String> users) {

    /** Who comes in: those of its project always do. */
    public enum Reach { PROJECT, SERVER, EVERYBODY }

    public Asked {
        Map<Knob, String> kept = new EnumMap<>(Knob.class);
        kept.putAll(knobs);
        knobs = java.util.Collections.unmodifiableMap(kept);
        users = List.copyOf(users);
    }

    /** One as it is proposed. @param name what it is for */
    public static Asked of(Flavour flavour, String service, String name, String password, String root, int port) {
        return new Asked(flavour, Extra.NONE, flavour.versions(Extra.NONE).get(0), service, flavour.named() ? name : "", flavour.named() ? name : "",
                password, root,
                Reach.SERVER, port, 0, "", Map.of(), List.of());
    }

    public Asked version(Extra extra, String tag) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked service(String service) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked base(String base) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked user(String user) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked password(String password) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked reach(Reach reach, int port) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked memory(long memory) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    public Asked folder(String folder) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }

    /** @param value null for what is usual */
    public Asked knob(Knob knob, String value) {
        Map<Knob, String> now = new EnumMap<>(Knob.class);
        now.putAll(knobs);
        if (value == null || value.isBlank()) {
            now.remove(knob);
        } else {
            now.put(knob, value);
        }
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, now, users);
    }

    public Asked users(List<String> users) {
        return new Asked(flavour, extra, tag, service, base, user, password, root, reach, port, memory, folder, knobs, users);
    }
}
