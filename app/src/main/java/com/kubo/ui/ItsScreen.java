package com.kubo.ui;

import static com.kubo.i18n.Words.t;

import com.kubo.databases.DbCommands;

import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The screen that tells the most about a program met on another one: the databases from the port 5432 or the service
 * postgresql, the containers from docker or k3s. The network, the services and the servers all ask it, so the same
 * program leads to the same place from everywhere.
 *
 * @param key  the screen, as {@link com.kubo.session.Server#openScreen} takes it
 * @param word what the button says
 */
public record ItsScreen(String key, String word) {

    private static final Pattern POSTGRES = Pattern.compile("postgres(ql)?(@.*|-[0-9.]+)?|postmaster");
    private static final Pattern MYSQL = Pattern.compile("mysqld?(@.*)?|mariadbd?(@.*)?");
    private static final Pattern REDIS = Pattern.compile("(redis|valkey)(-server)?(@.*)?");
    private static final Pattern DOCKER = Pattern.compile("dockerd?|docker-proxy");
    private static final Pattern KUBERNETES = Pattern.compile(
            "k3s(-agent|-server)?|kubelet|kubelite|kube-(apiserver|proxy|scheduler|controller-manager|controller)"
                    + "|(snap\\.)?microk8s.*");
    private static final Pattern MACHINES = Pattern.compile(
            "libvirtd|virt(qemu|networkd|proxy)d?|qemu-.*|kvm|pve(daemon|proxy|statd|scheduler)|pve-cluster");

    /**
     * @param program the name of a process or of a systemd unit, with or without ".service"
     */
    public static Optional<ItsScreen> of(String program) {
        String name = program.toLowerCase(Locale.ROOT).replaceFirst("\\.(service|socket)$", "");
        if (POSTGRES.matcher(name).matches()) {
            return databases("postgres");
        }
        if (MYSQL.matcher(name).matches()) {
            return databases("mysql");
        }
        if (REDIS.matcher(name).matches()) {
            return databases("redis");
        }
        if (DOCKER.matcher(name).matches()) {
            return Optional.of(new ItsScreen("docker", "docker"));
        }
        if (KUBERNETES.matcher(name).matches()) {
            return Optional.of(new ItsScreen("kubernetes", "kubernetes"));
        }
        if (MACHINES.matcher(name).matches()) {
            return Optional.of(new ItsScreen("machines", t("machines")));
        }
        return Optional.empty();
    }

    /** The screen of a container: the databases when its image is one of theirs, docker otherwise. */
    public static ItsScreen of(String container, String image) {
        boolean database = DbCommands.engineOf(image) != null
                || image.substring(image.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT).matches("redis(:.*)?");
        return database ? databases(container).orElseThrow() : new ItsScreen("docker", "docker");
    }

    /** The button's words: "open databases". */
    public String verb() {
        return t("open {0}", word);
    }

    private static Optional<ItsScreen> databases(String wanted) {
        return Optional.of(new ItsScreen("databases:" + wanted, t("databases")));
    }
}
