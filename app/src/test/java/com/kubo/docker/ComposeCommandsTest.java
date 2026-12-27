package com.kubo.docker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.ComposeCommands.Doing;
import com.kubo.docker.ComposeCommands.Order;
import com.kubo.docker.ComposeCommands.Step;
import com.kubo.model.docker.Stack;
import com.kubo.model.docker.Stack.Access;
import com.kubo.model.docker.Stack.Fit;
import com.kubo.model.docker.Stack.Service;
import com.kubo.model.docker.Stack.Tool;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** What Compose 2.40 answered on a virtual machine, and that answer changed the ways a stack changes. */
class ComposeCommandsTest {

    private static final String WEB_HASH = "7654d4e4f8c947a6c85646d9f52478b7cd7cb02fcb39fd6f8a4db8727d9ff9cb";
    private static final String NGINX = "sha256:65645c7bb6a0661892a8b03b89d0743208a18dd2f3f17a54ef4b76fb8e2f2a10";

    static String recorded(String name) {
        try (InputStream in = ComposeCommandsTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Stack media(String output) {
        return ComposeCommands.parse("lab-media", output);
    }

    private static Service service(Stack stack, String name) {
        return stack.services().stream().filter(one -> one.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void aStackAsItRuns() {
        Stack stack = media(recorded("stack-media.txt"));
        assertEquals("/srv/stacks/media", stack.folder());
        assertEquals("/srv/stacks/media/compose.yml", stack.file());
        assertEquals(Access.HERE, stack.access());
        assertEquals(Tool.PLUGIN, stack.tool());
        assertEquals("", stack.problem());
        assertEquals(List.of("LAB_API_KEY"), stack.unset());
        assertTrue(stack.canApply());
        assertTrue(stack.drifted().isEmpty());
        // What the outside reaches first, then what it needs, then what that needs.
        assertEquals(List.of("web", "api", "cache"), stack.services().stream().map(Service::name).toList());
        assertEquals(List.of("api"), service(stack, "web").needs());
        assertEquals("/srv/stacks/media/web-data", service(stack, "web").mounts().get(0).source());
        assertEquals(8096, service(stack, "web").ports().get(0).hostPort());
    }

    @Test
    void aStackNobodyStartedIsKnownByItsFile() {
        String none = recorded("stack-media.txt").replaceFirst("(?s)@@containers.*?@@where", "@@containers\n@@where");
        Stack stack = media(none);
        assertFalse(stack.started());
        assertEquals(List.of("web", "api", "cache"), stack.services().stream().map(Service::name).toList());
        Service web = service(stack, "web");
        assertEquals(Fit.ABSENT, web.fit());
        assertEquals("localhost:5000/lab/web:latest", web.image());
        assertEquals(List.of("api"), web.needs());
        assertEquals(8096, web.ports().get(0).hostPort());
        assertEquals(80, web.ports().get(0).containerPort());
        assertTrue(web.mounts().get(0).isBind());
        assertEquals("/srv/stacks/media/web-data", web.mounts().get(0).source());
        assertEquals("cache", service(stack, "cache").mounts().get(0).source());
        assertFalse(service(stack, "cache").mounts().get(0).isBind());
    }

    @Test
    void theFileChangedSince() {
        String edited = recorded("stack-media.txt").replace("web " + WEB_HASH, "web " + "0".repeat(64));
        assertEquals(Fit.CHANGED, service(media(edited), "web").fit());
        assertEquals(Fit.SAME, service(media(edited), "api").fit());
        assertEquals(1, media(edited).drifted().size());
    }

    /** As Docker 29 answers for an image loaded or built on the server: Compose's label is another id of the same. */
    @Test
    void anImageMadeHereIsNotANewerOne() {
        String loaded = recorded("stack-media.txt").replace("\"made\":\"sha256:", "\"made\":\"sha256:e4ee");
        assertEquals(Fit.SAME, service(media(loaded), "web").fit());
    }

    @Test
    void aNewerImageIsAlreadyThere() {
        String pulled = recorded("stack-media.txt").replace("localhost:5000/lab/web:latest " + NGINX,
                "localhost:5000/lab/web:latest sha256:" + "1".repeat(64));
        assertEquals(Fit.NEWER_IMAGE, service(media(pulled), "web").fit());
    }

    @Test
    void aServiceAddedAndOneTakenOut() {
        String moved = recorded("stack-media.txt").replaceFirst("(?m)^cache [0-9a-f]{64}$", "mail " + "2".repeat(64))
                .replaceFirst("(?m)^  cache:$", "  mail:");
        Stack stack = media(moved);
        assertEquals(Fit.DROPPED, service(stack, "cache").fit());
        assertEquals(Fit.ABSENT, service(stack, "mail").fit());
        assertTrue(ComposeCommands.order(stack, Order.APPLY).endsWith("up -d --remove-orphans"));
    }

    @Test
    void anotherFileUnderTheSameNameIsNeverRemoved() {
        String two = recorded("stack-media.txt").replaceFirst("(?m)^cache [0-9a-f]{64}$", "")
                .replaceFirst("(?m)^  cache:$", "  other:").replaceFirst("(\"service\":\"cache\".*\"files\":\")[^\"]+", "$1/srv/other.yml");
        Stack stack = media(two);
        assertEquals(Fit.OTHER_FILE, service(stack, "cache").fit());
        assertTrue(stack.sharesItsName());
        assertFalse(ComposeCommands.order(stack, Order.APPLY).contains("remove-orphans"));
        assertFalse(ComposeCommands.order(stack, Order.TAKE_DOWN).contains("remove-orphans"));
    }

    @Test
    void aFileComposeRefuses() {
        String broken = recorded("stack-media.txt").replaceFirst("(?s)api ff51.*exit 0",
                "validating /srv/x.yml: services.cache additional properties 'imag' not allowed\nexit 1");
        Stack stack = media(broken);
        assertEquals("validating /srv/x.yml: services.cache additional properties 'imag' not allowed", stack.problem());
        assertFalse(stack.canApply());
        assertTrue(stack.drifted().isEmpty(), "what the file asks for is not known");
        assertThrows(IllegalArgumentException.class, () -> ComposeCommands.order(stack, Order.APPLY));
        // It can still be stopped, by its name, far from any file Compose could take for its own.
        assertEquals("cd /proc && docker compose -p 'lab-media' stop", ComposeCommands.order(stack, Order.STOP));
    }

    @Test
    void aFileThatIsNotHere() {
        String gone = recorded("stack-media.txt").replace("Y /srv", "N /srv").replaceFirst("(?s)@@print.*@@images",
                "@@images");
        assertEquals(Access.ELSEWHERE, media(gone).access());
        assertEquals(Fit.UNKNOWN, service(media(gone), "web").fit());
        assertEquals(Access.CLOSED, media(gone.replace("N /srv", "X /srv")).access());
    }

    /** A volume is only ever deleted from the page of volumes, by its name. */
    @Test
    void noOrderEverTakesAVolumeAway() {
        String kept = recorded("stack-media.txt");
        String dropped = kept.replaceFirst("(?m)^cache [0-9a-f]{64}$", "").replaceFirst("(?m)^  cache:$", "  other:");
        for (Stack stack : List.of(media(kept), media(dropped), media(kept.replace("docker compose", "docker-compose")))) {
            List<String> all = new java.util.ArrayList<>(java.util.Arrays.stream(Order.values())
                    .map(order -> ComposeCommands.order(stack, order)).toList());
            all.add(ComposeCommands.goBack(stack, Map.of("a/b:latest", "sha256:12")));
            for (String line : all) {
                assertFalse(line.matches(".* (-v|-V|--volumes|--renew-anon-volumes|--rmi|rm|prune)( .*|$)"), line);
            }
        }
    }

    @Test
    void ordersNameTheStackItsFolderAndItsFiles() {
        Stack stack = media(recorded("stack-media.txt"));
        String base = "cd '/srv/stacks/media' && docker compose -p 'lab-media' --project-directory '/srv/stacks/media' "
                + "-f '/srv/stacks/media/compose.yml'";
        assertEquals(base + " up -d", ComposeCommands.order(stack, Order.APPLY));
        assertEquals(base + " down", ComposeCommands.order(stack, Order.TAKE_DOWN));
        assertTrue(ComposeCommands.order(stack, Order.UPDATE).endsWith(base + " pull $S && " + base + " up -d"));
        assertTrue(ComposeCommands.goBack(stack, Map.of("a/b:latest", "sha256:12")).startsWith(
                "docker tag 'sha256:12' 'a/b:latest' && cd "));
    }

    @Test
    void whatIsReadHoldsNoVariable() {
        String script = ComposeCommands.read("x", null);
        assertFalse(script.contains(".Config.Env"));
        assertFalse(script.contains("config --format"));
        assertFalse(script.contains("cat "));
    }

    @Test
    void whatComposeSaysWhileItWorks() {
        assertEquals(new Step("lab-media-web-1", Doing.MAKING), ComposeCommands.step(" Container lab-media-web-1  Recreate"));
        assertEquals(new Step("lab-media-web-1", Doing.DONE), ComposeCommands.step(" Container lab-media-web-1  Started"));
        assertEquals(new Step("web", Doing.FETCHING), ComposeCommands.step(" web Pulling "));
        assertEquals(new Step("nginx:1.27", Doing.DONE), ComposeCommands.step(" Image nginx:1.27 Pulled "));
        assertEquals(new Step("api", Doing.FAILED), ComposeCommands.step(" api Error failed to resolve reference"));
        assertNull(ComposeCommands.step("Error response from daemon: failed to resolve reference"));
        assertNull(ComposeCommands.step(" Network lab-portal_default  Removing"));
        Stack stack = media(recorded("stack-media.txt"));
        assertEquals("web", stack.serviceOf("lab-media-web-1"));
        assertEquals("web", stack.serviceOf("localhost:5000/lab/web:latest"));
        assertEquals("", stack.serviceOf("lab-media-website-1"));
    }

    @Test
    void whatNobodyStarted() {
        List<Stack> found = ComposeCommands.parseAsleep("""
                /srv/stacks/media/compose.yml\t
                /srv/stacks/notes/compose.yml\tlab-notes
                /home/me/My App/docker-compose.yml\t
                /home/me/odd/compose.yml\t${NAME}
                """, Set.of("/srv/stacks/media"));
        assertEquals(List.of("lab-notes", "myapp", "odd"), found.stream().map(Stack::name).toList());
        assertEquals("/home/me/My App/docker-compose.yml", found.get(1).file());
    }

    @Test
    void eachServiceRightUnderTheOneThatNeedsIt() {
        List<Service> laid = ComposeCommands.inOrder(List.of(of("auth"), of("cache"), of("db"),
                of("shop", "db", "cache"), of("admin", "auth", "db")));
        List<String> names = laid.stream().map(Service::name).toList();
        assertEquals(List.of("admin", "auth", "shop", "cache", "db"), names);
        // A circle is not a reason to lose a service.
        assertEquals(2, ComposeCommands.inOrder(List.of(of("a", "b"), of("b", "a"))).size());
    }

    private static Service of(String name, String... needs) {
        return new Service(name, List.of(name), "", "", List.of(needs), List.of(), List.of(), Fit.SAME);
    }
}
