package com.kubo.ui.databases.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.kubo.databases.Calls.Caller;
import com.kubo.databases.Calls.Who;
import com.kubo.databases.Elsewhere;
import com.kubo.databases.Held;
import com.kubo.databases.redis.Key;
import com.kubo.databases.redis.RedisTalk.Client;
import com.kubo.databases.redis.Value;
import com.kubo.ui.FineSigns;
import com.kubo.ui.databases.DataWords;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class RedisPageTest {

    @Test
    void whoIsConnectedToOneTheServerKnowsNothingOf() {
        Held far = Held.of(Elsewhere.of("redis://cache.example.net", null).store());
        List<Client> clients = List.of(client("192.0.2.7:5001"), client("192.0.2.7:5002"), client("[2001:db8::1]:5003"));
        assertEquals(List.of("192.0.2.7 2", "[2001:db8::1] 1"), RedisPage.called(far, clients).callers().stream()
                .map(one -> one.name() + " " + one.count())
                .toList());
        Held known = far.callers(List.of(new Caller(Who.CONTAINER, "shop-api-1", "api", "shop", "", 1)));
        assertEquals("api", RedisPage.called(known, clients).callers().get(0).called());
    }

    private static Client client(String address) {
        return new Client(1, address, "", "get", 0, 0, 0, 0);
    }

    @Test
    void whatIsTypedForANewKey() {
        Value.Ranks ranks = (Value.Ranks) KeySheet.read(Key.Kind.RANKED, "12 nell\n3.5 alex\n");
        assertEquals(3.5, ranks.all().get(1).score());
        assertEquals("nell", new String(ranks.all().get(0).member(), StandardCharsets.UTF_8));
        assertEquals(2, ((Value.Items) KeySheet.read(Key.Kind.LIST, "one\n\ntwo")).all().size());
        assertThrows(IllegalArgumentException.class, () -> KeySheet.read(Key.Kind.RANKED, "nell"));
        assertThrows(IllegalArgumentException.class, () -> KeySheet.read(Key.Kind.SET, " \n"));
    }

    @Test
    void whatIsReadFurtherGoesAfterWhatWas() {
        Value one = KeySheet.read(Key.Kind.LIST, "a\nb");
        Value more = new Value.Items(List.of("c".getBytes(StandardCharsets.UTF_8)), 2, 3);
        assertEquals(3, RedisPage.size(RedisPage.joined(one, more)));
    }

    @Test
    void aHostsNameLosesItsDomainBeforeItsEnd() {
        assertEquals("cache.example.net", DataWords.name("cache.example.net", FineSigns.LINE, 400));
        assertEquals("orders", DataWords.name("orders.abc123.eu-west-1.cache.amazonaws.com", FineSigns.LINE, 120));
        assertEquals("203.0.113.44", DataWords.name("203.0.113.44", FineSigns.LINE, 10));
    }
}
