package com.kubo.docker;

import static com.kubo.docker.Book.one;
import static com.kubo.i18n.Words.t;

import com.kubo.docker.Book.Kind;

/** What a file of Kubernetes may say, by the kind of object; what is the same for several of them stands once. */
final class KubeBook {

    private KubeBook() {
    }

    static Book book() {
        Book book = new Book();
        top(book);
        values(book);
        secret(book);
        rights(book);
        metadata(book);
        selector(book);
        deploymentSpec(book);
        deploymentSpecStrategy(book);
        deploymentSpecStrategyRollingupdate(book);
        statefulSetSpec(book);
        statefulSetSpecUpdatestrategy(book);
        statefulSetSpecPersistentvolumeclaimretentionpolicy(book);
        daemonSetSpec(book);
        daemonSetSpecUpdatestrategy(book);
        replicaSetSpec(book);
        job(book);
        cronJobSpec(book);
        cronJobSpecJobtemplate(book);
        template(book);
        pod(book);
        podSecuritycontext(book);
        podVolumesItem(book);
        podVolumesItemPersistentvolumeclaim(book);
        podVolumesItemConfigmap(book);
        podVolumesItemSecret(book);
        podVolumesItemEmptydir(book);
        podVolumesItemHostpath(book);
        container(book);
        containerPortsItem(book);
        containerEnvItem(book);
        containerEnvItemValuefrom(book);
        containerEnvItemValuefromSecretkeyref(book);
        containerEnvItemValuefromConfigmapkeyref(book);
        containerEnvItemValuefromFieldref(book);
        containerEnvfromItem(book);
        containerEnvfromItemConfigmapref(book);
        containerEnvfromItemSecretref(book);
        containerResources(book);
        containerVolumemountsItem(book);
        containerSecuritycontext(book);
        containerSecuritycontextCapabilities(book);
        containerLifecycle(book);
        limits(book);
        probe(book);
        probeHttpget(book);
        probeTcpsocket(book);
        probeExec(book);
        probeGrpc(book);
        serviceSpec(book);
        serviceSpecPortsItem(book);
        ingressSpec(book);
        ingressSpecRulesItem(book);
        ingressSpecRulesItemHttp(book);
        ingressSpecRulesItemHttpPathsItem(book);
        backend(book);
        backendService(book);
        backendServicePort(book);
        ingressSpecTlsItem(book);
        claim(book);
        claimResources(book);
        claimResourcesRequests(book);
        horizontalPodAutoscalerSpec(book);
        horizontalPodAutoscalerSpecScaletargetref(book);
        horizontalPodAutoscalerSpecMetricsItem(book);
        horizontalPodAutoscalerSpecMetricsItemResource(book);
        horizontalPodAutoscalerSpecMetricsItemResourceTarget(book);
        networkPolicySpec(book);
        networkPolicySpecIngressItem(book);
        networkPolicySpecEgressItem(book);
        podDisruptionBudgetSpec(book);
        return book;
    }

    private static void top(Book book) {
        book.place("",
                one("apiVersion", Kind.CHOICE, t("which version of the cluster reads it"),
                        "v1", "apps/v1", "batch/v1", "networking.k8s.io/v1", "autoscaling/v2", "policy/v1", "rbac.authorization.k8s.io/v1"),
                one("kind", Kind.CHOICE, t("what it is"),
                        "Deployment", "Service", "Ingress", "ConfigMap", "Secret", "PersistentVolumeClaim", "StatefulSet", "CronJob", "Job",
                        "DaemonSet", "HorizontalPodAutoscaler", "Namespace", "NetworkPolicy", "ServiceAccount", "PodDisruptionBudget", "Role",
                        "RoleBinding", "ClusterRole", "ClusterRoleBinding", "Pod"),
                one("metadata", Kind.PARTS, t("its name and what others know it by")),
                one("spec", Kind.PARTS, t("what is wanted of it")));
    }

    private static void values(Book book) {
        book.place("values",
                one("apiVersion", Kind.CHOICE, t("which version of the cluster reads it"), "v1"),
                one("kind", Kind.CHOICE, t("what it is"), "ConfigMap"),
                one("metadata", Kind.PARTS, t("its name and what others know it by")),
                one("data", Kind.PAIRS, t("its values")),
                one("binaryData", Kind.PAIRS, t("values that are not text")),
                one("immutable", Kind.TRUTH, t("never changed once it is there")));
    }

    private static void secret(Book book) {
        book.place("secret",
                one("apiVersion", Kind.CHOICE, t("which version of the cluster reads it"), "v1"),
                one("kind", Kind.CHOICE, t("what it is"), "Secret"),
                one("metadata", Kind.PARTS, t("its name and what others know it by")),
                one("stringData", Kind.PAIRS, t("its values, as they are")),
                one("data", Kind.PAIRS, t("its values, encoded")),
                one("type", Kind.CHOICE, t("what kind of secret"),
                        "Opaque", "kubernetes.io/tls", "kubernetes.io/dockerconfigjson", "kubernetes.io/basic-auth"),
                one("immutable", Kind.TRUTH, t("never changed once it is there")));
    }

