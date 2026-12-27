package com.kubo.databases.mongo;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.databases.mongo.MongoHints.About;
import com.kubo.databases.mongo.MongoHints.Mode;
import com.kubo.databases.mongo.MongoHints.Wrong;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class MongoReadingTest {

    @TempDir
    Path folder;

    private static Map<String, Object> one() {
        return Bson.doc("_id", new Bson.Id("65f1c0ffee65f1c0ffee65f1"), "name", "chair \u00e9", "price", 12.5, "stock", 7, "sold", 9_000_000_000L,
                "exact", Bson.Exact.of("19.90"), "on", true, "none", null, "made", Instant.parse("2026-12-26T10:20:30.123Z"), "tags",
                List.of("wood", "oak"), "size", Bson.doc("w", 40, "h", 90), "raw", new Bson.Bytes(0, new byte[] {1, 2, 3}), "like",
                new Bson.Pattern("^a", "i"), "stamp", new Bson.Stamp(7, 2), "least", Bson.Edge.LEAST);
    }

    /** What is written for the server and read back is the same, kind by kind. */
    @Test
    void theLanguageOfTheServer() throws IOException {
        byte[] raw = Bson.write(one());
        Map<String, Object> back = Bson.read(raw);
        assertEquals(List.copyOf(one().keySet()), List.copyOf(back.keySet()));
        assertArrayEquals(raw, Bson.write(back));
        assertInstanceOf(Integer.class, back.get("stock"));
        assertInstanceOf(Long.class, back.get("sold"));
        assertInstanceOf(Double.class, back.get("price"));
        assertEquals("oak", Bson.at(back, "size") == null ? "" : Bson.list(back.get("tags")).get(1));
        // The one of the documentation: {"hello": "world"}.
        assertArrayEquals(new byte[] {0x16, 0, 0, 0, 2, 'h', 'e', 'l', 'l', 'o', 0, 6, 0, 0, 0, 'w', 'o', 'r', 'l', 'd', 0, 0},
                Bson.write(Bson.doc("hello", "world")));
        assertThrows(IOException.class, () -> Bson.read(java.util.Arrays.copyOf(raw, raw.length - 5)));
    }

    @Test
    void figuresThatStayExact() {
        for (String one : List.of("0", "1", "-1", "19.90", "0.001", "123456789012345678901234567890.1234", "-0.00000000000000000001", "1E+30")) {
            assertEquals(0, new BigDecimal(one).compareTo(Bson.Exact.of(one).figure()), one);
        }
        // As the server writes one tenth.
        assertEquals(new Bson.Exact(0x303e000000000000L, 1), Bson.Exact.of("0.1"));
    }

    /** What is shown can be typed again, and says the same. */
    @Test
    void whatIsShownIsWhatIsTyped() {
        for (String text : List.of(MongoText.write(one()), MongoText.line(one()), MongoText.json(one()))) {
            Map<String, Object> back = MongoText.document(text);
            assertArrayEquals(Bson.write(one()), Bson.write(back), text);
        }
        assertEquals("{ total: { $gt: 100 } }", MongoText.line(Bson.doc("total", Bson.doc("$gt", 100))));
        assertEquals(Bson.doc("a-b", 1), MongoText.document("{'a-b': 1}"));
        assertEquals(new Bson.Pattern("^oak", "i"), MongoText.document("{ name: /^oak/i }").get("name"));
        assertEquals(Instant.parse("2026-01-02T00:00:00Z"), MongoText.document("{ at: ISODate(\"2026-01-02\") }").get("at"));
        assertEquals(new Bson.Id("65f1c0ffee65f1c0ffee65f1"), MongoText.document("{ \"_id\": { \"$oid\": \"65f1c0ffee65f1c0ffee65f1\" } }")
                .get("_id"));
        assertEquals(Bson.doc("a", 1, "b", List.of(1, 2)), MongoText.document("{ a: 1, // a note\n b: [1, 2,], }"));
        for (String wrong : List.of("{ a: }", "{ a 1 }", "{ a: 1", "{ a: 1 } x", "{ a: oak }")) {
            assertThrows(RuntimeException.class, () -> MongoText.document(wrong), wrong);
        }
    }

    private static Shape orders() {
        List<Map<String, Object>> all = new ArrayList<>();
        for (int i = 0; i < 20; i++) {
            Map<String, Object> one = Bson.doc("_id", new Bson.Id(String.format("%024x", i)), "total", 10 * i, "status", i % 3 == 0 ? "sent" : "paid",
                    "customer_id", new Bson.Id(String.format("%024x", 100 + i % 5)), "address", Bson.doc("city", i % 2 == 0 ? "Lyon" : "Lille"),
                    "at", Instant.parse("2026-12-01T00:00:00Z").plusSeconds(i * 86_400L), "lines", List.of(Bson.doc("sku", "a" + i, "count", 1)));
            if (i > 15) {
                one.put("coupon", "X" + i);
            }
            if (i == 19) {
                one.put("total", "190");
            }
            all.add(one);
        }
        return Shape.of(all);
    }

    @Test
    void whatTheDocumentsHaveInCommon() {
        Shape its = orders();
        assertEquals(20, its.read());
        assertEquals(1, its.at("status").share());
        assertEquals(0.2, its.at("coupon").share(), 0.001);
        assertTrue(its.at("status").few());
        assertEquals(2, its.at("total").kinds().size());
        assertEquals("Lyon", its.at("address.city").some().get(0));
        assertTrue(its.at("lines").list());
        assertTrue(its.at("lines.sku") != null);
        assertEquals(Shape.kind("190"), BoxFlaw.odd(its.at("total")));
        List<Shape.Question> asked = Shape.questions(Map.of("orders", its, "customers", Shape.of(List.of(Bson.doc("_id",
                new Bson.Id(String.format("%024x", 101)), "name", "nell")))));
        assertTrue(asked.stream().anyMatch(one -> one.box().equals("orders") && one.path().equals("customer_id") && one.to().equals("customers")),
                asked.toString());
        List<Shape.Link> links = Shape.links(asked, asked.stream().map(one -> one.to().equals("customers") ? one.names().size() : 0).toList());
        assertEquals(1, links.size());
        assertEquals("customers", links.get(0).to());
    }

    /** A question in plain words finds the fields it is about. */
    @Test
    void aQuestionInPlainWords() {
        Shape its = orders();
        assertEquals(Bson.doc(), MongoAsk.read("", its));
        assertEquals("{ total: { $gt: 100 } }", MongoText.line(MongoAsk.read("total > 100", its)));
        assertEquals(MongoText.line(MongoAsk.read("total >= 100 and address.city = Lyon", its)),
                MongoText.line(MongoAsk.read("total>=100 et address.city=Lyon", its)));
        assertTrue(MongoText.line(MongoAsk.read("address.city = Lyon", its)).contains("Lyon"));
        assertEquals(new Bson.Id(String.format("%024x", 7)), MongoAsk.read(String.format("%024x", 7), its).get("_id"));
        assertEquals(Bson.doc("status", "paid"), MongoAsk.read("{ status: 'paid' }", its));
        assertTrue(MongoText.line(MongoAsk.read("lyon", its)).contains("address.city"), MongoText.line(MongoAsk.read("lyon", its)));
        assertThrows(RuntimeException.class, () -> MongoAsk.read("colour = red", its));
        assertThrows(RuntimeException.class, () -> MongoAsk.read("{ status: ", its));
        assertEquals(List.of("status", "total"), MongoAsk.fields(Bson.doc("total", Bson.doc("$gt", 1), "status", "paid"), Bson.doc()));
    }

    @Test
    void theCommandsAsTheyAreTyped() {
        List<MongoShell.Call> all = MongoShell.read("db.orders.find({ status: 'paid' }).sort({ total: -1 }).limit(5);\n"
                + "// a note\ndb.getCollection('odd-name').countDocuments({})\ndb.orders.aggregate([\n  { $match: { total: { $gt: 1 } } }\n])\nshow collections");
        assertEquals(4, all.size());
        assertEquals("orders", all.get(0).box());
        assertEquals("odd-name", all.get(1).box());
        assertEquals("orders", all.get(2).box());
        assertEquals(all.get(2), MongoShell.at(all, all.get(2).from() + 25));
        for (String wrong : List.of("db.orders.find({ status: 'paid' }", "orders.find()", "db.orders.find({ a: })")) {
            assertThrows(RuntimeException.class, () -> MongoShell.read(wrong), wrong);
        }
    }

    @Test
    void faultsAreFoundWhileTyping() {
        About shell = new About(Mode.SHELL, "orders", List.of("orders", "customers"), box -> box.equals("orders") ? orders() : Shape.NONE);
        assertTrue(MongoHints.wrong(shell, "db.orders.find({ total: { $gt: 100 } })").isEmpty());
        List<Wrong> close = MongoHints.wrong(shell, "db.orders.find({ total: { $gtt: 100 } })");
        assertEquals(1, close.size(), close.toString());
        assertEquals("$gt", close.get(0).instead());
        List<Wrong> box = MongoHints.wrong(shell, "db.order.find({})");
        assertEquals("orders", box.get(0).instead());
        assertFalse(MongoHints.wrong(shell, "db.orders.find({ total: ").isEmpty());
        About stages = new About(Mode.STAGES, "orders", List.of("orders", "customers"), its -> orders());
        assertFalse(MongoHints.wrong(stages, "[ { $macth: { total: 1 } } ]").isEmpty());
        About filter = new About(Mode.FILTER, "orders", List.of("orders"), its -> orders());
        String text = "{ sta";
        assertTrue(MongoHints.ask(filter, text, text.length()).toString().contains("status"), String.valueOf(MongoHints.ask(filter, text, 5)));
    }

    private Path file(String name, String text) throws IOException {
        return Files.writeString(folder.resolve(name), text);
    }

    @Test
    void filesOfEveryKind() throws IOException {
        List<Map<String, Object>> all = List.of(one(), Bson.doc("_id", 2, "name", "table; \"big\"", "size", Bson.doc("w", 1)));
        for (MongoPaper.Kind kind : List.of(MongoPaper.Kind.JSON, MongoPaper.Kind.LINES, MongoPaper.Kind.BSON)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertEquals(2, MongoPaper.write(all, kind, out));
            Path file = Files.write(folder.resolve("some." + kind.end().replace(".", "")), out.toByteArray());
            List<Map<String, Object>> back = new ArrayList<>();
            try (MongoPaper.Documents its = MongoPaper.documents(file)) {
                its.forEachRemaining(back::add);
            }
            assertEquals(2, back.size(), kind.toString());
            assertArrayEquals(Bson.write(all.get(0)), Bson.write(back.get(0)), kind.toString());
        }
        ByteArrayOutputStream csv = new ByteArrayOutputStream();
        MongoPaper.write(all, MongoPaper.Kind.CSV, csv);
        String text = csv.toString(StandardCharsets.UTF_8);
        assertTrue(text.contains("size.w") && text.contains("\"table; \"\"big\"\"\""), text);
        MongoPaper.Sheet sheet = MongoPaper.look(file("people.csv",
                "name,age,since,address.city\nnell,30,2026-01-02T10:00:00Z,Lyon\n\"alex, b\",,2026-02-03,\n"));
        assertEquals(MongoPaper.Kind.CSV, sheet.kind());
        assertEquals("Lyon", Bson.at(sheet.first().get(0), "address", "city"));
        assertEquals(30, Bson.figure(sheet.first().get(0).get("age")));
        assertInstanceOf(Instant.class, sheet.first().get(0).get("since"));
        assertEquals("alex, b", sheet.first().get(1).get("name"));
        assertFalse(sheet.first().get(1).containsKey("age"));
        IOException cut = assertThrows(IOException.class, () -> {
            try (MongoPaper.Documents its = MongoPaper.documents(file("cut.json", "[{\"a\":1},{\"a\":"))) {
                its.forEachRemaining(document -> { });
            } catch (java.io.UncheckedIOException | IllegalStateException wrong) {
                throw new IOException(wrong.getMessage(), wrong);
            }
        });
        assertFalse(cut.getMessage().isBlank());
        assertNull(MongoPaper.documents(file("none.json", "[]")).hasNext() ? "one" : null);
    }

    /** A post code is a text, not a figure. */
    @Test
    void whatACellIs() {
        assertEquals("01230", MongoPaper.guessed("zip", "01230"));
        assertEquals(12, Bson.figure(MongoPaper.guessed("age", "12")));
        assertEquals(true, MongoPaper.guessed("on", "true"));
        assertEquals("+33 6 00 00 00 00", MongoPaper.guessed("phone", "+33 6 00 00 00 00"));
    }

    @Test
    void aRuleFromWhatIsThere() {
        Map<String, Object> rule = Bson.map(MongoRule.of(orders()).get("$jsonSchema"));
        assertTrue(Bson.list(rule.get("required")).contains("status"));
        assertFalse(Bson.list(rule.get("required")).contains("coupon"));
        assertTrue(MongoText.line(rule).contains("bsonType"));
        Map<String, Object> blank = MongoRule.blank(orders());
        assertTrue(blank.containsKey("status") && blank.containsKey("address"), blank.toString());
    }

    @Test
    void nothingIsReadPastTheEnd() {
        assertThrows(IOException.class, () -> Bson.read(new ByteArrayInputStream(new byte[] {5, 0, 0}).readAllBytes()));
        assertThrows(IOException.class, () -> Bson.read(new byte[] {(byte) 0xff, (byte) 0xff, (byte) 0xff, 0x7f, 0}));
    }
}
