package com.kubo.databases.mongo;

import static com.kubo.i18n.Words.t;

import java.io.IOException;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.Normalizer;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** How somebody signs in without their password going on the line, and how the server proves that it knows it too. */
final class Scram {

    private final String hash;
    private final String user;
    private final byte[] password;
    private final String own;
    private String first;
    private byte[] proof;

    /** @param strong the newer of the two ways MongoDB knows */
    Scram(boolean strong, String user, char[] password) {
        this.hash = strong ? "SHA-256" : "SHA-1";
        this.user = user;
        byte[] raw = new byte[24];
        new SecureRandom().nextBytes(raw);
        own = Base64.getEncoder().encodeToString(raw);
        String plain = CharBuffer.wrap(password).toString();
        this.password = strong ? Normalizer.normalize(plain, Normalizer.Form.NFKC).getBytes(StandardCharsets.UTF_8) : digested(user, plain);
    }

    String way() {
        return "SCRAM-" + hash;
    }

    private static byte[] digested(String user, String plain) {
        try {
            byte[] all = MessageDigest.getInstance("MD5").digest((user + ":mongo:" + plain).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(all).getBytes(StandardCharsets.UTF_8);
        } catch (GeneralSecurityException never) {
            throw new IllegalStateException(never);
        }
    }

    byte[] begins() {
        first = "n=" + user.replace("=", "=3D").replace(",", "=2C") + ",r=" + own;
        return ("n,," + first).getBytes(StandardCharsets.UTF_8);
    }

    /** @param said what the server answered to the first word */
    byte[] answers(byte[] said) throws IOException {
        String its = new String(said, StandardCharsets.UTF_8);
        Map<Character, String> parts = parts(its);
        String both = parts.getOrDefault('r', "");
        int times = Integer.parseInt(parts.getOrDefault('i', "0"));
        if (!both.startsWith(own) || times < 4096 || times > 1_000_000) {
            throw new IOException(t("not a MongoDB on the other end"));
        }
        try {
            byte[] salted = salted(Base64.getDecoder().decode(parts.get('s')), times);
            byte[] client = hmac(salted, "Client Key");
            String last = "c=biws,r=" + both;
            String all = first + "," + its + "," + last;
            byte[] signed = hmac(MessageDigest.getInstance(hash).digest(client), all);
            for (int i = 0; i < client.length; i++) {
                client[i] ^= signed[i];
            }
            proof = hmac(hmac(salted, "Server Key"), all);
            Arrays.fill(salted, (byte) 0);
            return (last + ",p=" + Base64.getEncoder().encodeToString(client)).getBytes(StandardCharsets.UTF_8);
        } catch (GeneralSecurityException never) {
            throw new IOException(never);
        } finally {
            Arrays.fill(password, (byte) 0);
        }
    }

    /** Whether the other end knows the password too. */
    boolean proves(byte[] said) {
        String its = parts(new String(said, StandardCharsets.UTF_8)).get('v');
        return its != null && MessageDigest.isEqual(Base64.getDecoder().decode(its), proof);
    }

    private byte[] salted(byte[] salt, int times) throws GeneralSecurityException {
        Mac mac = mac(password);
        mac.update(salt);
        byte[] each = mac.doFinal(new byte[] {0, 0, 0, 1});
        byte[] all = each.clone();
        for (int i = 1; i < times; i++) {
            each = mac.doFinal(each);
            for (int at = 0; at < all.length; at++) {
                all[at] ^= each[at];
            }
        }
        return all;
    }

    private Mac mac(byte[] key) throws GeneralSecurityException {
        String name = "Hmac" + hash.replace("-", "");
        Mac mac = Mac.getInstance(name);
        mac.init(new SecretKeySpec(key.length == 0 ? new byte[1] : key, name));
        return mac;
    }

    private byte[] hmac(byte[] key, String words) throws GeneralSecurityException {
        return mac(key).doFinal(words.getBytes(StandardCharsets.UTF_8));
    }

    private static Map<Character, String> parts(String said) {
        Map<Character, String> all = new HashMap<>();
        for (String one : said.split(",")) {
            if (one.length() > 2 && one.charAt(1) == '=') {
                all.put(one.charAt(0), one.substring(2));
            }
        }
        return all;
    }
}
