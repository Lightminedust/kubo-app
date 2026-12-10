package com.kubo.conf;

import com.kubo.conf.ConfReading.Builder;
import com.kubo.conf.ConfReading.DoorKind;
import com.kubo.conf.ConfReading.Fix;
import com.kubo.conf.ConfReading.Kind;
import com.kubo.conf.ConfReading.Level;
import com.kubo.conf.ConfReading.LinkKind;
import com.kubo.conf.ConfReading.Setting;
import com.kubo.conf.ConfReading.Sign;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A WireGuard interface as wg-quick reads it: one [Interface], then a [Peer] for each machine it talks to, each
 * owning the addresses it lets in. The peer a comment above it names, the addresses two peers both claim (the later
 * one takes them), a peer that takes every address, and SaveConfig, which writes over this file when it stops.
 */
final class WireguardRead {

    private WireguardRead() {
    }

    /** A peer as written. */
    record Peer(String name, String key, int line, int block, List<String> allowed, String endpoint, int allowedLine) {
    }

    static void read(Builder b) {
        List<Setting> all = UnitRead.settings(b);
        b.settings.addAll(all);
        String iface = b.name.endsWith(".conf") ? b.name.substring(0, b.name.length() - 5) : b.name;

        boolean privateKey = false;
        boolean setsKeyLater = false;
        int interfaceLine = 0;
        String listenPort = "";
        int listenLine = 0;
        List<String> addresses = new ArrayList<>();
        List<Peer> peers = new ArrayList<>();
        int blockIndex = -1;
        for (int k = 0; k < b.blocks.size(); k++) {
            ConfReading.Block block = b.blocks.get(k);
            if (block.label().equalsIgnoreCase("Interface") && interfaceLine == 0) {
                interfaceLine = block.line();
            }
        }
        Map<Integer, Integer> blockOfLine = new LinkedHashMap<>();
        for (int k = 0; k < b.blocks.size(); k++) {
            ConfReading.Block block = b.blocks.get(k);
            for (int line = block.line(); line <= block.end(); line++) {
                blockOfLine.put(line, k);
            }
        }
        Map<Integer, Peer> byBlock = new LinkedHashMap<>();
        for (Setting s : all) {
            String key = s.key();
            String value = s.value();
            blockIndex = blockOfLine.getOrDefault(s.line(), -1);
            if (s.block().equalsIgnoreCase("Interface")) {
                switch (key) {
                    case "PrivateKey" -> privateKey = !value.isBlank();
                    case "ListenPort" -> {
                        listenPort = value;
                        listenLine = s.line();
                        b.say(s.line(), Sign.DOOR, "udp " + value);
                    }
                    case "Address" -> {
                        for (String one : value.split("\\s*,\\s*")) {
                            if (!one.isBlank()) {
                                addresses.add(one.strip());
                                b.link(LinkKind.NETWORK, one.strip(), "interface", s.line(), blockIndex, "");
                            }
                        }
                        b.say(s.line(), Sign.NETWORK, value);
                    }
                    case "PreUp", "PostUp", "PreDown", "PostDown" -> {
                        if (value.matches(".*\\bwg\\s+set\\b.*private-key.*")) {
                            setsKeyLater = true;
                        }
                        String program = value.strip().split("[\\s;]+")[0];
                        if (!program.isEmpty()) {
                            b.link(LinkKind.PROGRAM, program, key, s.line(), blockIndex, "");
                        }
                        b.say(s.line(), Sign.PROGRAM, value);
                    }
                    case "SaveConfig" -> {
                        if (value.equalsIgnoreCase("true")) {
                            String line = b.line(s.line());
                            b.find(Kind.SAVE_CONFIG, Level.WARN, s.line(), "SaveConfig",
                                    new Fix("false", ConfReading.replaceLine(s.line(),
                                            line.replaceFirst("(?i)(SaveConfig\\s*=\\s*)\\S+", "$1false"))));
                        }
                        b.sign(s.line(), Sign.SETTING);
                    }
                    case "DNS", "MTU", "Table", "FwMark" -> b.say(s.line(), Sign.SETTING, value);
                    default -> b.sign(s.line(), Sign.SETTING);
                }
                continue;
            }
            if (!s.block().equalsIgnoreCase("Peer")) {
                continue;
            }
            Peer peer = byBlock.get(blockIndex);
            if (peer == null) {
                ConfReading.Block block = blockIndex >= 0 ? b.blocks.get(blockIndex) : null;
                int line = block == null ? s.line() : block.line();
                peer = new Peer(nameAbove(b, line), "", line, blockIndex, new ArrayList<>(), "", 0);
                byBlock.put(blockIndex, peer);
                peers.add(peer);
            }
            switch (key) {
                case "PublicKey" -> {
                    peer = new Peer(peer.name(), value, peer.line(), peer.block(), peer.allowed(), peer.endpoint(),
                            peer.allowedLine());
                    replace(peers, byBlock, blockIndex, peer);
                    b.say(s.line(), Sign.PEER, (peer.name().isEmpty() ? "" : peer.name() + "  ") + shortKey(value));
                }
                case "AllowedIPs" -> {
                    for (String one : value.split("\\s*,\\s*")) {
                        if (!one.isBlank()) {
                            peer.allowed().add(one.strip());
                        }
                    }
                    peer = new Peer(peer.name(), peer.key(), peer.line(), peer.block(), peer.allowed(),
                            peer.endpoint(), peer.allowedLine() == 0 ? s.line() : peer.allowedLine());
                    replace(peers, byBlock, blockIndex, peer);
                    b.say(s.line(), Sign.NETWORK, value);
                }
                case "Endpoint" -> {
                    peer = new Peer(peer.name(), peer.key(), peer.line(), peer.block(), peer.allowed(), value,
                            peer.allowedLine());
                    replace(peers, byBlock, blockIndex, peer);
                    b.say(s.line(), Sign.FORWARD, value);
                }
                case "PresharedKey" -> b.sign(s.line(), Sign.SECRET);
                default -> b.sign(s.line(), Sign.SETTING);
            }
        }

        if (interfaceLine > 0 && !privateKey && !setsKeyLater) {
            b.find(Kind.NO_PRIVATE_KEY, Level.RISK, interfaceLine, "PrivateKey");
        }
        Map<String, Peer> keys = new LinkedHashMap<>();
        Map<String, Peer> owners = new LinkedHashMap<>();
        for (Peer peer : peers) {
            String label = label(peer);
            if (!peer.key().isEmpty()) {
                Peer before = keys.get(peer.key());
                if (before != null) {
                    b.find(Kind.SAME_PEER, Level.RISK, peer.line(), label, label(before), before.line(), null);
                } else {
                    keys.put(peer.key(), peer);
                }
                b.link(LinkKind.PEER, peer.key(), peer.name(), peer.line(), peer.block(), "");
            }
            if (!peer.endpoint().isEmpty()) {
                b.link(LinkKind.ADDRESS, peer.endpoint(), "udp", peer.line(), peer.block(), label);
            }
            for (String cidr : peer.allowed()) {
                b.link(LinkKind.NETWORK, cidr, "allowed", peer.allowedLine() == 0 ? peer.line() : peer.allowedLine(),
                        peer.block(), label);
                String normal = normal(cidr);
                Peer before = owners.get(normal);
                if (before != null && before != peer) {
                    b.find(Kind.OVERLAP, Level.WARN, peer.allowedLine(), cidr, label(before), before.allowedLine(),
                            null);
                }
                owners.put(normal, peer);
                if (normal.equals("0.0.0.0/0") || normal.equals("::/0")) {
                    b.find(Kind.ALL_TRAFFIC, Level.WARN, peer.allowedLine(), label, cidr, 0, null);
                    b.verbs.add("routes all traffic");
                }
            }
        }

        List<String> door = new ArrayList<>();
        if (listenPort.matches("\\d+")) {
            door.add("udp:*:" + listenPort);
        }
        if (interfaceLine > 0) {
            b.doors.add(new ConfReading.Door(DoorKind.PORT, iface, listenPort.isEmpty() ? "udp · random"
                    : "udp " + listenPort, listenLine == 0 ? interfaceLine : listenLine, -1, door));
        }
        b.verbs.add("joins a private network");
        b.fact("interface", iface);
        b.fact("address", String.join("  ", addresses));
        b.fact("port", listenPort.isEmpty() ? "" : "udp " + listenPort);
        b.fact("peers", peers.isEmpty() ? "" : peers.size() + "  " + String.join("  ",
                peers.stream().map(WireguardRead::label).limit(4).toList()));
    }

