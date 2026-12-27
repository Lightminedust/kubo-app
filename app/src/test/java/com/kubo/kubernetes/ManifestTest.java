package com.kubo.kubernetes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.kubo.docker.YamlPen;
import com.kubo.kubernetes.Manifest.Container;
import com.kubo.kubernetes.Manifest.Role;
import com.kubo.kubernetes.Manifest.Thing;
import com.kubo.kubernetes.ManifestCheck.Flaw;
import com.kubo.kubernetes.ManifestCheck.Kind;
import java.util.List;
import org.junit.jupiter.api.Test;

class ManifestTest {

    static final String SHOP = """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: api
            spec:
              replicas: 3
              selector:
                matchLabels:
                  app: api
              template:
                metadata:
                  labels:
                    app: api
                spec:
                  containers:
                    - name: api
                      image: registry.example.com/shop/api:1.4
                      ports:
                        - name: http
                          containerPort: 3000
                      env:
                        - name: DATABASE_URL
                          value: postgres://shop@db:5432/shop
                        - name: SESSION_SECRET
                          valueFrom:
                            secretKeyRef:
                              name: shop-secrets
                              key: session
                      envFrom:
                        - configMapRef:
                            name: shop-config
                      resources:
                        limits:
                          memory: 512Mi
                          cpu: 500m
                      readinessProbe:
                        httpGet:
                          path: /health
                          port: http
                      volumeMounts:
                        - name: uploads
                          mountPath: /data/uploads
                  volumes:
                    - name: uploads
                      persistentVolumeClaim:
                        claimName: uploads
            ---
            apiVersion: v1
            kind: Service
            metadata:
              name: api
            spec:
              selector:
                app: api
              ports:
                - port: 80
                  targetPort: http
            ---
            apiVersion: networking.k8s.io/v1
            kind: Ingress
            metadata:
              name: shop
            spec:
              tls:
                - secretName: shop-tls
              rules:
                - host: shop.example.com
                  http:
                    paths:
                      - path: /api
                        pathType: Prefix
                        backend:
                          service:
                            name: api
                            port:
                              number: 80
            ---
            apiVersion: apps/v1
            kind: StatefulSet
            metadata:
              name: db
            spec:
              selector:
                matchLabels: {app: db}
              template:
                metadata:
                  labels: {app: db}
                spec:
                  containers:
                    - name: postgres
                      image: postgres:16.3
                      ports: [{containerPort: 5432}]
                      resources: {limits: {memory: 1Gi}}
                      readinessProbe: {tcpSocket: {port: 5432}}
                      volumeMounts: [{name: data, mountPath: /var/lib/postgresql/data}]
              volumeClaimTemplates:
                - metadata: {name: data}
            ---
            apiVersion: v1
            kind: Service
            metadata: {name: db}
            spec:
              clusterIP: None
              selector: {app: db}
              ports: [{port: 5432}]
            ---
            apiVersion: v1
            kind: Secret
            metadata: {name: shop-secrets}
            stringData: {session: abc}
            """;

    private static List<Flaw> flaws(String text) {
        return ManifestCheck.of(ManifestRead.of(List.of(text)), List.of(text));
    }

    /** The one mistake of a file, put right. */
    private static Flaw only(String text, Kind kind) throws Exception {
        List<Flaw> all = flaws(text);
        assertEquals(List.of(kind), all.stream().map(Flaw::kind).toList(), all.toString());
        Flaw flaw = all.get(0);
        if (flaw.cure() != null) {
            YamlPen pen = YamlPen.of(text);
            flaw.cure().on(pen);
            assertEquals(List.of(), flaws(pen.text()), pen.text());
        }
        return flaw;
    }

