package com.kubo.keys;

import com.kubo.keys.KeyMaker.Buffer;

import java.math.BigInteger;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.interfaces.ECPrivateKey;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.EdECPrivateKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;

/** A key as an agent takes it: its kind, its numbers, its name. */
final class KeyHandover {

    private KeyHandover() {
    }

    static byte[] body(KeyPair pair, String comment) throws GeneralSecurityException {
        Buffer out = new Buffer();
        if (pair.getPrivate() instanceof EdECPrivateKey key) {
            byte[] x509 = pair.getPublic().getEncoded();
            byte[] its = Arrays.copyOfRange(x509, x509.length - 32, x509.length);
            byte[] seed = key.getBytes().orElseThrow(() -> new GeneralSecurityException("The Ed25519 key has no seed"));
            byte[] both = Arrays.copyOf(seed, 64);
            System.arraycopy(its, 0, both, 32, 32);
            out.string("ssh-ed25519");
            out.string(its);
            out.string(both);
            Arrays.fill(both, (byte) 0);
        } else if (pair.getPrivate() instanceof RSAPrivateKey key && pair.getPublic() instanceof RSAPublicKey its) {
            BigInteger p = key instanceof RSAPrivateCrtKey whole ? whole.getPrimeP() : prime(key.getModulus(), its.getPublicExponent(),
                    key.getPrivateExponent());
            BigInteger q = key.getModulus().divide(p);
            out.string("ssh-rsa");
            for (BigInteger one : new BigInteger[]{key.getModulus(), its.getPublicExponent(), key.getPrivateExponent(), q.modInverse(p), p, q}) {
                out.mpint(one);
            }
        } else if (pair.getPrivate() instanceof ECPrivateKey key && pair.getPublic() instanceof ECPublicKey its) {
            int bits = its.getParams().getCurve().getField().getFieldSize();
            if (bits != 256 && bits != 384 && bits != 521) {
                throw new GeneralSecurityException("No agent takes this curve");
            }
            int wide = (bits + 7) / 8;
            byte[] point = new byte[1 + 2 * wide];
            point[0] = 4;
            put(its.getW().getAffineX(), point, 1, wide);
            put(its.getW().getAffineY(), point, 1 + wide, wide);
            out.string("ecdsa-sha2-nistp" + bits);
            out.string("nistp" + bits);
            out.string(point);
            out.mpint(key.getS());
        } else {
            throw new GeneralSecurityException("No agent takes this kind of key");
        }
        out.string(comment);
        return out.bytes();
    }

    private static void put(BigInteger value, byte[] to, int from, int wide) {
        byte[] its = value.toByteArray();
        int length = Math.min(its.length, wide);
        System.arraycopy(its, its.length - length, to, from + wide - length, length);
    }

    /** One of the two primes of an RSA key that was read without them. */
    private static BigInteger prime(BigInteger n, BigInteger e, BigInteger d) throws GeneralSecurityException {
        BigInteger one = BigInteger.ONE;
        BigInteger last = n.subtract(one);
        BigInteger even = d.multiply(e).subtract(one);
        int halves = even.getLowestSetBit();
        BigInteger odd = even.shiftRight(halves);
        for (int g = 2; g < 200; g++) {
            BigInteger x = BigInteger.valueOf(g).modPow(odd, n);
            for (int i = 0; i < halves && !x.equals(one) && !x.equals(last); i++) {
                BigInteger next = x.multiply(x).mod(n);
                if (next.equals(one)) {
                    return x.subtract(one).gcd(n).max(n.divide(x.subtract(one).gcd(n)));
                }
                x = next;
            }
        }
        throw new GeneralSecurityException("Not an RSA key");
    }
}