    private static void rights(Book book) {
        book.place("rights",
                one("apiVersion", Kind.CHOICE, t("which version of the cluster reads it"), "rbac.authorization.k8s.io/v1"),
                one("kind", Kind.CHOICE, t("what it is"), "Role", "ClusterRole", "RoleBinding", "ClusterRoleBinding"),
                one("metadata", Kind.PARTS, t("its name and what others know it by")),
                one("rules", Kind.LIST, t("what it lets one do")),
                one("roleRef", Kind.PARTS, t("the rights that are given")),
                one("subjects", Kind.LIST, t("who gets them")),
                one("aggregationRule", Kind.PARTS, ""));
    }

    private static void metadata(Book book) {
        book.place("metadata",
                one("name", Kind.WORD, t("its name")),
                one("namespace", Kind.WORD, t("the space it stands in")),
                one("labels", Kind.PAIRS, t("what others know it by")),
                one("annotations", Kind.PAIRS, t("notes other programs read")),
                one("generateName", Kind.WORD, ""),
                one("finalizers", Kind.LIST, ""),
                one("ownerReferences", Kind.LIST, ""),
                one("uid", Kind.WORD, ""),
                one("resourceVersion", Kind.WORD, ""),
                one("creationTimestamp", Kind.WORD, ""),
                one("generation", Kind.FIGURE, ""),
                one("deletionGracePeriodSeconds", Kind.FIGURE, ""),
                one("deletionTimestamp", Kind.WORD, ""),
                one("managedFields", Kind.LIST, ""),
                one("selfLink", Kind.WORD, ""));
    }

    private static void selector(Book book) {
        book.place("selector",
                one("matchLabels", Kind.PAIRS, t("the labels of its pods")),
                one("matchExpressions", Kind.LIST, ""));
    }

    private static void deploymentSpec(Book book) {
        book.place("Deployment.spec",
                one("replicas", Kind.FIGURE, t("how many copies run"), "1", "2", "3"),
                one("selector", Kind.PARTS, t("how it knows its pods")),
                one("template", Kind.PARTS, t("what each copy is")),
                one("strategy", Kind.PARTS, t("how a new version takes the place of the old one")),
                one("revisionHistoryLimit", Kind.FIGURE, t("how many old versions are kept"), "3"),
                one("minReadySeconds", Kind.FIGURE, t("how long a new copy has to hold"), "10"),
                one("progressDeadlineSeconds", Kind.FIGURE, t("how long a change may take"), "600"),
                one("paused", Kind.TRUTH, t("changes wait")),
                one("scheduling", Kind.PARTS, ""));
    }

    private static void deploymentSpecStrategy(Book book) {
        book.place("Deployment.spec.strategy",
                one("type", Kind.CHOICE, t("one after the other, or all at once"), "RollingUpdate", "Recreate"),
                one("rollingUpdate", Kind.PARTS, t("how many at a time")));
    }

    private static void deploymentSpecStrategyRollingupdate(Book book) {
        book.place("Deployment.spec.strategy.rollingUpdate",
                one("maxSurge", Kind.WORD, t("how many more there may be meanwhile"), "1", "25%"),
                one("maxUnavailable", Kind.WORD, t("how many may be missing meanwhile"), "0", "25%"));
    }

    private static void statefulSetSpec(Book book) {
        book.place("StatefulSet.spec",
                one("replicas", Kind.FIGURE, t("how many copies run"), "1", "3"),
                one("selector", Kind.PARTS, t("how it knows its pods")),
                one("serviceName", Kind.WORD, t("the service that gives each copy a name")),
                one("template", Kind.PARTS, t("what each copy is")),
                one("volumeClaimTemplates", Kind.LIST, t("the disk each copy gets for itself")),
                one("updateStrategy", Kind.PARTS, t("how a new version takes the place of the old one")),
                one("podManagementPolicy", Kind.CHOICE, t("one after the other, or all together"), "OrderedReady", "Parallel"),
                one("persistentVolumeClaimRetentionPolicy", Kind.PARTS, t("what becomes of the disks")),
                one("revisionHistoryLimit", Kind.FIGURE, t("how many old versions are kept"), "3"),
                one("minReadySeconds", Kind.FIGURE, t("how long a new copy has to hold"), "10"),
                one("ordinals", Kind.PARTS, ""));
    }

    private static void statefulSetSpecUpdatestrategy(Book book) {
        book.place("StatefulSet.spec.updateStrategy",
                one("type", Kind.CHOICE, t("by itself, or once they are deleted"), "RollingUpdate", "OnDelete"),
                one("rollingUpdate", Kind.PARTS, t("how many at a time")));
    }

    private static void statefulSetSpecPersistentvolumeclaimretentionpolicy(Book book) {
        book.place("StatefulSet.spec.persistentVolumeClaimRetentionPolicy",
                one("whenDeleted", Kind.CHOICE, t("once it is deleted"), "Retain", "Delete"),
                one("whenScaled", Kind.CHOICE, t("once there are fewer copies"), "Retain", "Delete"));
    }

