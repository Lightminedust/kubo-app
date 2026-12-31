package com.kubo.wiring;

import static com.kubo.wiring.Drawn.behind;
import static com.kubo.wiring.Drawn.door;
import static com.kubo.wiring.Drawn.shop;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Jobs;
import com.kubo.docker.Recipe;
import com.kubo.model.docker.Box;
import com.kubo.model.docker.BoxFacts;
import com.kubo.model.docker.ContainerState;
import com.kubo.model.docker.DockerContainer;
import com.kubo.model.docker.Health;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Yard;
import com.kubo.model.wiring.Door.Who;
import com.kubo.model.wiring.Net;
import com.kubo.model.wiring.Node;
import com.kubo.model.wiring.Wiring;
import com.kubo.wiring.Plan.Kit;
import com.kubo.wiring.Plan.Step;
import com.kubo.wiring.Plan.What;
import com.kubo.wiring.Plan.Why;
import com.kubo.wiring.WiringJob.End;
import com.kubo.wiring.WiringJob.Kind;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** In which order the server is made as it was drawn, and what is said of what cannot be. */
class PlanTest {

    private static final String FILE = """
            services:
              web:
                image: nginx:1.27
                networks: [front]
              api:
                image: shop/api:1.4
                networks: [front, back]
              worker:
                image: shop/worker:1.4
                networks: [back]
              db:
                image: postgres:16
                networks: [back]
              cache:
                image: redis:7
                networks: [back]
            networks:
              front:
              back:
                internal: true
            """;

    private final Draft draft = new Draft(behind(shop(), "[ 1] 22/tcp                     ALLOW IN    Anywhere\n"));

    private static Stack stack(String problem) {
        return new Stack("shop", "/srv/shop", List.of("/srv/shop/compose.yml"), List.of(), Stack.Access.HERE, Stack.Tool.PLUGIN, List.of(),
                problem, List.of());
    }

    private Plan plan() {
        return plan(new Kit(Yard.EMPTY, Map.of("shop", stack("")), Map.of("shop", List.of(new Jobs.Text("/srv/shop/compose.yml", FILE))),
                Map.of(), "/usr/lib/systemd/systemd-socket-proxyd"));
    }

    private Plan plan(Kit kit) {
        return Plan.of(draft.was(), draft.now(), kit);
    }

    private static List<What> kinds(Plan plan) {
        return plan.steps().stream().map(Step::what).toList();
    }

    private static List<String> orders(Plan plan, What what) {
        return plan.steps().stream().filter(step -> step.what() == what).flatMap(step -> step.orders().stream()).toList();
    }

    @Test
    void somebodyJoinsBeforeAnybodyLeaves() throws Refusal {
        draft.gather("private", true, List.of("db", "worker"));
        draft.unplug("db", "shop_back");
        draft.unplug("worker", "shop_back");
        draft.let("cockpit", door(draft.now(), "cockpit", 9091), "private", true);
        draft.drop("old_default");
        Plan plan = plan();
        assertEquals(List.of(What.FILE, What.MAKE, What.PLUG, What.PLUG, What.WALL, What.UNPLUG, What.UNPLUG, What.DROP, What.KNOCK, What.LINE),
                kinds(plan));
        assertEquals(List.of("docker network create --internal --subnet 10.201.0.0/24 private"),
                orders(plan, What.MAKE));
        assertEquals(List.of("docker network connect --alias worker private shop-worker-1", "docker network connect --alias db private shop-db-1"),
                orders(plan, What.PLUG));
        assertTrue(plan.script().contains("--label com.docker.compose.project=shop") || plan.script()
                .contains("--label com.docker.compose.project='shop'"), "the stack takes it as its own at the next start");
    }

    @Test
    void whoLeavesANetworkLeavesNoLineOpenBehind() throws Refusal {
        draft.gather("private", true, List.of("db", "worker"));
        draft.unplug("db", "shop_back");
        Plan plan = plan();
        String address = draft.was().node("db").bodies().get(0).on("shop_back").address();
        assertFalse(address.isEmpty());
        assertEquals(List.of("docker network disconnect shop_back shop-db-1", "ss -tK src " + address + " or dst " + address),
                orders(plan, What.UNPLUG));
        String script = plan.script();
        assertTrue(Pattern.compile("(?m)^  leave '?shop_back'? '?shop-db-1'? \\|\\| return 1$").matcher(script).find(), "its lines are closed");
        assertTrue(Pattern.compile("(?m)^  leave '?private'? '?shop-db-1'? \\|\\| r=1$").matcher(script).find(), "and when it is taken back");
    }

