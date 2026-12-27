package com.kubo.docker;

import com.kubo.docker.ComposeEdit.Refused;
import com.kubo.docker.ComposeEdit.Why;
import com.kubo.model.docker.ComposeFile.Check;
import com.kubo.model.docker.ComposeFile.Give;
import com.kubo.model.docker.ComposeFile.Log;
import com.kubo.model.docker.ComposeFile.Port;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What is changed in a Compose file, each thing by its name: a port, a volume, a variable, a network, a program that is added. */
public final class ComposePen {

    /** In which order most people write what a service is made of. */
    static final List<String> ORDER = List.of("name", "extends", "image", "build", "platform", "container_name", "hostname", "restart", "profiles",
            "entrypoint", "command", "working_dir", "user", "env_file", "environment", "ports", "expose", "volumes", "tmpfs", "networks",
            "network_mode", "depends_on", "healthcheck", "mem_limit", "cpus", "shm_size", "deploy", "logging", "labels");
    private static final String SERVICES = "services";

    private final YamlPen pen;

    private ComposePen(YamlPen pen) {
        this.pen = pen;
    }

    public static ComposePen of(String text) throws Refused {
        return new ComposePen(YamlPen.of(text).order(ORDER));
    }

    public String text() {
        return pen.text();
    }

    public YamlPen yaml() {
        return pen;
    }

    public boolean has(String service) {
        return pen.map(SERVICES, service);
    }

    public boolean has(String service, String key) {
        return pen.has(SERVICES, service, key);
    }

    private static Object[] path(String service, Object... more) {
        Object[] all = new Object[more.length + 2];
        all[0] = SERVICES;
        all[1] = service;
        System.arraycopy(more, 0, all, 2, more.length);
        return all;
    }

    /** A list or a map that another part of the file gives is not completed here: what is written here would take its place. */
    private void own(String service, String key) throws Refused {
        if (!has(service)) {
            throw new Refused(Why.NO_SERVICE, service);
        }
        if (pen.inherits(key, SERVICES, service)) {
            throw new Refused(Why.SHAPE, key);
        }
    }

    /** A dollar starts a variable for Compose, unless it is doubled: what is typed takes one only when it is written as one. */
    public static String literal(String value) {
        return value.replaceAll("\\$\\{[A-Za-z_][^}]*}", "").indexOf('$') < 0 ? value : value.replace("$", "$$");
    }

    // One value

    public ComposePen set(String service, String key, Object value) throws Refused {
        if (!has(service)) {
            throw new Refused(Why.NO_SERVICE, service);
        }
        pen.set(value, path(service, key));
        return this;
    }

    /** Anything of a service, however deep, in place of what is there. */
    public ComposePen put(String service, Object value, Object... at) throws Refused {
        if (!has(service)) {
            throw new Refused(Why.NO_SERVICE, service);
        }
        if (pen.has(path(service, at)) && !(value instanceof Map) && !(value instanceof List)) {
            pen.set(value, path(service, at));
        } else {
            pen.put(value, path(service, at));
        }
        return this;
    }

    public ComposePen drop(String service, Object... at) throws Refused {
        if (pen.has(path(service, at))) {
            pen.drop(2, path(service, at));
        } else if (at.length > 0 && pen.inherits(String.valueOf(at[0]), SERVICES, service)) {
            throw new Refused(Why.SHAPE, String.valueOf(at[0]));
        }
        return this;
    }

    /** One thing more in a list of a service. */
    public ComposePen add(String service, String key, String item) throws Refused {
        own(service, key);
        pen.add(item, path(service, key));
        return this;
    }

    // Ports

    static String said(Port port) {
        return (port.address().isEmpty() ? "" : port.address() + ":") + (port.port() == 0 ? "" : port.port() + ":") + port.inside()
                + (port.protocol().isEmpty() || port.protocol().equals("tcp") ? "" : "/" + port.protocol());
    }