    private static void daemonSetSpec(Book book) {
        book.place("DaemonSet.spec",
                one("selector", Kind.PARTS, t("how it knows its pods")),
                one("template", Kind.PARTS, t("what each copy is")),
                one("updateStrategy", Kind.PARTS, t("how a new version takes the place of the old one")),
                one("minReadySeconds", Kind.FIGURE, t("how long a new copy has to hold"), "10"),
                one("revisionHistoryLimit", Kind.FIGURE, t("how many old versions are kept"), "3"));
    }

    private static void daemonSetSpecUpdatestrategy(Book book) {
        book.place("DaemonSet.spec.updateStrategy",
                one("type", Kind.CHOICE, t("by itself, or once they are deleted"), "RollingUpdate", "OnDelete"),
                one("rollingUpdate", Kind.PARTS, t("how many at a time")));
    }

    private static void replicaSetSpec(Book book) {
        book.place("ReplicaSet.spec",
                one("replicas", Kind.FIGURE, t("how many copies run"), "1", "2", "3"),
                one("selector", Kind.PARTS, t("how it knows its pods")),
                one("template", Kind.PARTS, t("what each copy is")),
                one("minReadySeconds", Kind.FIGURE, t("how long a new copy has to hold"), "10"));
    }

    private static void job(Book book) {
        book.place("job",
                one("template", Kind.PARTS, t("what runs")),
                one("backoffLimit", Kind.FIGURE, t("how many times it is tried again"), "3"),
                one("completions", Kind.FIGURE, t("how many times it has to end well"), "1"),
                one("parallelism", Kind.FIGURE, t("how many run at once"), "1"),
                one("activeDeadlineSeconds", Kind.FIGURE, t("the longest it may take"), "3600"),
                one("ttlSecondsAfterFinished", Kind.FIGURE, t("how long it is kept once ended"), "86400"),
                one("suspend", Kind.TRUTH, t("it waits")),
                one("completionMode", Kind.CHOICE, "", "NonIndexed", "Indexed"),
                one("selector", Kind.PARTS, ""),
                one("manualSelector", Kind.TRUTH, ""),
                one("podFailurePolicy", Kind.PARTS, ""),
                one("backoffLimitPerIndex", Kind.FIGURE, ""),
                one("managedBy", Kind.WORD, ""),
                one("maxFailedIndexes", Kind.FIGURE, ""),
                one("podReplacementPolicy", Kind.WORD, ""),
                one("scheduling", Kind.PARTS, ""),
                one("successPolicy", Kind.PARTS, ""));
    }

    private static void cronJobSpec(Book book) {
        book.place("CronJob.spec",
                one("schedule", Kind.WORD, t("when it runs"), "0 3 * * *", "*/15 * * * *", "@daily", "@hourly"),
                one("timeZone", Kind.WORD, t("whose hour it is"), "Etc/UTC", "Europe/Paris"),
                one("concurrencyPolicy", Kind.CHOICE, t("when the one before is not over"), "Forbid", "Allow", "Replace"),
                one("successfulJobsHistoryLimit", Kind.FIGURE, t("how many that went well are kept"), "3"),
                one("failedJobsHistoryLimit", Kind.FIGURE, t("how many that failed are kept"), "3"),
                one("startingDeadlineSeconds", Kind.FIGURE, t("how late it may start"), "300"),
                one("suspend", Kind.TRUTH, t("it waits")),
                one("jobTemplate", Kind.PARTS, t("what runs each time")));
    }

    private static void cronJobSpecJobtemplate(Book book) {
        book.place("CronJob.spec.jobTemplate",
                one("spec", Kind.PARTS, t("what runs each time")),
                one("metadata", Kind.PARTS, t("its name and what others know it by")));
    }

    private static void template(Book book) {
        book.place("template",
                one("metadata", Kind.PARTS, t("the labels of the pods")),
                one("spec", Kind.PARTS, t("what is in the pods")));
    }