    @Test
    void whoComposeMakesAgainLaterIsTold() throws Refusal {
        draft.gather("private", true, List.of("db", "worker"));
        assertEquals(Map.of("shop", List.of("worker", "db")), plan().later());
        draft.again();
        draft.turn("shop_back", false);
        assertEquals(Map.of(), plan().later(), "the services say the same");
        draft.again();
        draft.plug("adminer", "metrics_default");
        assertEquals(Map.of(), plan().later(), "no file speaks of it");
    }

    @Test
    void eachStepHasWhatTakesItBack() throws Refusal {
        draft.gather("private", true, List.of("db", "adminer"));
        draft.turn("metrics_default", true);
        draft.let("mariadb", door(draft.now(), "mariadb", 3306), "private", true);
        String script = plan().script();
        List<String> runs = found(script, "(?m)^run (\\d+)$");
        assertFalse(runs.isEmpty());
        for (String number : runs) {
            assertEquals(1, found(script, "(?m)^(do_" + number + ")\\(\\) \\{$").size(), "do " + number);
            assertEquals(1, found(script, "(?m)^(un_" + number + ")\\(\\) \\{$").size(), "un " + number);
        }
        assertTrue(script.stripTrailing().endsWith("finish ok"));
        assertTrue(script.contains("say hold " + Plan.HOLD));
    }

    private static List<String> found(String text, String pattern) {
        Matcher matcher = Pattern.compile(pattern).matcher(text);
        return matcher.results().map(one -> one.group(1)).toList();
    }

    @Test
    void aNetworkIsMadeAgainAsItWas() throws Refusal {
        Net old = draft.was().net("shop_back");
        Net rich = new Net("shop_back", true, old.range(), old.gate(), new Net.Made(old.made().id(), "bridge", "local", false, true,
                old.made().bridge(), List.of(new Net.Range("172.21.0.0/16", "172.21.0.1", "172.21.5.0/24", Map.of("printer", "172.21.0.9"))),
                Map.of("com.docker.network.driver.mtu", "1400"), Map.of("com.docker.compose.project", "shop", "com.docker.compose.network", "back",
                "com.docker.compose.config-hash", "abc")));
        Draft more = new Draft(draft.was().net("shop_back", any -> rich));
        more.turn("shop_back", false);
        Plan plan = Plan.of(more.was(), more.now(), new Kit(Yard.EMPTY, Map.of("shop", stack("")), Map.of("shop",
                List.of(new Jobs.Text("/srv/shop/compose.yml", FILE))), Map.of(), ""));
        String made = plan.script().lines().filter(line -> line.contains("docker network create $i ")).findFirst().orElseThrow();
        for (String told : List.of("--attachable", "--subnet 172.21.0.0/16", "--gateway 172.21.0.1", "--ip-range 172.21.5.0/24",
                "printer=172.21.0.9", "com.docker.network.driver.mtu=1400", "com.docker.compose.network=back",
                "com.docker.network.bridge.name=" + old.made().bridge())) {
            assertTrue(made.contains(told), told + " in " + made);
        }
        assertFalse(made.contains("config-hash"), "Compose would make it again, with all that is on it");
    }

    /** The containers of a drawing as Docker lists them. */
    private static Yard yard(Wiring all) {
        List<Box> boxes = all.nodes().stream().filter(Node::container).flatMap(node -> node.bodies().stream().map(body -> {
            DockerContainer one = new DockerContainer(body.id(), body.name(), node.what() + ":1", node.runs() ? ContainerState.RUNNING
                    : ContainerState.EXITED, Health.NONE, "", node.stack(), node.stack().isEmpty() ? "" : node.called(), List.of(), null);
            return new Box(one, Box.unknown(one));
        })).toList();
        return new Yard(boxes, Yard.EMPTY.machine(), -1, Yard.EMPTY.talks(), Yard.EMPTY.around(), Yard.EMPTY.disk(), List.of(), List.of(),
                Instant.EPOCH);
    }