    /**
     * Opens a port, changes it or closes it.
     *
     * @param was null for one that is not there yet
     * @param now null to close it
     */
    public ComposePen port(String service, Port was, Port now) throws Refused {
        own(service, "ports");
        if (was == null) {
            pen.add(said(now), path(service, "ports"));
            return this;
        }
        int at = pen.at(was.where().line(), path(service, "ports"));
        if (at < 0) {
            throw new Refused(Why.ABSENT, was.raw());
        }
        if (now == null) {
            pen.drop(2, path(service, "ports", at));
            return this;
        }
        if (pen.map(path(service, "ports", at))) {
            field(service, at, "target", now.inside() == 0 ? "" : String.valueOf(now.inside()), true);
            field(service, at, "published", now.port() == 0 ? "" : String.valueOf(now.port()), false);
            field(service, at, "host_ip", now.address(), false);
            field(service, at, "protocol", now.protocol().equals("tcp") && !pen.has(path(service, "ports", at, "protocol")) ? "" : now.protocol(),
                    false);
            return this;
        }
        pen.set(range(was) ? reached(was.raw(), now.address()) : said(now), path(service, "ports", at));
        return this;
    }

    private void field(String service, int at, String key, String value, boolean figure) throws Refused {
        Object[] path = path(service, "ports", at, key);
        if (value.isEmpty()) {
            if (pen.has(path)) {
                pen.drop(3, path);
            }
        } else if (!value.equals(pen.value(path))) {
            pen.set(figure && !pen.has(path) ? Integer.valueOf(value) : value, path);
        }
    }

    /** Several ports on one line. */
    public static boolean range(Port port) {
        return port.raw().matches(".*\\d-\\d+.*");
    }

    /** The same ports for others. */
    private static String reached(String raw, String address) {
        String[] part = raw.split(":");
        String rest = part.length < 3 ? raw : part[part.length - 2] + ":" + part[part.length - 1];
        return (address.isEmpty() ? "" : address + ":") + rest;
    }

    // What it is given

    static String said(Give give) {
        return give.source().isEmpty() ? give.at() : give.source() + ":" + give.at() + (give.readOnly() ? ":ro" : "");
    }

    /**
     * Gives a folder or a volume, changes it or takes it back.
     *
     * @param was null for one that is not there yet
     * @param now null to take it back
     */
    public ComposePen give(String service, Give was, Give now) throws Refused {
        own(service, "volumes");
        if (was == null) {
            pen.add(said(now), path(service, "volumes"));
        } else {
            boolean memory = was.kind().equals("tmpfs") && pen.at(was.where().line(), path(service, "volumes")) < 0;
            int at = pen.at(was.where().line(), path(service, "volumes"));
            if (memory && now == null) {
                return drop(service, "tmpfs");
            }
            if (at < 0) {
                throw new Refused(Why.ABSENT, was.at());
            }
            Object[] its = path(service, "volumes", at);
            if (now == null) {
                pen.drop(2, its);
            } else if (pen.map(its)) {
                part(its, "source", now.source());
                part(its, "target", now.at());
                if (now.readOnly() != was.readOnly()) {
                    Object[] only = java.util.Arrays.copyOf(its, its.length + 1);
                    only[its.length] = "read_only";
                    pen.put(now.readOnly(), only);
                }
            } else {
                String raw = pen.value(its);
                String[] part = raw == null ? new String[0] : raw.split(":");
                // What else is said of it, such as z for SELinux, stays.
                String more = part.length > 2 ? String.join(",", java.util.Arrays.stream(part[2].split(","))
                        .filter(one -> !one.equals("ro") && !one.equals("rw"))
                        .toList()) : "";
                String modes = (now.readOnly() ? "ro" : "") + (now.readOnly() && !more.isEmpty() ? "," : "") + more;
                pen.set(now.source().isEmpty() ? now.at() : now.source() + ":" + now.at() + (modes.isEmpty() ? "" : ":" + modes), its);
            }
        }
        if (now != null && now.named()) {
            volume(now.source());
        }
        return this;
    }

