package PPSSI.crypto;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

import DisIMS.Utility.DisIMSUtiltities;
import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/** Small encoding / hashing helpers shared by all PPSSI-CDA modules. */
public final class Codec {

    private static final SecureRandom RNG = new SecureRandom();

    private Codec() {
    }

    public static byte[] sha256(byte[]... parts) {
        try {
            // [Technology] SHA-256: one hash function for keys, challenges and attributes
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            for (byte[] p : parts) {
                md.update(p);
            }
            return md.digest();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public static byte[] utf8(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    public static Element hashToZr(Pairing pairing, byte[]... parts) {
        byte[] h = sha256(parts);
        return pairing.getZr().newElementFromHash(h, 0, h.length).getImmutable();
    }

    public static String b64(Element e) {
        return DisIMSUtiltities.encodeElementToString(e);
    }

    public static Element g1(String b64) {
        Pairing p = Curve.pairing();
        return DisIMSUtiltities.decodeStringToElement(b64, p.getG1().newElement());
    }

    public static Element gt(String b64) {
        Pairing p = Curve.pairing();
        return DisIMSUtiltities.decodeStringToElement(b64, p.getGT().newElement());
    }

    public static Element zr(String b64) {
        Pairing p = Curve.pairing();
        return DisIMSUtiltities.decodeStringToElement(b64, p.getZr().newElement());
    }

    public static Element g1FromBytes(byte[] bytes) {
        return Curve.pairing().getG1().newElementFromBytes(bytes).getImmutable();
    }

    public static String hex(byte[] b) {
        return HexFormat.of().formatHex(b);
    }

    public static String randomNonce() {
        byte[] b = new byte[16];
        RNG.nextBytes(b);
        return hex(b);
    }

    public static byte[] randomBytes(int n) {
        byte[] b = new byte[n];
        RNG.nextBytes(b);
        return b;
    }

    public static String b64(byte[] b) {
        return Base64.getEncoder().encodeToString(b);
    }

    public static byte[] unb64(String s) {
        return Base64.getDecoder().decode(s);
    }
}
