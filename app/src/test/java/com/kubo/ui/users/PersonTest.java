package com.kubo.ui.users;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.model.users.KeyLimits;
import com.kubo.model.users.KeyLimits.Opens;
import com.kubo.model.users.Running;
import com.kubo.model.users.SshdSettings;
import com.kubo.model.users.UsersReport;
import com.kubo.ui.Face;
import com.kubo.ui.FineSigns;
import com.kubo.users.UserCommands;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** What the users screen tells of each account, on the server its pictures are made with. */
class PersonTest {

    private static final UsersReport ROOT = UsersPreview.report(true);
    private static final UsersReport SIMPLE = UsersPreview.report(false);

    private static Person person(UsersReport report, String name) {
        return Person.of(report, report.account(name));
    }

    private static Map<String, String> each(UsersReport report, Function<Person, String> what) {
        return PeopleMap.inOrder(report).stream().collect(Collectors.toMap(Person::name, what));
    }

    /** Hands that may do everything, and write down what they were asked. */
    private static PersonHands hands(List<String> asked) {
        return (PersonHands) Proxy.newProxyInstance(PersonTest.class.getClassLoader(), new Class<?>[]{PersonHands.class}, (proxy, method, given) -> {
            if (method.getReturnType() == boolean.class) {
                return true;
            }
            asked.add(method.getName());
            return null;
        });
    }

    private static PersonRows rows(UsersReport report, String name) {
        return new PersonRows(person(report, name), hands(new ArrayList<>()));
    }

    @Test
    void everybodyHasSettingsAndWhatMayNotBeDoneStaysInSight() {
        for (String name : List.of("root", "alex", "deploy", "sam", "lea", "postgres")) {
            assertTrue(rows(ROOT, name).sets(), name);
            assertEquals(List.of(name.equals("lea") ? "let in again" : "suspend", "delete"), rows(ROOT, name).verbs().stream().map(PersonRows.Verb
                    ::words).toList(), name);
        }
        Function<String, List<Boolean>> dim = name -> rows(ROOT, name).verbs().stream().map(verb -> verb.ink().equals(FineSigns.DEAD)).toList();
        assertEquals(List.of(true, true), dim.apply("root"));
        assertEquals(List.of(true, true), dim.apply("alex"));
        assertEquals(List.of(false, true), dim.apply("postgres"));
        assertEquals(List.of(false, false), dim.apply("deploy"));
        assertFalse(new PersonRows(person(ROOT, "deploy"), null).sets());
    }

    @Test
    void whatSomebodyComesInWithIsChangedByItsName() {
        List<String> asked = new ArrayList<>();
        new PersonRows(person(ROOT, "deploy"), hands(asked)).ins().forEach(in -> in.act().run());
        assertEquals(List.of("limit", "limit", "limit", "password"), asked);
        // The key of this session too: its window tells why it stays.
        assertTrue(rows(ROOT, "alex").ins().stream().allMatch(in -> in.act() != null));
        assertNull(new PersonRows(person(ROOT, "deploy"), null).ins().get(0).act());
        assertTrue(rows(SIMPLE, "sam").ins().stream().noneMatch(in -> in.name().equals("password") && in.act() != null));
    }

    @Test
    void theDoorSaysHowRootReallyComesIn() {
        Function<SshdSettings, String> said = PeopleMap::root;
        assertEquals("root: password too", said.apply(door("yes", true)));
        assertEquals("root: with a key", said.apply(door("yes", false)));
        assertEquals("root: with a key", said.apply(door("prohibit-password", true)));
        assertEquals("root: never", said.apply(door("no", true)));
    }

    private static SshdSettings door(String root, boolean passwords) {
        return new SshdSettings(true, "22", root, passwords, true, false, true, "");
    }

    @Test
    void rootWithoutAKeyIsSaidSo() {
        assertEquals("no key", person(UsersPreview.small(ROOT), "root").enters());
    }

