package com.kubo.ui.kubernetes;

import com.kubo.kubernetes.ManifestMade;
import java.util.LinkedHashMap;
import java.util.Map;

/** Files of an invented shop, for the pictures. */
public final class ManifestSample {

    private static final String DOOR = """
            apiVersion: networking.k8s.io/v1
            kind: Ingress
            metadata:
              name: shop
              namespace: shop
              annotations:
                cert-manager.io/cluster-issuer: letsencrypt
            spec:
              tls:
                - hosts: [shop.example.com]
                  secretName: shop-tls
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
                      - path: /
                        pathType: Prefix
                        backend:
                          service:
                            name: web
                            port:
                              name: http
            """;
    private static final String WEB = """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: web
              namespace: shop
            spec:
              replicas: 2
              selector:
                matchLabels:
                  app: web
              template:
                metadata:
                  labels:
                    app: web
                spec:
                  containers:
                    - name: web
                      image: nginx:1.30-alpine
                      ports:
                        - name: http
                          containerPort: 80
                      resources:
                        limits:
                          memory: 128Mi
                      readinessProbe:
                        httpGet:
                          path: /
                          port: http
            ---
            apiVersion: v1
            kind: Service
            metadata:
              name: web
              namespace: shop
            spec:
              selector:
                app: web
              ports:
                - name: http
                  port: 80
                  targetPort: http
            """;
    private static final String API = """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: api
              namespace: shop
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
                      image: registry.example.com/shop/api:1.4.2
                      ports:
                        - name: http
                          containerPort: 3000
                      env:
                        - name: DATABASE_URL
                          value: postgres://shop@db:5432/shop
                        - name: REDIS_URL
                          value: redis://redis:6379
                        - name: SESSION_SECRET
                          valueFrom:
                            secretKeyRef:
                              name: shop-secrets
                              key: session
                      envFrom:
                        - configMapRef:
                            name: shop-config
                      resources:
                        requests:
                          memory: 256Mi
                          cpu: 100m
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
              namespace: shop
            spec:
              selector:
                app: api
              ports:
                - port: 80
                  targetPort: http
            """;
    private static final String WORKER = """
            apiVersion: apps/v1
            kind: Deployment
            metadata:
              name: worker
              namespace: shop
            spec:
              replicas: 1
              selector:
                matchLabels:
                  app: worker
              template:
                metadata:
                  labels:
                    app: worker
                spec:
                  containers:
                    - name: worker
                      image: registry.example.com/shop/worker:1.4.2
                      env:
                        - name: REDIS_URL
                          value: redis://redis:6379
                        - name: STRIPE_KEY
                          valueFrom:
                            secretKeyRef:
                              name: shop-secrets
                              key: stripe
                      resources:
                        limits:
                          memory: 256Mi
            """;
    private static final String DB = """
            apiVersion: apps/v1
            kind: StatefulSet
            metadata:
              name: db
              namespace: shop
            spec:
              serviceName: db
              replicas: 1
              selector:
                matchLabels:
                  app: db
              template:
                metadata:
                  labels:
                    app: db
                spec:
                  containers:
                    - name: postgres
                      image: postgres:16.4
                      ports:
                        - containerPort: 5432
                      env:
                        - name: POSTGRES_PASSWORD
                          valueFrom:
                            secretKeyRef:
                              name: shop-secrets
                              key: database
                      resources:
                        limits:
                          memory: 1Gi
                      readinessProbe:
                        tcpSocket:
                          port: 5432
                      volumeMounts:
                        - name: data
                          mountPath: /var/lib/postgresql/data
              volumeClaimTemplates:
                - metadata:
                    name: data
                  spec:
                    accessModes: [ReadWriteOnce]
                    resources:
                      requests:
                        storage: 20Gi
            ---
            apiVersion: v1
            kind: Service
            metadata:
              name: db
              namespace: shop
            spec:
              clusterIP: None
              selector:
                app: db
              ports:
                - port: 5432
            """;
    private static final String REST = String.join("---\n", ManifestMade.program("shop", "redis", "redis:8.12-alpine", 6379)
            .replace("port: 80", "port: 6379"),
            ManifestMade.config("shop", "shop-config"), ManifestMade.secret("shop", "shop-secrets",
                    java.util.List.of("session", "a-long-one-for-the-picture", "stripe", "not-a-real-one", "database", "not-one-either")),
            ManifestMade.claim("shop", "uploads", "50Gi"), ManifestMade.scaler("shop", "api", "Deployment", 3, 8),
            ManifestMade.job("shop", "backup", "postgres:16.4", "0 3 * * *"));

    /** Twelve programs in one file, as those who sell on many things write it. */
    static final String MANY = String.join("---\n", DOOR.replace("name: api", "name: basket").replace("name: http", "number: 80"),
            calls("web", "nginx:1.30-alpine", 80, "basket", "catalog", "prices", "delivery", "advice", "checkout", "banners"),
            calls("basket", "shop/basket:1.9.0", 7070, "redis"), calls("checkout", "shop/checkout:2.0.3", 5050, "basket", "catalog", "prices",
                    "delivery", "payments", "mails"),
            calls("catalog", "shop/catalog:1.4.2", 3550), calls("prices", "shop/prices:1.4.2", 7000), calls("delivery", "shop/delivery:1.4.2", 50051),
            calls("payments", "shop/payments:3.1.0", 50052), calls("mails", "shop/mails:1.4.2", 8080), calls("advice", "shop/advice:1.4.2", 8081,
                    "catalog"), calls("banners", "shop/banners:1.4.2", 9555), calls("redis", "redis:8.12-alpine", 6379), calls("traffic",
                    "shop/traffic:1.0.0", 8089, "web"));

    private ManifestSample() {
    }

    /** One that runs with its service, and whom it calls. */
    private static String calls(String name, String image, int port, String... whom) {
        StringBuilder all = new StringBuilder(whom.length == 0 ? "" : "          env:\n");
        for (String one : whom) {
            all.append("            - name: ").append(one.toUpperCase(java.util.Locale.ROOT)).append("_URL\n              value: \"http://")
                    .append(one)
                    .append("\"\n");
        }
        return ManifestMade.program("shop", name, image, port).replace("          resources:\n", all + "          resources:\n");
    }

    /** A whole shop in one file, the same in a folder with a file for each, a small one, and one with all that can be wrong. */
    public static Map<String, String> files() {
        Map<String, String> all = new LinkedHashMap<>();
        all.put("/srv/k8s/shop.yaml", String.join("---\n", DOOR, WEB, API, WORKER, DB, REST));
        all.put("/srv/many/many.yaml", MANY);
        all.put("/srv/parts/ingress.yaml", DOOR);
        all.put("/srv/parts/web.yaml", WEB);
        all.put("/srv/parts/api.yaml", API);
        all.put("/srv/parts/worker.yaml", WORKER);
        all.put("/srv/parts/db.yaml", DB);
        all.put("/srv/parts/rest.yaml", REST);
        all.put("/srv/notes/notes.yaml", ManifestMade.program("", "notes", "ghcr.io/example/notes:2.1", 8080));
        all.put("/srv/old/shop.yaml", String.join("---\n", DOOR.replace("name: api", "name: apis").replace("name: http", "number: 8080"),
                WEB.replace("nginx:1.30-alpine", "nginx").replace("containerPort: 80", "containerport: 80"),
                API.replace("key: session", "key: sesion").replace("        app: api\n    spec", "        app: apy\n    spec")
                        .replaceFirst("(?s)          readinessProbe:.*?port: http\\n", "").replace("          limits:", "          limit:"), DB,
                        REST));
        return all;
    }
}