    private void part(Object[] over, String key, String value) throws Refused {
        Object[] path = java.util.Arrays.copyOf(over, over.length + 1);
        path[over.length] = key;
        if (!value.isEmpty() && !value.equals(pen.value(path))) {
            pen.set(value, path);
        }
    }

    /** Names a volume where Compose wants every one of them. */
    public ComposePen volume(String name) throws Refused {
        if (!pen.has("volumes", name)) {
            pen.put(null, "volumes", name);
        }
        return this;
    }

    public ComposePen dropVolume(String name) throws Refused {
        if (pen.has("volumes", name)) {
            pen.drop(0, "volumes", name);
        }
        return this;
    }

    // Variables

    /** @param value as it is written in the file, null to take it out */
    public ComposePen variable(String service, String name, String value) throws Refused {
        own(service, "environment");
        Object[] all = path(service, "environment");
        if (!pen.list(all)) {
            Object[] its = path(service, "environment", name);
            if (value == null) {
                if (pen.has(its)) {
                    pen.drop(2, its);
                }
            } else {
                pen.set(value, its);
            }
            return this;
        }
        for (int i = 0; i < pen.size(all); i++) {
            String said = pen.value(path(service, "environment", i));
            if (said != null && (said.equals(name) || said.startsWith(name + "="))) {
                if (value == null) {
                    pen.drop(2, path(service, "environment", i));
                } else {
                    pen.set(name + "=" + value, path(service, "environment", i));
                }
                return this;
            }
        }
        if (value != null) {
            pen.add(name + "=" + value, all);
        }
        return this;
    }

    /** Another file its variables come from, or one less. */
    public ComposePen variables(String service, String file, boolean on) throws Refused {
        return listed(service, "env_file", file, on);
    }

    /** One word of a list, there or not. */
    public ComposePen listed(String service, String key, String word, boolean on) throws Refused {
        own(service, key);
        Object[] all = path(service, key);
        if (!pen.list(all)) {
            boolean there = word.equals(pen.value(all));
            if (on && !there) {
                pen.add(word, all);
            } else if (!on && there) {
                pen.drop(2, all);
            }
            return this;
        }
        for (int i = 0; i < pen.size(all); i++) {
            if (word.equals(pen.value(path(service, key, i)))) {
                if (!on) {
                    pen.drop(2, path(service, key, i));
                }
                return this;
            }
        }
        if (on) {
            pen.add(word, all);
        }
        return this;
    }

    // Networks

    /** Puts a service on a network of the file, or takes it off. One that names none is on the usual one of the stack. */
    public ComposePen plug(String service, String network, boolean on) throws Refused {
        own(service, "networks");
        Object[] all = path(service, "networks");
        if (!pen.has(all)) {
            if (on && !network.equals("default")) {
                pen.put(List.of("default", network), all);
            } else if (!on && network.equals("default")) {
                throw new Refused(Why.SHAPE, "networks");
            }
        } else if (pen.map(all)) {
            Object[] its = path(service, "networks", network);
            if (on && !pen.has(its)) {
                pen.put(null, its);
            } else if (!on && pen.has(its)) {
                if (pen.size(all) == 1) {
                    throw new Refused(Why.SHAPE, "networks");
                }
                pen.drop(3, its);
            }
        } else {
            if (!on && pen.size(all) == 1) {
                throw new Refused(Why.SHAPE, "networks");
            }
            listed(service, "networks", network, on);
            if (pen.size(all) == 1 && "default".equals(pen.value(path(service, "networks", 0)))) {
                pen.drop(2, all);
            }
        }
        if (on && !network.equals("default") && !pen.has("networks", network)) {
            pen.put(null, "networks", network);
        }
        return this;
    }

    /** @param closed nobody outside is reached from it; {@code outside} one that is there already, which this file does not make */
    public ComposePen network(String name, boolean closed, boolean outside) throws Refused {
        Map<String, Object> its = new LinkedHashMap<>();
        if (outside) {
            its.put("external", true);
        } else if (closed) {
            its.put("internal", true);
        }
        if (!pen.has("networks", name) || pen.size("networks", name) == 0) {
            pen.put(its.isEmpty() ? null : its, "networks", name);
            return this;
        }
        flag(outside, "external", name);
        flag(closed && !outside, "internal", name);
        return this;
    }