    @Test
    void whatIsWrongComesFirstAndWhoMayNotComeInLast() {
        assertEquals(List.of("alex", "sam", "git", "root", "deploy", "nell", "backup-sync", "lea"),
                PeopleMap.inOrder(ROOT).stream().map(Person::name).toList());
    }

    @Test
    void programsNobodySignsInAsAreLeftOut() {
        List<String> names = PeopleMap.inOrder(ROOT).stream().map(Person::name).toList();
        for (String program : List.of("daemon", "www-data", "postgres", "redis", "nobody")) {
            assertFalse(names.contains(program), program);
            assertTrue(person(ROOT, program).quiet(), program);
        }
    }

    @Test
    void whatEachCanDo() {
        Map<String, String> can = each(ROOT, Person::can);
        assertEquals("everything", can.get("root"));
        assertEquals("everything, as root", can.get("alex"));
        assertEquals("2 commands as root", can.get("deploy"));
        assertEquals("files only", can.get("nell"));
        assertEquals("suspended", can.get("lea"));
        assertEquals("ended", can.get("backup-sync"));
    }

    @Test
    void whatIsNotReadIsNotGuessed() {
        assertEquals("to read as root", person(SIMPLE, "sam").can());
        assertEquals("to read as root", person(SIMPLE, "deploy").enters());
        // Its own keys an account reads itself.
        assertEquals("3 keys", person(SIMPLE, "alex").enters());
        assertEquals("needs root", new PersonRows(person(SIMPLE, "deploy"), null).ins().get(0).beside());
    }

    @Test
    void whoIsThereHasItsEyesOpen() {
        Map<String, String> looks = each(ROOT, one -> one.look().toString());
        assertEquals(Face.Look.AWAKE.toString(), looks.get("sam"));
        assertEquals(Face.Look.ASLEEP.toString(), looks.get("deploy"));
        assertEquals(Face.Look.OFF.toString(), looks.get("lea"));
    }

    @Test
    void aKeySaysWhatItIsHeldTo() {
        List<PersonRows.In> ins = new PersonRows(person(ROOT, "deploy"), null).ins();
        assertEquals(List.of("github-actions", "ci@runner-03", "lea@macbook", "password"), ins.stream().map(PersonRows.In::name).toList());
        assertEquals("", ins.get(0).said(), "what is held to nothing says nothing");
        assertTrue(ins.get(1).said().contains("one command only"), ins.get(1).said());
        assertTrue(ins.get(1).said().contains("140.82.112.4"), ins.get(1).said());
        assertEquals("not used", ins.get(1).beside());
        assertFalse(ins.get(3).live(), "no password works");
    }

    @Test
    void whatSomebodyGetsToIsNamed() {
        List<PersonRows.Out> outs = new PersonRows(person(ROOT, "deploy"), null).outs();
        assertEquals(List.of("/home/deploy", "nginx", "docker", "www-data", "devs", "deploy.sh"), outs.stream().map(PersonRows.Out::name).toList());
        assertEquals("restart, reload", outs.get(1).said(), "what is asked of one service is one line");
        assertEquals("taken out, still active", outs.get(2).said());
        assertEquals("from its next sign in", outs.get(4).said());
        assertEquals("for ci@runner-03 alone", outs.get(5).said());
        // Nobody gets in as an account that is suspended, and its folder is still there.
        assertTrue(new PersonRows(person(ROOT, "lea"), null).outs().stream().noneMatch(PersonRows.Out::live));
    }

    @Test
    void theWaysToRootSayWhatIsAskedOnThem() {
        assertEquals(List.of(new Target.RootWay("sudo, its password", false), new Target.RootWay("or by docker", true)), Target.root(person(ROOT,
                "alex")));
        assertEquals(List.of(new Target.RootWay("sudo, no password", true)), Target.root(person(ROOT, "sam")));
        assertEquals(List.of(new Target.RootWay("by key only", false)), Target.root(person(ROOT, "root")));
        assertEquals("to read as root", Target.root(person(SIMPLE, "root")).get(0).words());
    }