    private static void pod(Book book) {
        book.place("pod",
                one("containers", Kind.LIST, t("what runs")),
                one("initContainers", Kind.LIST, t("what runs before, and ends")),
                one("volumes", Kind.LIST, t("what they find in their folders")),
                one("imagePullSecrets", Kind.LIST, t("the secret that opens a private registry")),
                one("serviceAccountName", Kind.WORD, t("the account it speaks to the cluster with")),
                one("automountServiceAccountToken", Kind.TRUTH, t("whether it is given the key of that account")),
                one("securityContext", Kind.PARTS, t("the accounts and rights it runs with")),
                one("restartPolicy", Kind.CHOICE, t("whether it is started again"), "Always", "OnFailure", "Never"),
                one("terminationGracePeriodSeconds", Kind.FIGURE, t("how long it has to stop by itself"), "30"),
                one("nodeSelector", Kind.PAIRS, t("the machines it may run on")),
                one("affinity", Kind.PARTS, t("near whom, or far from whom, it runs")),
                one("tolerations", Kind.LIST, t("the machines kept for others that take it too")),
                one("topologySpreadConstraints", Kind.LIST, t("how the copies are spread")),
                one("priorityClassName", Kind.WORD, t("who goes first when room is short")),
                one("hostNetwork", Kind.TRUTH, t("it takes the network of the machine")),
                one("hostPID", Kind.TRUTH, t("it sees the processes of the machine")),
                one("hostIPC", Kind.TRUTH, ""),
                one("hostname", Kind.WORD, t("the name it gives itself")),
                one("hostAliases", Kind.LIST, t("names it knows, with their address")),
                one("dnsPolicy", Kind.CHOICE, "", "ClusterFirst", "ClusterFirstWithHostNet", "Default", "None"),
                one("dnsConfig", Kind.PARTS, ""),
                one("activeDeadlineSeconds", Kind.FIGURE, t("the longest it may take"), "3600"),
                one("shareProcessNamespace", Kind.TRUTH, ""),
                one("enableServiceLinks", Kind.TRUTH, ""),
                one("runtimeClassName", Kind.WORD, ""),
                one("schedulerName", Kind.WORD, ""),
                one("nodeName", Kind.WORD, ""),
                one("serviceAccount", Kind.WORD, ""),
                one("subdomain", Kind.WORD, ""),
                one("readinessGates", Kind.LIST, ""),
                one("ephemeralContainers", Kind.LIST, ""),
                one("os", Kind.PARTS, ""),
                one("setHostnameAsFQDN", Kind.TRUTH, ""),
                one("preemptionPolicy", Kind.CHOICE, "", "PreemptLowerPriority", "Never"),
                one("overhead", Kind.PAIRS, ""),
                one("hostUsers", Kind.TRUTH, ""),
                one("resourceClaims", Kind.LIST, ""),
                one("schedulingGates", Kind.LIST, ""),
                one("priority", Kind.FIGURE, ""),
                one("evictionResponders", Kind.LIST, ""),
                one("hostnameOverride", Kind.WORD, ""),
                one("podNetwork", Kind.PARTS, ""),
                one("resources", Kind.PARTS, ""),
                one("schedulingGroup", Kind.PARTS, ""));
    }

    private static void podSecuritycontext(Book book) {
        book.place("pod.securityContext",
                one("runAsUser", Kind.FIGURE, t("the account it runs as"), "1000"),
                one("runAsGroup", Kind.FIGURE, t("the group it runs as"), "1000"),
                one("runAsNonRoot", Kind.TRUTH, t("refused when it is root")),
                one("fsGroup", Kind.FIGURE, t("the group that owns its disks"), "1000"),
                one("fsGroupChangePolicy", Kind.CHOICE, "", "OnRootMismatch", "Always"),
                one("supplementalGroups", Kind.LIST, ""),
                one("seccompProfile", Kind.PARTS, ""),
                one("sysctls", Kind.LIST, ""),
                one("seLinuxOptions", Kind.PARTS, ""),
                one("appArmorProfile", Kind.PARTS, ""),
                one("seLinuxChangePolicy", Kind.WORD, ""),
                one("supplementalGroupsPolicy", Kind.WORD, ""),
                one("windowsOptions", Kind.PARTS, ""));
    }

    private static void podVolumesItem(Book book) {
        book.place("pod.volumes.[]",
                one("name", Kind.WORD, t("the name the containers mount it by")),
                one("persistentVolumeClaim", Kind.PARTS, t("room on a disk that stays")),
                one("configMap", Kind.PARTS, t("the values of a config, as files")),
                one("secret", Kind.PARTS, t("the values of a secret, as files")),
                one("emptyDir", Kind.PARTS, t("empty at each start, gone with the pod")),
                one("hostPath", Kind.PARTS, t("a folder of the machine")),
                one("nfs", Kind.PARTS, t("a folder of another server")),
                one("projected", Kind.PARTS, t("several of them in one folder")),
                one("csi", Kind.PARTS, ""),
                one("downwardAPI", Kind.PARTS, ""),
                one("ephemeral", Kind.PARTS, ""),
                one("image", Kind.PARTS, ""),
                one("awsElasticBlockStore", Kind.PARTS, ""),
                one("azureDisk", Kind.PARTS, ""),
                one("azureFile", Kind.PARTS, ""),
                one("cephfs", Kind.PARTS, ""),
                one("cinder", Kind.PARTS, ""),
                one("fc", Kind.PARTS, ""),
                one("flexVolume", Kind.PARTS, ""),
                one("flocker", Kind.PARTS, ""),
                one("gcePersistentDisk", Kind.PARTS, ""),
                one("gitRepo", Kind.PARTS, ""),
                one("glusterfs", Kind.PARTS, ""),
                one("iscsi", Kind.PARTS, ""),
                one("photonPersistentDisk", Kind.PARTS, ""),
                one("portworxVolume", Kind.PARTS, ""),
                one("quobyte", Kind.PARTS, ""),
                one("rbd", Kind.PARTS, ""),
                one("scaleIO", Kind.PARTS, ""),
                one("storageos", Kind.PARTS, ""),
                one("vsphereVolume", Kind.PARTS, ""));
    }

    private static void podVolumesItemPersistentvolumeclaim(Book book) {
        book.place("pod.volumes.[].persistentVolumeClaim",
                one("claimName", Kind.WORD, t("the claim it takes")),
                one("readOnly", Kind.TRUTH, t("it cannot write there")));
    }

