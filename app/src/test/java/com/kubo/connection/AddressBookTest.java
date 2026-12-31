package com.kubo.connection;

import com.kubo.connection.AddressBook.Known;
import com.kubo.connection.AddressBook.Offer;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What an address goes on with while it is typed. */
class AddressBookTest {

    private static final List<Known> KNOWN = List.of(
            new Known("1", "shop-front", "deploy", "203.0.113.10", 2222),
            new Known("2", "shop-db", "admin", "10.0.0.12", 22),
            new Known("3", "", "deploy", "203.0.113.40", 22),
            new Known("4", "nas", "alex", "2001:db8::7", 22),
            new Known("found:192.168.1.42", "raspberrypi", "", "192.168.1.42", 22));

    private static List<String> offers(String typed) {
        return AddressBook.offers(typed, typed.length(), KNOWN).stream().map(Offer::address).toList();
    }

    @Test
    void anAddressIsFinished() {
        assertEquals(List.of("deploy@203.0.113.10:2222", "deploy@203.0.113.40"), offers("deploy@203"));
        assertEquals(List.of("deploy@203.0.113.40"), offers("deploy@203.0.113.4"));
        assertEquals("0.0.113.10:2222".substring(2), AddressBook.rest("deploy@203.", AddressBook.offers("deploy@203.", 11, KNOWN).get(0)));
        assertEquals(List.of("deploy@203.0.113.40:22"), offers("deploy@203.0.113.40:"), "the usual port is said once it is typed");
        assertEquals(List.of("alex@[2001:db8::7]"), offers("alex@[2001"));
    }

    @Test
    void anAccountAloneIsEnough() {
        assertEquals(List.of("deploy@203.0.113.10:2222", "deploy@203.0.113.40"), offers("de"));
        assertEquals("1", AddressBook.offers("DEPLOY", 6, KNOWN).get(0).id());
    }

    @Test
    void aNameFindsItsServer() {
        assertEquals(List.of("deploy@203.0.113.10:2222", "admin@10.0.0.12"), offers("shop"));
        assertEquals(List.of("admin@10.0.0.12"), offers("db"), "part of a name is enough");
        assertEquals(List.of("192.168.1.42"), offers("rasp"));
        assertEquals(List.of("deploy@203.0.113.40"), offers("113.40"), "so is the end of an address");
    }

    @Test
    void anotherAccountIsNotTheOneThatIsKept() {
        List<Offer> its = AddressBook.offers("lea@10", 6, KNOWN);
        assertEquals(List.of(new Offer("", "lea@10.0.0.12", "shop-db")), its, "its password is not used for somebody else");
        assertEquals("deploy@203.0.113.10:2222", offers("deploy@").get(0), "its own servers come first");
        assertTrue(offers("deploy@").contains("deploy@192.168.1.42"));
    }

    @Test
    void beforeTheSignItIsTheAccountThatIsLookedFor() {
        assertEquals(List.of("alex@192.168.1.42"), AddressBook.offers("a@192.168.1.42", 1, KNOWN).stream().map(Offer::address)
                .filter(one -> one.startsWith("al")).toList());
        assertEquals(List.of(new Offer("2", "admin@10.0.0.12", "shop-db")), AddressBook.offers("ad@10.0.0.12", 2, KNOWN));
    }

    @Test
    void aWholeAddressIsNeverTakenForTheBeginningOfAnother() {
        assertTrue(AddressBook.whole("deploy@203.0.113.1") && AddressBook.ended("deploy@203.0.113.1"));
        assertTrue(AddressBook.whole("deploy@shop") && !AddressBook.ended("deploy@shop"));
        for (String cut : List.of("deploy", "deploy@", "deploy@203.0", "@10.0.0.12", "")) {
            assertFalse(AddressBook.whole(cut), cut);
        }
        assertEquals(List.of(), offers("ssh deploy@203"), "a command is read otherwise");
        assertEquals(List.of(), offers("nobody@example.org"));
    }
}
