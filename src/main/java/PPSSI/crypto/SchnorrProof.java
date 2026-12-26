package PPSSI.crypto;

import org.json.JSONObject;

import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/**
 * Non-interactive Schnorr proof of knowledge of beta such that pk = g^beta,
 * bound to a message (Fiat-Shamir). Used for
 *  - proof of possession of the holder key when a credential is requested, and
 *  - authorising a holder's "lost certificate" report in the revocation registry.
 */
public final class SchnorrProof {

    private final Element R;
    private final Element z;

    private SchnorrProof(Element R, Element z) {
        this.R = R.getImmutable();
        this.z = z.getImmutable();
    }

    public static SchnorrProof prove(Element g, Element beta, String message) {
        Pairing p = Curve.pairing();
        Element pk = g.powZn(beta).getImmutable();
        // [Technique] Zero-knowledge proof: Schnorr proof, shows that the prover knows beta but never reveals it
        Element r = p.getZr().newRandomElement().getImmutable();
        Element R = g.powZn(r).getImmutable();
        Element c = challenge(g, pk, R, message);
        Element z = r.add(c.mulZn(beta)).getImmutable();
        return new SchnorrProof(R, z);
    }

    public boolean verify(Element g, Element pk, String message) {
        Element c = challenge(g, pk, R, message);
        // [Technique] Zero-knowledge proof: accept only when the answer matches the public key, g^z = R * pk^c
        return g.powZn(z).isEqual(R.mul(pk.powZn(c)));
    }

    private static Element challenge(Element g, Element pk, Element R, String message) {
        return Codec.hashToZr(Curve.pairing(), Codec.utf8("ppssi-cda/schnorr/v1"), g.toBytes(), pk.toBytes(),
                R.toBytes(), Codec.utf8(message));
    }

    public JSONObject toJSON() {
        return new JSONObject().put("R", Codec.b64(R)).put("z", Codec.b64(z));
    }

    public static SchnorrProof fromJSON(JSONObject o) {
        return new SchnorrProof(Codec.g1(o.getString("R")), Codec.zr(o.getString("z")));
    }

    public byte[] toBytes() {
        return Codec.utf8(toJSON().toString());
    }

    public static SchnorrProof fromBytes(byte[] b) {
        return fromJSON(new JSONObject(new String(b, java.nio.charset.StandardCharsets.UTF_8)));
    }
}