    @Test
    void whoWasMadeOnANetworkThatGoesIsMadeAgainOnceTheOthersAreThere() throws Refusal {
        draft.gather("private", true, List.of("api", "worker", "db", "cache"));
        draft.drop("shop_back");
        Kit kit = new Kit(yard(draft.was()), Map.of("shop", stack("")), Map.of("shop", List.of(new Jobs.Text("/srv/shop/compose.yml", FILE))),
                Map.of(), "");
        Plan plan = plan(kit);
        assertEquals(List.of(What.FILE, What.MAKE, What.PLUG, What.PLUG, What.PLUG, What.PLUG, What.AGAIN, What.AGAIN, What.AGAIN, What.UNPLUG,
                What.DROP, What.KNOCK, What.LINE).stream().filter(one -> one != What.KNOCK).toList(),
                kinds(plan).stream().filter(one -> one != What.KNOCK).toList(), "only the api, made on another one, is taken off it");
        assertEquals(List.of("db", "cache", "worker"), plan.steps().stream().filter(step -> step.what() == What.AGAIN).map(Step::about).toList(),
                "whoever is called comes before whoever calls");
        assertEquals("docker compose -p shop up -d --no-deps --force-recreate db", orders(plan, What.AGAIN).get(0));
        assertEquals(Map.of("shop", List.of("api")), plan.later(), "the others are made again already");
        assertTrue(plan.script().contains("  settle shop-db-1 db private || return 1") || plan.script()
                .contains("  settle 'shop-db-1' 'db' 'private' || return 1"));
        Plan without = plan(new Kit(yard(draft.was()), Map.of("shop", stack("")), Map.of(), Map.of(), ""));
        assertEquals(Why.FILE, without.stops().get("shop").why(), "without its file nobody can make them again: the network cannot go");
        assertEquals("", without.script());
    }

    @Test
    void oneStartedByHandIsMadeOnItsNewNetwork() throws Refusal {
        Wiring was = draft.was().node("adminer", one -> new Node(one.name(), one.kind(), one.what(),
                "", one.called(), one.bodies().stream().map(body -> new Node.Body(body.id(), body.name(), body.pid(),
                body.seats(), "gone")).toList(), one.mode(), one.nets(), one.doors(), one.runs()));
        Draft moved = new Draft(was);
        moved.plug("adminer", "metrics_default");
        assertEquals(List.of("adminer"), Plan.byHand(moved.was(), moved.now()).stream().map(one -> one.name()).toList());
        Recipe recipe = Recipe.of("[{\"Id\":\"c9\",\"Name\":\"/adminer\",\"Config\":{\"Image\":\"adminer:4\"},\"HostConfig\":{\"NetworkMode\":\"gone\"},"
                + "\"NetworkSettings\":{\"Networks\":{\"bridge\":{}}}}]", "");
        Plan plan = Plan.of(moved.was(), moved.now(), new Kit(yard(was), Map.of(), Map.of(), Map.of("adminer", recipe), ""));
        assertEquals(List.of(What.AGAIN, What.LINE), kinds(plan), "Docker would not plug it: it is made there");
        assertEquals(List.of("docker stop adminer", "docker create --name adminer --network bridge adminer:1",
                "docker network connect metrics_default adminer", "docker start adminer"), orders(plan, What.AGAIN));
        assertEquals(Why.RECIPE, Plan.of(moved.was(), moved.now(), new Kit(yard(was), Map.of(), Map.of(), Map.of(), "")).stops().get("adminer")
                .why());
    }

    @Test
    void oneThatOthersLiveOnIsNotMadeAgain() throws Refusal {
        draft.open("adminer", door(draft.now(), "adminer", 8080), Who.SERVER, List.of(), 8088);
        Yard yard = yard(draft.was());
        DockerContainer rider = new DockerContainer("c99", "rider", "rider:1", ContainerState.RUNNING, Health.NONE, "", "", "", List.of(), null);
        List<Box> boxes = new ArrayList<>(yard.boxes());
        BoxFacts its = Box.unknown(rider);
        boxes.add(new Box(rider, new BoxFacts(its.id(), its.name(), 1, its.image(), "", "", its.place(), its.life(),
                new BoxFacts.Rights(0, 0, false, "container:" + draft.was().node("adminer").bodies().get(0).id(), ""), List.of(), List.of(),
                List.of(), 0, its.log())));
        Yard lent = new Yard(boxes, yard.machine(), -1, yard.talks(), yard.around(), yard.disk(), List.of(), List.of(), yard.at());
        Recipe recipe = Recipe.of("[{\"Id\":\"c9\",\"Name\":\"/adminer\",\"Config\":{\"Image\":\"adminer:4\"},\"HostConfig\":{}}]", "");
        Plan plan = plan(new Kit(lent, Map.of(), Map.of(), Map.of("adminer", recipe), ""));
        assertEquals(Why.LENT, plan.stops().get("adminer").why());
        assertEquals("rider", plan.stops().get("adminer").said());
    }