    private static void podVolumesItemConfigmap(Book book) {
        book.place("pod.volumes.[].configMap",
                one("name", Kind.WORD, t("the config it takes")),
                one("items", Kind.LIST, t("only some of its values")),
                one("optional", Kind.TRUTH, t("it starts without it too")),
                one("defaultMode", Kind.FIGURE, ""),
                one("defaultUser", Kind.FIGURE, ""));
    }

    private static void podVolumesItemSecret(Book book) {
        book.place("pod.volumes.[].secret",
                one("secretName", Kind.WORD, t("the secret it takes")),
                one("items", Kind.LIST, t("only some of its values")),
                one("optional", Kind.TRUTH, t("it starts without it too")),
                one("defaultMode", Kind.FIGURE, ""),
                one("defaultUser", Kind.FIGURE, ""));
    }

    private static void podVolumesItemEmptydir(Book book) {
        book.place("pod.volumes.[].emptyDir",
                one("medium", Kind.CHOICE, t("in memory"), "Memory"),
                one("sizeLimit", Kind.SIZE, t("the most it may hold"), "256Mi"),
                one("mode", Kind.FIGURE, ""));
    }

    private static void podVolumesItemHostpath(Book book) {
        book.place("pod.volumes.[].hostPath",
                one("path", Kind.WORD, t("the folder of the machine")),
                one("type", Kind.CHOICE, t("what it has to be"), "Directory", "DirectoryOrCreate", "File", "FileOrCreate", "Socket"));
    }

    private static void container(Book book) {
        book.place("container",
                one("name", Kind.WORD, t("its name")),
                one("image", Kind.WORD, t("the image it is made from")),
                one("command", Kind.LIST, t("the program it runs")),
                one("args", Kind.LIST, t("what that program is told")),
                one("ports", Kind.LIST, t("the ports it listens on")),
                one("env", Kind.LIST, t("its variables")),
                one("envFrom", Kind.LIST, t("all the values of a config or a secret, as variables")),
                one("resources", Kind.PARTS, t("the memory and the cores it may take")),
                one("readinessProbe", Kind.PARTS, t("how one knows it can be called")),
                one("livenessProbe", Kind.PARTS, t("how one knows it has to be started again")),
                one("startupProbe", Kind.PARTS, t("how one knows it has started")),
                one("volumeMounts", Kind.LIST, t("the folders it finds its volumes in")),
                one("volumeDevices", Kind.LIST, ""),
                one("workingDir", Kind.WORD, t("the folder it works in"), "/app"),
                one("imagePullPolicy", Kind.CHOICE, t("when its image is fetched again"), "IfNotPresent", "Always", "Never"),
                one("securityContext", Kind.PARTS, t("the account and the rights it runs with")),
                one("lifecycle", Kind.PARTS, t("what is done as it starts and stops")),
                one("restartPolicy", Kind.CHOICE, "", "Always"),
                one("stdin", Kind.TRUTH, ""),
                one("stdinOnce", Kind.TRUTH, ""),
                one("tty", Kind.TRUTH, ""),
                one("terminationMessagePath", Kind.WORD, ""),
                one("terminationMessagePolicy", Kind.CHOICE, "", "File", "FallbackToLogsOnError"),
                one("resizePolicy", Kind.LIST, ""),
                one("hostCgroupNamespace", Kind.TRUTH, ""),
                one("restartPolicyRules", Kind.LIST, ""));
    }

    private static void containerPortsItem(Book book) {
        book.place("container.ports.[]",
                one("name", Kind.WORD, t("the name services call it by"), "http", "metrics"),
                one("containerPort", Kind.FIGURE, t("the port it listens on"), "80", "3000", "8080"),
                one("protocol", Kind.CHOICE, "", "TCP", "UDP"),
                one("hostPort", Kind.FIGURE, t("the port of the machine that leads to it")),
                one("hostIP", Kind.WORD, ""));
    }

    private static void containerEnvItem(Book book) {
        book.place("container.env.[]",
                one("name", Kind.WORD, t("its name")),
                one("value", Kind.WORD, t("its value")),
                one("valueFrom", Kind.PARTS, t("taken from a secret or a config")));
    }

    private static void containerEnvItemValuefrom(Book book) {
        book.place("container.env.[].valueFrom",
                one("secretKeyRef", Kind.PARTS, t("one value of a secret")),
                one("configMapKeyRef", Kind.PARTS, t("one value of a config")),
                one("fieldRef", Kind.PARTS, t("something about the pod itself")),
                one("resourceFieldRef", Kind.PARTS, ""),
                one("fileKeyRef", Kind.PARTS, ""));
    }

    private static void containerEnvItemValuefromSecretkeyref(Book book) {
        book.place("container.env.[].valueFrom.secretKeyRef",
                one("name", Kind.WORD, t("the secret")),
                one("key", Kind.WORD, t("which of its values")),
                one("optional", Kind.TRUTH, t("it starts without it too")));
    }

    private static void containerEnvItemValuefromConfigmapkeyref(Book book) {
        book.place("container.env.[].valueFrom.configMapKeyRef",
                one("name", Kind.WORD, t("the config")),
                one("key", Kind.WORD, t("which of its values")),
                one("optional", Kind.TRUTH, t("it starts without it too")));
    }