    @Test
    void whatAKeyOpensIsDrawnAsOneThing() {
        assertEquals("deploy.sh", Target.of(new KeyLimits(Opens.COMMAND, "/opt/shop/deploy.sh --now", "", "", null, List.of()), "/home/ci").name());
        assertEquals(":5432", Target.of(new KeyLimits(Opens.PORT, "", "localhost:5432", "", null, List.of()), "/home/ci").name());
        assertEquals("/home/ci", Target.of(new KeyLimits(Opens.FILES, "", "", "", null, List.of()), "/home/ci").name());
        // Two orders to one service are one place to go, another program is another one.
        assertEquals(List.of("shop-api: restart, status", "apt-get: update"), Target.commands(List.of("/usr/bin/systemctl restart shop-api.service",
                "systemctl status shop-api", "/usr/bin/apt-get update")).stream().map(one -> one.name() + ": " + one.said()).toList());
    }

    @Test
    void nothingIsOfferedToOneWhoOnlyLooks() {
        for (Person one : PeopleMap.inOrder(ROOT)) {
            PersonRows rows = new PersonRows(one, null);
            assertTrue(rows.ins().stream().allMatch(in -> in.verbs().isEmpty()), one.name());
            assertTrue(rows.outs().stream().allMatch(out -> out.verbs().isEmpty()), one.name());
            assertTrue(rows.facts().stream().allMatch(fact -> fact.act() == null), one.name());
            assertTrue(rows.verbs().isEmpty() && !rows.adds() && !rows.gives(), one.name());
            assertTrue(rows.wrongs().stream().allMatch(wrong -> wrong.cures().isEmpty()), one.name());
        }
    }

    @Test
    void theNewestDayComesFirstAndNoneTwice() {
        List<PersonDays.Line> lines = new PersonDays(ROOT, ROOT.account("alex"), null).of(PersonDays.View.ALL, Running.NONE, null, false, null);
        List<String> days = lines.stream().map(PersonDays.Line::heading).filter(heading -> !heading.isEmpty()).toList();
        assertEquals(List.of("now", "today", "yesterday"), days.subList(0, 3));
        assertEquals(days.size(), days.stream().distinct().count());
        assertTrue(lines.stream().anyMatch(line -> line.words().equals("systemctl restart nginx") && line.said().contains("as root")));
        assertTrue(lines.stream().anyMatch(line -> line.beside().equals("wrong password")));
    }

    @Test
    void whatWasAskedOfRootAloneHoldsNoSignIn() {
        List<PersonDays.Line> lines = new PersonDays(ROOT, ROOT.account("alex"), null).of(PersonDays.View.ROOT, Running.NONE, null, false, null);
        assertTrue(lines.stream().noneMatch(line -> line.words().startsWith("comes in") || line.heading().equals("now")));
    }

    @Test
    void whatEverybodyDidSaysWho() {
        List<PersonDays.Line> lines = new PersonDays(ROOT, null, null).of(PersonDays.View.ROOT, Running.NONE, null, false, null).stream()
                .filter(line ->
                line.heading().isEmpty()).toList();
        assertTrue(lines.stream().map(PersonDays.Line::who).collect(Collectors.toSet()).containsAll(List.of("alex", "sam", "deploy")));
    }

    @Test
    void sshdSaysProhibitPasswordByItsOldName() {
        String checked = "permitrootlogin without-password\npasswordauthentication no\nkbdinteractiveauthentication no\n";
        assertNull(UserCommands.notTaken(checked, Map.of("PermitRootLogin", "prohibit-password", "PasswordAuthentication", "no")));
        assertEquals("PasswordAuthentication", UserCommands.notTaken(checked, Map.of("PasswordAuthentication", "yes")));
        assertEquals("PermitRootLogin", UserCommands.notTaken(checked, Map.of("PermitRootLogin", "no")));
    }
}
