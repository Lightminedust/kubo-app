package com.kubo.ui.databases.redis;

import com.kubo.databases.Flaw;
import com.kubo.databases.Held;
import com.kubo.databases.redis.Family;
import com.kubo.databases.redis.RedisTalk.Client;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Only for the previews: a Redis that is open. */
public final class RedisSample {

    private RedisSample() {
    }

    static Room room(Held held, List<Family> families, Instant now) {
        long read = families.stream().mapToLong(one -> one.keys().size()).sum();
        List<Flaw> flaws = new ArrayList<>(Flaw.of(held, port -> false));
        flaws.addAll(Flaw.of(held.store(), families));
        return new Room(held, 0, families, "*", read, held.redis().keys(), held.redis().keys() <= read, flaws, now);
    }

    static List<Client> clients() {
        List<Client> all = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            all.add(new Client(i, "172.20.0.9:5" + (1000 + i), "", "get", i, 90_000, 0, 0));
        }
        for (int i = 0; i < 6; i++) {
            all.add(new Client(20 + i, "172.20.0.11:5" + (1100 + i), "worker", "blpop", 2, 90_000, 0, 0));
        }
        all.add(new Client(40, "127.0.0.1:41000", "", "monitor", 86_000, 90_000, 0, 0));
        return all;
    }

    /** The memory of one, with what is beside it. */
    public static javafx.scene.Node[] stick(Held held, List<Family> families, Instant now) {
        StickMap map = new StickMap();
        StickNow side = new StickNow();
        Room room = room(held, families, now);
        map.show(room);
        side.ratesForPreview(rates -> {
            for (int i = 0; i < 44; i++) {
                rates.add(Math.round(300 + 160 * Math.sin(i / 5.0) + i * 3));
            }
        });
        side.show(room, clients());
        return new javafx.scene.Node[]{map, side};
    }
}