    @Test
    void whatThereIsAndWhoLeadsWhere() {
        Manifest shop = ManifestRead.of(List.of(SHOP));
        assertNull(shop.broken());
        assertEquals(6, shop.things().size());
        Thing api = shop.of(Role.WORK).get(0);
        Thing service = shop.of(Role.SERVICE).get(0);
        assertEquals(List.of(api), shop.behind(service));
        assertEquals(List.of(service), shop.before(api));
        assertEquals(List.of("db"), shop.calls(api).stream().map(Thing::name).toList());
        assertEquals(3, api.work().copies());
        Container its = api.work().containers().get(0);
        assertEquals(512L << 20, its.memory());
        assertEquals(0.5, its.cores());
        assertEquals("/health http", its.ready());
        assertEquals(List.of("shop-secrets", "shop-config", "uploads"), api.work().takes().stream().map(Manifest.Take::name).toList());
        assertEquals("/data/uploads", api.work().takes().get(2).at());
        assertEquals("shop.example.com", shop.of(Role.DOOR).get(0).door().rules().get(0).host());
        assertEquals(List.of("shop-tls"), shop.of(Role.DOOR).get(0).door().secrets());
        assertTrue(shop.of(Role.SERVICE).get(1).service().headless());
        assertEquals(1, api.where().line());
        assertEquals(SHOP.lines().toList().indexOf("kind: Service") , service.where().line());
        assertEquals(List.of(), flaws(SHOP));
    }

    @Test
    void whatLeadsNowhere() throws Exception {
        Flaw nobody = only(SHOP.replace("  selector:\n    app: api\n  ports", "  selector:\n    app: shop-api\n  ports"), Kind.NOBODY);
        assertEquals("api", nobody.other());
        assertEquals("3000", only(SHOP.replace("targetPort: http", "targetPort: 8080")
                .replace("        - name: http\n              containerPort", "        - containerPort")
                .replace("port: http\n", "port: 3000\n"), Kind.NO_TARGET).other());
        assertEquals("80", only(SHOP.replace("number: 80", "number: 8080"), Kind.NO_PORT).other());
        assertEquals("api", only(SHOP.replace("                name: api\n                port:", "                name: apu\n                port:"),
                Kind.NO_SERVICE).other());
        assertEquals("shop-secrets", only(SHOP.replace("key: session", "key: sessions"), Kind.NO_KEY).other());
    }

    @Test
    void whatTheClusterRefuses() throws Exception {
        only(SHOP.replace("      labels:\n        app: api\n", "      labels:\n        tier: front\n")
                .replace("  selector:\n    app: api\n  ports", "  selector:\n    tier: front\n  ports"),
                Kind.LABELS);
        only(SHOP.replace("stringData: {session: abc}", "data:\n  session: not encoded"), Kind.NOT_ENCODED);
        assertEquals("apps/v1", only(SHOP.replace("apiVersion: apps/v1\nkind: StatefulSet", "apiVersion: apps/v1beta2\nkind: StatefulSet"),
                Kind.OLD_API).other());
        Flaw broken = flaws(SHOP.replace("  replicas: 3\n", "  replicas: 3\n bad\n")).get(0);
        assertEquals(Kind.BROKEN, broken.kind());
        assertTrue(broken.line() > 0);
    }

    @Test
    void whatHurtsLater() throws Exception {
        assertEquals("api", only(SHOP.replace("shop/api:1.4", "shop/api"), Kind.NO_VERSION).what());
        assertEquals("http", only(SHOP.replace("""
                          readinessProbe:
                            httpGet:
                              path: /health
                              port: http
                """, ""), Kind.NO_PROBE).other());
        assertEquals("postgres", only(SHOP.replace("          resources: {limits: {memory: 1Gi}}\n", ""), Kind.NO_LIMIT).what());
        assertNotNull(only(SHOP.replace("              cpu: 500m\n",
                "              cpu: 500m\n          securityContext:\n            privileged: true\n"),
                Kind.EVERY_RIGHT).cure());
    }

    @Test
    void sizesAndCores() {
        assertEquals(1L << 30, ManifestRead.size("1Gi"));
        assertEquals(2_000_000, ManifestRead.size("2M"));
        assertEquals(4096, ManifestRead.size("4Ki"));
        assertEquals(1000, ManifestRead.size("1k"));
        assertEquals(128974848, ManifestRead.size(128974848));
        assertEquals(0.25, ManifestRead.cores("250m"));
        assertEquals(2, ManifestRead.cores(2));
    }
}