    private static void containerEnvItemValuefromFieldref(Book book) {
        book.place("container.env.[].valueFrom.fieldRef",
                one("fieldPath", Kind.CHOICE, t("what is asked"),
                        "metadata.name", "metadata.namespace", "status.podIP", "spec.nodeName", "status.hostIP"),
                one("apiVersion", Kind.WORD, ""));
    }

    private static void containerEnvfromItem(Book book) {
        book.place("container.envFrom.[]",
                one("configMapRef", Kind.PARTS, t("all the values of a config")),
                one("secretRef", Kind.PARTS, t("all the values of a secret")),
                one("prefix", Kind.WORD, t("what each name begins with")));
    }

    private static void containerEnvfromItemConfigmapref(Book book) {
        book.place("container.envFrom.[].configMapRef",
                one("name", Kind.WORD, t("the config")),
                one("optional", Kind.TRUTH, t("it starts without it too")));
    }

    private static void containerEnvfromItemSecretref(Book book) {
        book.place("container.envFrom.[].secretRef",
                one("name", Kind.WORD, t("the secret")),
                one("optional", Kind.TRUTH, t("it starts without it too")));
    }

    private static void containerResources(Book book) {
        book.place("container.resources",
                one("limits", Kind.PARTS, t("the most it may take")),
                one("requests", Kind.PARTS, t("what is kept for it")),
                one("claims", Kind.LIST, ""));
    }

    private static void containerVolumemountsItem(Book book) {
        book.place("container.volumeMounts.[]",
                one("name", Kind.WORD, t("which volume")),
                one("mountPath", Kind.WORD, t("the folder it finds it in"), "/data"),
                one("subPath", Kind.WORD, t("only one folder or file of it")),
                one("readOnly", Kind.TRUTH, t("it cannot write there")),
                one("mountPropagation", Kind.CHOICE, "", "None", "HostToContainer", "Bidirectional"),
                one("subPathExpr", Kind.WORD, ""),
                one("recursiveReadOnly", Kind.CHOICE, "", "Disabled", "IfPossible", "Enabled"),
                one("bindMountOptions", Kind.LIST, ""));
    }

    private static void containerSecuritycontext(Book book) {
        book.place("container.securityContext",
                one("runAsUser", Kind.FIGURE, t("the account it runs as"), "1000"),
                one("runAsGroup", Kind.FIGURE, t("the group it runs as"), "1000"),
                one("runAsNonRoot", Kind.TRUTH, t("refused when it is root")),
                one("readOnlyRootFilesystem", Kind.TRUTH, t("it cannot write in its own files")),
                one("allowPrivilegeEscalation", Kind.TRUTH, t("it may gain more rights")),
                one("privileged", Kind.TRUTH, t("every right on the machine")),
                one("capabilities", Kind.PARTS, t("rights of root, one by one")),
                one("seccompProfile", Kind.PARTS, ""),
                one("seLinuxOptions", Kind.PARTS, ""),
                one("appArmorProfile", Kind.PARTS, ""),
                one("procMount", Kind.CHOICE, "", "Default", "Unmasked"),
                one("cgroupOptions", Kind.PARTS, ""),
                one("windowsOptions", Kind.PARTS, ""));
    }

    private static void containerSecuritycontextCapabilities(Book book) {
        book.place("container.securityContext.capabilities",
                one("drop", Kind.LIST, t("those that are taken away"), "ALL"),
                one("add", Kind.LIST, t("those that are given"), "NET_BIND_SERVICE"));
    }

    private static void containerLifecycle(Book book) {
        book.place("container.lifecycle",
                one("preStop", Kind.PARTS, t("done before it is stopped")),
                one("postStart", Kind.PARTS, t("done once it is started")),
                one("stopSignal", Kind.WORD, ""));
    }

    private static void limits(Book book) {
        book.place("limits",
                one("memory", Kind.SIZE, t("memory"), "256Mi", "512Mi", "1Gi"),
                one("cpu", Kind.CORES, t("cores, 500m is half of one"), "100m", "250m", "500m"),
                one("ephemeral-storage", Kind.SIZE, t("room on the disk of the machine"), "1Gi"));
    }

    private static void probe(Book book) {
        book.place("probe",
                one("httpGet", Kind.PARTS, t("asks for a page")),
                one("tcpSocket", Kind.PARTS, t("sees whether the port answers")),
                one("exec", Kind.PARTS, t("runs a command in it")),
                one("grpc", Kind.PARTS, t("asks by grpc")),
                one("initialDelaySeconds", Kind.FIGURE, t("how long before the first question"), "5"),
                one("periodSeconds", Kind.FIGURE, t("how often it is asked"), "10"),
                one("timeoutSeconds", Kind.FIGURE, t("how long it has to answer"), "3"),
                one("failureThreshold", Kind.FIGURE, t("how many failures in a row count"), "3"),
                one("successThreshold", Kind.FIGURE, "", "1"),
                one("terminationGracePeriodSeconds", Kind.FIGURE, "", "30"));
    }

