package com.kubo.kubernetes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.Hints;
import com.kubo.docker.Hints.Ask;
import com.kubo.docker.Hints.Hint;
import com.kubo.docker.YamlPen;
import com.kubo.kubernetes.ManifestCheck.Flaw;
import com.kubo.kubernetes.ManifestCheck.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

class ManifestHintsTest {

    private static final Manifest SHOP = ManifestRead.of(List.of(ManifestTest.SHOP, ManifestMade.config("", "shop-config")));

    /** What is proposed where the bar stands. */
    private static Ask ask(String text) {
        int caret = text.indexOf('|');
        return ManifestHints.of(text.replace("|", ""), caret, SHOP, image -> null);
    }

    private static List<String> labels(String text) {
        return ask(text).hints().stream().map(Hint::label).toList();
    }

    private static final String POD = """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: api
            spec:
              template:
                spec:
                  containers:
                    - name: api
            """;

    @Test
    void anEmptyTextIsOfferedWholeObjects() {
        List<String> all = labels("|");
        assertEquals(List.of("deployment", "ingress", "configmap", "secret", "persistentvolumeclaim", "cronjob", "apiVersion"), all.subList(0, 7));
        assertEquals("deployment", labels(ManifestTest.SHOP + "---\ndep|").get(0));
        Hint first = ask("|").hints().get(0);
        assertEquals(1, first.insert().chars().filter(one -> one == Hints.CARET).count());
        // Nothing whole is offered in an object that is begun.
        assertEquals("spec", labels("apiVersion: v1\nkind: Service\nsp|").get(0));
    }

    @Test
    void aContainerIsTheSameUnderEveryKind() {
        assertEquals(List.of("readinessProbe", "readinessProbe http", "readinessProbe port"), labels(POD + "          read|").subList(0, 3));
        assertTrue(ask(POD + "          read|").hints().get(1).insert().endsWith("port: http"));
        assertEquals("command", labels("""
                apiVersion: batch/v1
                kind: CronJob
                spec:
                  jobTemplate:
                    spec:
                      template:
                        spec:
                          containers:
                            - name: job
                              comm|""").get(0));
        assertEquals("backoffLimit", labels("kind: CronJob\nspec:\n  jobTemplate:\n    spec:\n      back|").get(0));
        assertEquals("restartPolicy", labels("kind: Job\nspec:\n  template:\n    spec:\n      rest|").get(0));
        assertEquals("matchLabels", labels("kind: Deployment\nspec:\n  selector:\n    match|").get(0));
        assertEquals("storageClassName", labels("kind: StatefulSet\nspec:\n  volumeClaimTemplates:\n    - spec:\n        stor|").get(0));
        assertTrue(labels("kind: Deployment\nspec:\n  template:\n    |").containsAll(List.of("metadata", "spec")));
    }

    @Test
    void theNamesOfTheOthersAreOffered() {
        String env = POD + "          env:\n            - name: A\n              valueFrom:\n                secretKeyRef:\n                  ";
        assertEquals(List.of("shop-secrets"), labels(env + "name: |"));
        assertEquals(List.of("session"), labels(env + "name: shop-secrets\n                  key: |").stream().filter("session"::equals).toList());
        assertEquals(List.of("shop-config"), labels(POD + "          envFrom:\n            - configMapRef:\n                name: |"));
        String door = "kind: Ingress\nspec:\n  rules:\n    - http:\n        paths:\n          - backend:\n              service:\n                name: ";
        assertTrue(labels(door + "|").contains("api"));
        assertEquals(List.of("80"), labels(door + "api\n                port:\n                  number: |"));
        assertTrue(labels("kind: Service\nspec:\n  selector:\n    |").contains("app: api"));
        assertEquals(List.of("uploads"), labels(POD + "          volumeMounts:\n            - name: |\n      volumes:\n        - name: uploads\n"));
        assertEquals(List.of("apps/v1"), labels("apiVersion: |\nkind: Deployment\n"));
        assertEquals("postgres", ask(POD + "          image: postgres:|").image());
        assertTrue(labels(POD + "          image: reg|").contains("registry.example.com/shop/api:1.4"));
    }

    @Test
    void aLineIsTold() {
        String text = POD + "          imagePullPolicy: Always\n";
        assertEquals("imagePullPolicy", ManifestHints.said(text, text.length() - 2).key());
        assertNull(ManifestHints.said("kind: Deployment\nspec:\n  nothing: 1\n", 30));
    }

    @Test
    void aKeyNobodyKnowsIsPutRight() throws Exception {
        String text = ManifestTest.SHOP.replace("containerPort: 3000", "containerport: 3000").replace("replicas: 3", "replica: 3");
        List<Flaw> all = ManifestCheck.of(ManifestRead.of(List.of(text)), List.of(text)).stream().filter(one -> one.kind() == Kind.UNKNOWN_KEY)
                .toList();
        assertEquals(List.of("replica replicas", "containerport containerPort"), all.stream().map(one -> one.what() + " " + one.other()).toList());
        YamlPen pen = YamlPen.of(text);
        for (Flaw one : all) {
            one.cure().on(pen);
        }
        assertEquals(ManifestTest.SHOP, pen.text());
        // What the cluster adds by itself, and what looks like nothing known, is left alone.
        String told = "apiVersion: v1\nkind: Service\nmetadata:\n  name: a\n  selfLink: x\nspec:\n  ports: []\n  somethingNew: 1\nstatus: {}\n";
        assertEquals(List.of(), ManifestCheck.of(ManifestRead.of(List.of(told)), List.of(told)));
    }

    @Test
    void whatIsMadeHasNothingWrong() {
        String all = String.join("---\n", ManifestMade.program("shop", "app", "nginx:1.30-alpine", 80),
                ManifestMade.door("shop", "app", "app.example.com", "app", "80"),
                ManifestMade.config("shop", "app-config"), ManifestMade.secret("shop", "app-secrets", List.of("PASSWORD", "a \"b\" \\ c")),
                ManifestMade.claim("shop", "data", "10Gi"), ManifestMade.job("shop", "night", "alpine:3.22", "0 3 * * *"),
                ManifestMade.scaler("shop", "app", "Deployment", 1, 4));
        Manifest read = ManifestRead.of(List.of(all));
        assertNull(read.broken());
        assertEquals(8, read.things().size());
        assertTrue(read.things().stream().allMatch(one -> one.space().equals("shop")));
        assertEquals(List.of(), ManifestCheck.of(read, List.of(all)));
        assertEquals("a \"b\" \\ c", ManifestRead.map(read.named(Manifest.Role.SECRET, "app-secrets", read.things().get(0)).raw().get("stringData"))
                .get("PASSWORD"));
    }
}