    private void flag(boolean on, String key, String network) throws Refused {
        if (on && !"true".equals(pen.value("networks", network, key))) {
            pen.put(true, "networks", network, key);
        } else if (!on && pen.has("networks", network, key)) {
            if (pen.size("networks", network) == 1) {
                pen.put(null, "networks", network);
            } else {
                pen.drop(2, "networks", network, key);
            }
        }
    }

    /** Takes a network out of the file, and everybody off it. */
    public ComposePen dropNetwork(String name) throws Refused {
        for (String service : pen.keys(SERVICES)) {
            Object[] all = path(service, "networks");
            boolean there = pen.map(all) ? pen.has(path(service, "networks", name)) : found(all, name) >= 0;
            if (there && pen.size(all) == 1) {
                pen.drop(2, all);
            } else if (there) {
                plug(service, name, false);
            }
        }
        if (pen.has("networks", name)) {
            pen.drop(0, "networks", name);
        }
        return this;
    }

    private int found(Object[] list, String word) {
        for (int i = 0; i < pen.size(list); i++) {
            Object[] its = java.util.Arrays.copyOf(list, list.length + 1);
            its[list.length] = i;
            if (word.equals(pen.value(its))) {
                return i;
            }
        }
        return -1;
    }

    // Who waits for whom

    /** @param how service_started, service_healthy or service_completed_successfully; null for one that is no longer waited for */
    public ComposePen needs(String service, String other, String how) throws Refused {
        own(service, "depends_on");
        Object[] all = path(service, "depends_on");
        Object[] its = path(service, "depends_on", other);
        if (how == null) {
            if (pen.map(all) && pen.has(its)) {
                pen.drop(2, its);
            } else if (pen.list(all)) {
                listed(service, "depends_on", other, false);
            }
            return this;
        }
        if (how.equals("service_started") && !pen.map(all)) {
            return listed(service, "depends_on", other, true);
        }
        if (pen.list(all)) {
            // Once one of them is waited for in another way, all are told how.
            Map<String, Object> told = new LinkedHashMap<>();
            for (int i = 0; i < pen.size(all); i++) {
                told.put(pen.value(path(service, "depends_on", i)), Map.of("condition", "service_started"));
            }
            told.put(other, Map.of("condition", how));
            pen.put(told, all);
        } else if (pen.has(path(service, "depends_on", other, "condition"))) {
            pen.set(how, path(service, "depends_on", other, "condition"));
        } else {
            pen.put(Map.of("condition", how), its);
        }
        return this;
    }

    // Limits, and what becomes of it

    /** @param memory in bytes; 0 is no limit, for both */
    public ComposePen limit(String service, long memory, double cores) throws Refused {
        if (!has(service)) {
            throw new Refused(Why.NO_SERVICE, service);
        }
        Object[] deep = path(service, "deploy", "resources", "limits");
        boolean deployed = pen.map(deep);
        one(service, deployed, "memory", "mem_limit", memory == 0 ? null : Recipe.bytes(memory));
        one(service, deployed, "cpus", "cpus", cores == 0 ? null : deployed ? Recipe.figure(cores) : (Object) (cores == Math.rint(cores)
                ? (Object) (long) cores : (Object) cores));
        if (memory == 0 && has(service, "memswap_limit")) {
            pen.drop(2, path(service, "memswap_limit"));
        }
        return this;
    }

    private void one(String service, boolean deployed, String name, String own, Object value) throws Refused {
        Object[] deep = path(service, "deploy", "resources", "limits", name);
        Object[] its = pen.has(deep) || deployed && !has(service, own) ? deep : path(service, own);
        if (value == null) {
            if (pen.has(its)) {
                pen.drop(2, its);
            }
        } else if (!String.valueOf(value).equals(pen.value(its))) {
            pen.set(value, its);
        }
    }

