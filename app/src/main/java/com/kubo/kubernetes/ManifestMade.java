package com.kubo.kubernetes;

import java.util.List;
import java.util.regex.Pattern;

/** Whole objects of Kubernetes, written as somebody who knows them would: with a limit, a question that tells when they are ready. */
public final class ManifestMade {

    /** What the cluster takes for a name. */
    public static final String NAME = "[a-z0-9]([a-z0-9-]{0,61}[a-z0-9])?";
    private static final Pattern LINE = Pattern.compile("(?m)^(metadata:\\n  name: .*)$");

    private ManifestMade() {
    }

    private static String in(String space, String text) {
        return space.isEmpty() ? text : LINE.matcher(text).replaceAll("$1\n  namespace: " + java.util.regex.Matcher.quoteReplacement(space));
    }

    /** Something that runs, and the name the others call it by. */
    public static String program(String space, String name, String image, int port) {
        return in(space, """
                apiVersion: apps/v1
                kind: Deployment
                metadata:
                  name: NAME
                spec:
                  replicas: 1
                  selector:
                    matchLabels:
                      app: NAME
                  template:
                    metadata:
                      labels:
                        app: NAME
                    spec:
                      containers:
                        - name: NAME
                          image: IMAGE
                          ports:
                            - name: http
                              containerPort: PORT
                          resources:
                            requests:
                              memory: 128Mi
                            limits:
                              memory: 256Mi
                          readinessProbe:
                            tcpSocket:
                              port: http
                ---
                apiVersion: v1
                kind: Service
                metadata:
                  name: NAME
                spec:
                  selector:
                    app: NAME
                  ports:
                    - port: 80
                      targetPort: http
                """.replace("NAME", name).replace("IMAGE", image).replace("PORT", String.valueOf(port)));
    }

    /** Something that runs now and then, and ends. @param when as cron writes it */
    public static String job(String space, String name, String image, String when) {
        return in(space, """
                apiVersion: batch/v1
                kind: CronJob
                metadata:
                  name: NAME
                spec:
                  schedule: "WHEN"
                  concurrencyPolicy: Forbid
                  jobTemplate:
                    spec:
                      template:
                        spec:
                          restartPolicy: Never
                          containers:
                            - name: NAME
                              image: IMAGE
                              command: ["sh", "-c", "date"]
                """.replace("NAME", name).replace("IMAGE", image).replace("WHEN", when));
    }

    /** An address people come in by. */
    public static String door(String space, String name, String host, String service, String port) {
        return in(space, """
                apiVersion: networking.k8s.io/v1
                kind: Ingress
                metadata:
                  name: NAME
                spec:
                  rules:
                    - host: HOST
                      http:
                        paths:
                          - path: /
                            pathType: Prefix
                            backend:
                              service:
                                name: SERVICE
                                port:
                                  WAY: PORT
                """.replace("NAME", name).replace("HOST", host).replace("SERVICE", service).replace("WAY", port.matches("\\d+") ? "number" : "name")
                .replace("PORT", port));
    }

    public static String config(String space, String name) {
        return in(space, """
                apiVersion: v1
                kind: ConfigMap
                metadata:
                  name: NAME
                data:
                  LOG_LEVEL: info
                """.replace("NAME", name));
    }

    /** @param pairs a name and its value, one after the other */
    public static String secret(String space, String name, List<String> pairs) {
        StringBuilder text = new StringBuilder("""
                apiVersion: v1
                kind: Secret
                metadata:
                  name: NAME
                stringData:
                """.replace("NAME", name));
        for (int i = 0; i + 1 < pairs.size(); i += 2) {
            text.append("  ").append(pairs.get(i)).append(": \"").append(pairs.get(i + 1).replace("\\", "\\\\").replace("\"", "\\\"")).append("\"\n");
        }
        return in(space, text.toString());
    }

    /** Room on a disk that stays when what uses it is started again. */
    public static String claim(String space, String name, String size) {
        return in(space, """
                apiVersion: v1
                kind: PersistentVolumeClaim
                metadata:
                  name: NAME
                spec:
                  accessModes:
                    - ReadWriteOnce
                  resources:
                    requests:
                      storage: SIZE
                """.replace("NAME", name).replace("SIZE", size));
    }

    /** It lets there be more or fewer copies, by how busy they are. */
    public static String scaler(String space, String name, String kind, int least, int most) {
        return in(space, """
                apiVersion: autoscaling/v2
                kind: HorizontalPodAutoscaler
                metadata:
                  name: NAME
                spec:
                  scaleTargetRef:
                    apiVersion: apps/v1
                    kind: KIND
                    name: NAME
                  minReplicas: LEAST
                  maxReplicas: MOST
                  metrics:
                    - type: Resource
                      resource:
                        name: cpu
                        target:
                          type: Utilization
                          averageUtilization: 80
                """.replace("NAME", name).replace("KIND", kind).replace("LEAST", String.valueOf(least)).replace("MOST", String.valueOf(most)));
    }
}