    private static void replace(List<Peer> peers, Map<Integer, Peer> byBlock, int block, Peer peer) {
        Peer old = byBlock.put(block, peer);
        int at = peers.indexOf(old);
        if (at >= 0) {
            peers.set(at, peer);
        }
    }

    /** What a peer is called: the comment just above its [Peer], or the start of its key. */
    static String label(Peer peer) {
        if (!peer.name().isEmpty()) {
            return peer.name();
        }
        return peer.key().isEmpty() ? "peer " + peer.line() : shortKey(peer.key());
    }

    static String shortKey(String key) {
        return key.length() > 8 ? key.substring(0, 8) + "…" : key;
    }

    /** The comment right above a [Peer], or a "# Name = x" line inside, as wg tools write it. */
    private static String nameAbove(Builder b, int line) {
        for (int k = line + 1; k <= b.lines.length; k++) {
            String inside = b.line(k).strip();
            if (inside.startsWith("[")) {
                break;
            }
            if (inside.matches("(?i)#\\s*(Name|FriendlyName)\\s*=.*")) {
                return inside.substring(inside.indexOf('=') + 1).strip();
            }
        }
        if (line > 1) {
            String above = b.line(line - 1).strip();
            if (above.startsWith("#")) {
                String name = above.replaceFirst("^#+\\s*", "").strip();
                if (!name.isEmpty() && name.length() <= 40 && !name.contains("=")) {
                    return name;
                }
            }
        }
        return "";
    }

    /** A range written the way WireGuard keeps it, so that two ways of writing one range are seen as one. */
    static String normal(String cidr) {
        String c = cidr.strip().toLowerCase();
        if (!c.contains("/")) {
            c = c + (c.contains(":") ? "/128" : "/32");
        }
        return c;
    }
}