    /** @param policy no, always, unless-stopped or on-failure */
    public ComposePen comes(String service, String policy) throws Refused {
        return set(service, "restart", policy);
    }

    /** @param log null for what Docker does by itself */
    public ComposePen log(String service, Log log) throws Refused {
        if (!has(service)) {
            throw new Refused(Why.NO_SERVICE, service);
        }
        if (log == null || log.driver().isEmpty() && log.most().isEmpty()) {
            return drop(service, "logging");
        }
        Map<String, Object> its = new LinkedHashMap<>();
        its.put("driver", log.driver().isEmpty() ? "json-file" : log.driver());
        if (!log.most().isEmpty()) {
            Map<String, Object> options = new LinkedHashMap<>();
            options.put("max-size", log.most());
            options.put("max-file", log.files().isEmpty() ? "3" : log.files());
            its.put("options", options);
        }
        boolean sized = !log.most().isEmpty() && pen.map(path(service, "logging", "options")) && its.get("driver")
                .equals(pen.has(path(service, "logging", "driver")) ? pen.value(path(service, "logging", "driver")) : "json-file");
        if (sized) {
            // What else is said of it stays.
            pen.set(log.most(), path(service, "logging", "options", "max-size"));
            pen.set(log.files().isEmpty() ? "3" : log.files(), path(service, "logging", "options", "max-file"));
        } else {
            pen.put(its, path(service, "logging"));
        }
        return this;
    }

    /** @param check null for what its image does by itself */
    public ComposePen check(String service, Check check) throws Refused {
        if (!has(service)) {
            throw new Refused(Why.NO_SERVICE, service);
        }
        if (check == null) {
            return drop(service, "healthcheck");
        }
        if (check.off()) {
            pen.put(Map.of("disable", true), path(service, "healthcheck"));
            return this;
        }
        if (!pen.map(path(service, "healthcheck")) || pen.has(path(service, "healthcheck", "disable"))) {
            Map<String, Object> its = new LinkedHashMap<>();
            its.put("test", literal(check.test()));
            its.put("interval", check.every().isEmpty() ? "30s" : check.every());
            its.put("timeout", "5s");
            its.put("retries", check.retries() == 0 ? 3 : check.retries());
            if (!check.start().isEmpty()) {
                its.put("start_period", check.start());
            }
            pen.put(its, path(service, "healthcheck"));
            return this;
        }
        if (!check.test().equals(ComposeRead.of(text(), Map.of()).service(service).check() == null ? ""
                : ComposeRead.of(text(), Map.of()).service(service).check().test())) {
            pen.put(literal(check.test()), path(service, "healthcheck", "test"));
        }
        if (!check.every().isEmpty()) {
            pen.set(check.every(), path(service, "healthcheck", "interval"));
        }
        if (check.retries() > 0) {
            pen.set(pen.has(path(service, "healthcheck", "retries")) ? (Object) String.valueOf(check.retries()) : (Object) check.retries(),
                    path(service, "healthcheck", "retries"));
        }
        if (!check.start().isEmpty()) {
            pen.set(check.start(), path(service, "healthcheck", "start_period"));
        }
        return this;
    }

    // Services

    /** Adds a program to the file, after the others. */
    public ComposePen service(String name, Map<String, Object> its) throws Refused {
        if (pen.has(SERVICES, name)) {
            throw new Refused(Why.SHAPE, name);
        }
        pen.put(its, SERVICES, name);
        return this;
    }

    /** Takes a program out of the file, and out of what the others wait for. What it kept stays on the server. */
    public ComposePen dropService(String name) throws Refused {
        for (String other : pen.keys(SERVICES)) {
            if (!other.equals(name) && has(other, "depends_on")) {
                needs(other, name, null);
            }
        }
        if (!pen.has(SERVICES, name)) {
            throw new Refused(Why.NO_SERVICE, name);
        }
        pen.drop(1, SERVICES, name);
        return this;
    }
}