    private static void probeHttpget(Book book) {
        book.place("probe.httpGet",
                one("path", Kind.WORD, t("the page"), "/health", "/healthz", "/ready", "/"),
                one("port", Kind.WORD, t("its port, a number or a name")),
                one("scheme", Kind.CHOICE, "", "HTTP", "HTTPS"),
                one("httpHeaders", Kind.LIST, ""),
                one("host", Kind.WORD, ""),
                one("protocol", Kind.WORD, ""));
    }

    private static void probeTcpsocket(Book book) {
        book.place("probe.tcpSocket",
                one("port", Kind.WORD, t("its port, a number or a name")),
                one("host", Kind.WORD, ""));
    }

    private static void probeExec(Book book) {
        book.place("probe.exec",
                one("command", Kind.LIST, t("the command, one word a line")));
    }

    private static void probeGrpc(Book book) {
        book.place("probe.grpc",
                one("port", Kind.FIGURE, t("its port, a number or a name")),
                one("service", Kind.WORD, ""),
                one("mode", Kind.WORD, ""));
    }

    private static void serviceSpec(Book book) {
        book.place("Service.spec",
                one("selector", Kind.PAIRS, t("the labels of the pods it leads to")),
                one("ports", Kind.LIST, t("its ports, and those they lead to")),
                one("type", Kind.CHOICE, t("where it is reached from"), "ClusterIP", "NodePort", "LoadBalancer", "ExternalName"),
                one("clusterIP", Kind.WORD, t("None gives each pod its own name"), "None"),
                one("externalName", Kind.WORD, t("the name it stands for")),
                one("externalTrafficPolicy", Kind.CHOICE, t("whether the address of the visitor is kept"), "Local", "Cluster"),
                one("internalTrafficPolicy", Kind.CHOICE, "", "Cluster", "Local"),
                one("sessionAffinity", Kind.CHOICE, t("the same visitor always gets the same pod"), "None", "ClientIP"),
                one("loadBalancerIP", Kind.WORD, ""),
                one("loadBalancerClass", Kind.WORD, ""),
                one("loadBalancerSourceRanges", Kind.LIST, t("the only addresses that are let in")),
                one("externalIPs", Kind.LIST, ""),
                one("publishNotReadyAddresses", Kind.TRUTH, ""),
                one("ipFamilyPolicy", Kind.CHOICE, "", "SingleStack", "PreferDualStack", "RequireDualStack"),
                one("ipFamilies", Kind.LIST, ""),
                one("clusterIPs", Kind.LIST, ""),
                one("healthCheckNodePort", Kind.FIGURE, ""),
                one("allocateLoadBalancerNodePorts", Kind.TRUTH, ""),
                one("sessionAffinityConfig", Kind.PARTS, ""),
                one("trafficDistribution", Kind.WORD, ""));
    }

    private static void serviceSpecPortsItem(Book book) {
        book.place("Service.spec.ports.[]",
                one("port", Kind.FIGURE, t("the port it is called on"), "80", "443"),
                one("targetPort", Kind.WORD, t("the port of the pods it leads to"), "http"),
                one("name", Kind.WORD, t("its name"), "http"),
                one("nodePort", Kind.FIGURE, t("the port of each machine that leads to it"), "30080"),
                one("protocol", Kind.CHOICE, "", "TCP", "UDP"),
                one("appProtocol", Kind.WORD, ""));
    }

    private static void ingressSpec(Book book) {
        book.place("Ingress.spec",
                one("ingressClassName", Kind.WORD, t("which proxy looks after it"), "nginx", "traefik"),
                one("rules", Kind.LIST, t("the addresses, and where they lead")),
                one("tls", Kind.LIST, t("the certificates")),
                one("defaultBackend", Kind.PARTS, t("where all the rest goes")));
    }

    private static void ingressSpecRulesItem(Book book) {
        book.place("Ingress.spec.rules.[]",
                one("host", Kind.WORD, t("the address people type")),
                one("http", Kind.PARTS, t("its paths")));
    }

    private static void ingressSpecRulesItemHttp(Book book) {
        book.place("Ingress.spec.rules.[].http",
                one("paths", Kind.LIST, t("its paths, and where each one leads")));
    }

    private static void ingressSpecRulesItemHttpPathsItem(Book book) {
        book.place("Ingress.spec.rules.[].http.paths.[]",
                one("path", Kind.WORD, t("what comes after the address"), "/"),
                one("pathType", Kind.CHOICE, t("that path only, or all that begins with it"), "Prefix", "Exact", "ImplementationSpecific"),
                one("backend", Kind.PARTS, t("the service it leads to")));
    }

    private static void backend(Book book) {
        book.place("backend",
                one("service", Kind.PARTS, t("the service it leads to")),
                one("resource", Kind.PARTS, ""));
    }

    private static void backendService(Book book) {
        book.place("backend.service",
                one("name", Kind.WORD, t("its name")),
                one("port", Kind.PARTS, t("which of its ports")));
    }

    private static void backendServicePort(Book book) {
        book.place("backend.service.port",
                one("number", Kind.FIGURE, t("by its number"), "80"),
                one("name", Kind.WORD, t("by its name"), "http"));
    }

