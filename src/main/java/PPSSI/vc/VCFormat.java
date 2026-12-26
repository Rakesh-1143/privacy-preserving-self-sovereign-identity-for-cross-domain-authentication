package PPSSI.vc;

import java.util.List;

import org.json.JSONArray;
import org.json.JSONObject;

import DisIMS.Utility.DisIMSUtiltities;
import PPSSI.crypto.Codec;
import PPSSI.crypto.Curve;
import it.unisa.dia.gas.jpbc.Element;

/**
 * Constants and helpers for the W3C Verifiable Credentials Data Model (v1.1) envelope
 * that carries DisIMS credentials and presentations between organisations.
 */
public final class VCFormat {

    public static final String VC_CONTEXT = "https://www.w3.org/2018/credentials/v1";
    /** Inline JSON-LD context, so no made-up context URL is needed. */
    public static final JSONObject PPSSI_CONTEXT = new JSONObject().put("@vocab", "urn:ppssi-cda:vocab#");

    public static final String CREDENTIAL_PROOF_TYPE = "DisIMSAnonymousCredential2026";
    public static final String PRESENTATION_PROOF_TYPE = "DisIMSSelectiveDisclosureProof2026";
    public static final String BINDING_PROOF_TYPE = "PPSSIPresentationBinding2026";
    public static final String STATUS_TYPE = "PPSSIRevocationRegistry2026";

    /** Signed meta-attributes that every PPSSI-CDA credential carries. */
    public static final String ATTR_TYPE = "_type";
    public static final String ATTR_EXPIRY = "_expiry";

    private VCFormat() {
    }

    public static JSONArray contexts() {
        return new JSONArray().put(VC_CONTEXT).put(PPSSI_CONTEXT);
    }

    /**
     * Encodes one attribute as a DisIMS Zr element. The credential type and the attribute
     * name are hashed together with the value, so "degree=B.Tech" in a DegreeCredential
     * can never be passed off as a different attribute or credential type.
     */
    public static Element encodeAttribute(String credentialType, String name, String value) {
        // [Algorithm P4.5] Credential Issuance: hash each attribute with its type and name, so a value cannot move to another field, a_i = H(type, name, value)
        String canonical = new JSONArray(List.of("ppssi-cda/v1", credentialType, name, value)).toString();
        return DisIMSUtiltities.generateZrFromHashOfAttribute(canonical, Curve.pairing());
    }

    /** Presentation context bound into the DisIMS Fiat-Shamir hash (anti-replay). */
    public static byte[] presentationContext(String verifierDid, String nonce) {
        // [Technique] Replay protection: the proof is tied to one verifier DID and one nonce
        return Codec.sha256(Codec.utf8("ppssi-cda/presentation/v1|" + verifierDid + "|" + nonce));
    }

    public static boolean hasType(JSONObject o, String type) {
        JSONArray t = o.optJSONArray("type");
        if (t == null) {
            return false;
        }
        for (int i = 0; i < t.length(); i++) {
            if (type.equals(t.optString(i))) {
                return true;
            }
        }
        return false;
    }

    /** The specific credential type, i.e. the entry of "type" that is not "VerifiableCredential". */
    public static String credentialType(JSONObject vc) {
        JSONArray t = vc.getJSONArray("type");
        for (int i = 0; i < t.length(); i++) {
            if (!"VerifiableCredential".equals(t.getString(i))) {
                return t.getString(i);
            }
        }
        throw new IllegalArgumentException("credential has no specific type");
    }

    public static boolean hasVcContext(JSONObject o) {
        JSONArray c = o.optJSONArray("@context");
        return c != null && c.length() > 0 && VC_CONTEXT.equals(c.optString(0));
    }
}