    @Test
    void aTieThatWasDrawnIsTried() throws Refusal {
        draft.link("web", "db", 5432, "tcp", null);
        Plan plan = plan();
        assertEquals(List.of("web api:3000", "web db:5432"), orders(plan, What.KNOCK), "it now meets the other one on this network too");
        draft.again();
        draft.plug("web", "metrics_default");
        assertFalse(kinds(plan()).contains(What.KNOCK), "nobody is called another way");
    }

    @Test
    void aPortThatAnswersToTheServerAloneIsHandedOver() throws Refusal {
        draft.let("mariadb", door(draft.now(), "mariadb", 3306), "shop_front", true);
        Plan plan = plan();
        assertEquals(List.of(What.RELAY, What.WALL, What.LINE), kinds(plan));
        assertEquals(List.of("systemctl enable --now kubo-link-3306-shop_front.socket"), orders(plan, What.RELAY));
        assertEquals(List.of("ufw prepend allow proto tcp from 172.20.0.0/16 to any port 3306 comment 'kubo shop_front'"), orders(plan, What.WALL));
    }

    @Test
    void whatNoFileCanSayIsTold() throws Refusal {
        draft.plug("web", "metrics_default");
        Plan none = plan(new Kit(Yard.EMPTY, Map.of("shop", stack("")), Map.of(), Map.of(), ""));
        assertEquals(Why.FILE, none.loose().get("shop").why());
        assertEquals(List.of(What.PLUG, What.LINE), kinds(none), "it is done all the same");
        Plan broken = plan(new Kit(Yard.EMPTY, Map.of("shop", stack("yaml: line 4: did not find expected key")), Map.of("shop",
                List.of(new Jobs.Text("/srv/shop/compose.yml", FILE))), Map.of(), ""));
        assertEquals(Why.PROBLEM, broken.loose().get("shop").why());
        assertEquals("yaml: line 4: did not find expected key", broken.loose().get("shop").said());
    }

    @Test
    void whatCannotBeMadeAgainStopsAll() throws Refusal {
        draft.open("web", door(draft.now(), "web", 80), Who.SERVER, List.of(), 0);
        Plan none = plan(new Kit(Yard.EMPTY, Map.of("shop", stack("")), Map.of(), Map.of(), ""));
        assertEquals(Why.FILE, none.stops().get("shop").why());
        assertEquals("", none.script(), "nothing is sent");
        draft.again();
        draft.open("adminer", door(draft.now(), "adminer", 8080), Who.SERVER, List.of(), 0);
        assertEquals(Why.RECIPE, plan().stops().get("adminer").why());
    }

    @Test
    void nothingDrawnIsNothingDone() {
        assertEquals("", plan().script());
        assertEquals(List.of(What.LINE), kinds(plan()));
    }

    @Test
    void theOrdersOfOneThatGoesBackAreTheSameTheOtherWay() throws Refusal {
        draft.gather("private", true, List.of("db"));
        com.kubo.model.wiring.Wiring done = draft.now().net("private", net -> new Net(net.name(), true, net.range(), net.gate(),
                new Net.Made("id-private", "bridge", "local", false, false, "br-private", List.of(), Map.of(), Map.of())));
        Plan back = Plan.of(done, draft.was(), new Kit(Yard.EMPTY, Map.of(), Map.of(), Map.of(), ""));
        assertEquals(List.of(What.UNPLUG, What.DROP, What.LINE), kinds(back));
    }

    @Test
    void whatTheServerSaysIsRead() {
        assertEquals(new WiringJob.Told(Kind.STEP, 3, null, ""), WiringJob.told("@@step 3"));
        assertEquals(new WiringJob.Told(Kind.KNOCK, 2, null, "no"), WiringJob.told("@@knock 2 no"));
        assertEquals("Error response from daemon: port is already allocated",
                WiringJob.told("@@said Error response from daemon: port is already allocated").words());
        assertEquals(End.BACK, WiringJob.told("@@end back 4").end());
        assertEquals(4, WiringJob.told("@@end back 4").number());
        assertEquals(End.BROKEN, WiringJob.told("@@end broken 4").end());
        assertEquals(60, WiringJob.told("@@hold 60").number());
        assertEquals(Kind.WEAK, WiringJob.told("@@weak").kind());
        assertEquals(null, WiringJob.told("  "));
        assertEquals(Kind.SAID, WiringJob.told("sudo: a password is required").kind());
    }
}