    private static void ingressSpecTlsItem(Book book) {
        book.place("Ingress.spec.tls.[]",
                one("hosts", Kind.LIST, t("the addresses it is for")),
                one("secretName", Kind.WORD, t("the secret it is kept in")));
    }

    private static void claim(Book book) {
        book.place("claim",
                one("accessModes", Kind.LIST, t("who may use it"), "ReadWriteOnce", "ReadWriteMany", "ReadOnlyMany", "ReadWriteOncePod"),
                one("resources", Kind.PARTS, t("the room it asks for")),
                one("storageClassName", Kind.WORD, t("which kind of disk"), "local-path"),
                one("volumeName", Kind.WORD, t("one disk and no other")),
                one("volumeMode", Kind.CHOICE, "", "Filesystem", "Block"),
                one("selector", Kind.PARTS, ""),
                one("dataSource", Kind.PARTS, ""),
                one("dataSourceRef", Kind.PARTS, ""),
                one("volumeAttributesClassName", Kind.WORD, ""));
    }

    private static void claimResources(Book book) {
        book.place("claim.resources",
                one("requests", Kind.PARTS, t("the room it asks for")),
                one("limits", Kind.PARTS, ""));
    }

    private static void claimResourcesRequests(Book book) {
        book.place("claim.resources.requests",
                one("storage", Kind.SIZE, t("room on the disk"), "10Gi", "20Gi", "50Gi"));
    }

    private static void horizontalPodAutoscalerSpec(Book book) {
        book.place("HorizontalPodAutoscaler.spec",
                one("scaleTargetRef", Kind.PARTS, t("whose copies it looks after")),
                one("minReplicas", Kind.FIGURE, t("never fewer than that"), "1", "2"),
                one("maxReplicas", Kind.FIGURE, t("never more than that"), "5", "10"),
                one("metrics", Kind.LIST, t("what it goes by")),
                one("behavior", Kind.PARTS, t("how fast it goes up and down")),
                one("targetCPUUtilizationPercentage", Kind.FIGURE, "", "80"));
    }

    private static void horizontalPodAutoscalerSpecScaletargetref(Book book) {
        book.place("HorizontalPodAutoscaler.spec.scaleTargetRef",
                one("apiVersion", Kind.CHOICE, t("which version of the cluster reads it"), "apps/v1"),
                one("kind", Kind.CHOICE, t("what it is"), "Deployment", "StatefulSet"),
                one("name", Kind.WORD, t("its name")));
    }

    private static void horizontalPodAutoscalerSpecMetricsItem(Book book) {
        book.place("HorizontalPodAutoscaler.spec.metrics.[]",
                one("type", Kind.CHOICE, t("what is measured"), "Resource", "Pods", "External", "ContainerResource", "Object"),
                one("resource", Kind.PARTS, t("memory or cores")),
                one("pods", Kind.PARTS, ""),
                one("external", Kind.PARTS, ""),
                one("containerResource", Kind.PARTS, ""),
                one("object", Kind.PARTS, ""));
    }

    private static void horizontalPodAutoscalerSpecMetricsItemResource(Book book) {
        book.place("HorizontalPodAutoscaler.spec.metrics.[].resource",
                one("name", Kind.CHOICE, t("memory or cores"), "cpu", "memory"),
                one("target", Kind.PARTS, t("what it tries to hold")));
    }

    private static void horizontalPodAutoscalerSpecMetricsItemResourceTarget(Book book) {
        book.place("HorizontalPodAutoscaler.spec.metrics.[].resource.target",
                one("type", Kind.CHOICE, t("a share of what is kept, or an amount"), "Utilization", "AverageValue"),
                one("averageUtilization", Kind.FIGURE, t("in percent of what is kept for them"), "80"),
                one("averageValue", Kind.WORD, ""),
                one("value", Kind.WORD, ""));
    }

    private static void networkPolicySpec(Book book) {
        book.place("NetworkPolicy.spec",
                one("podSelector", Kind.PARTS, t("whom it is about")),
                one("policyTypes", Kind.LIST, t("which way"), "Ingress", "Egress"),
                one("ingress", Kind.LIST, t("who may come in")),
                one("egress", Kind.LIST, t("where they may go")));
    }

    private static void networkPolicySpecIngressItem(Book book) {
        book.place("NetworkPolicy.spec.ingress.[]",
                one("from", Kind.LIST, t("who may come in")),
                one("ports", Kind.LIST, t("by which ports")));
    }

    private static void networkPolicySpecEgressItem(Book book) {
        book.place("NetworkPolicy.spec.egress.[]",
                one("to", Kind.LIST, t("where they may go")),
                one("ports", Kind.LIST, t("by which ports")));
    }

    private static void podDisruptionBudgetSpec(Book book) {
        book.place("PodDisruptionBudget.spec",
                one("minAvailable", Kind.WORD, t("how many always stay"), "1", "50%"),
                one("maxUnavailable", Kind.WORD, t("how many may be missing meanwhile"), "1", "25%"),
                one("selector", Kind.PARTS, t("how it knows its pods")),
                one("unhealthyPodEvictionPolicy", Kind.CHOICE, "", "IfHealthyBudget", "AlwaysAllow"));
    }
}
