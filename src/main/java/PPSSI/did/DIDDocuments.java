package PPSSI.did;

import org.json.JSONArray;
import org.json.JSONObject;

import PPSSI.crypto.Codec;
import PPSSI.crypto.Curve;
import PPSSI.crypto.DomainParameters;
import it.unisa.dia.gas.jpbc.Element;

/**
 * Builds and reads W3C DID Core documents for did:ppssi.
 * Every organisation of every domain publishes its keys in this one format,
 * so a verifier never needs to know how another domain's system works.
 */
public final class DIDDocuments {

    public static final String DID_CONTEXT = "https://www.w3.org/ns/did/v1";
    public static final String PARAMS_TYPE = "DisIMSPublicParameters2026";
    public static final String ISSUER_KEY_TYPE = "DisIMSIssuerKey2026";
    public static final String DOMAIN_SERVICE_TYPE = "PPSSIDomain";

    private DIDDocuments() {
    }

    /** Document of a domain authority: carries the domain's DisIMS public parameters. */
    public static JSONObject domainDocument(String domainDid, DomainParameters params) {
        // [Technology] W3C DID: DID Core document of a domain, stored on the blockchain
        // [Algorithm P1.4] Domain Setup: the DisIMS parameters go into the DID document
        String keyId = domainDid + "#params-1";
        return new JSONObject()
                .put("@context", new JSONArray().put(DID_CONTEXT))
                .put("id", domainDid)
                .put("verificationMethod", new JSONArray().put(new JSONObject()
                        .put("id", keyId)
                        .put("type", PARAMS_TYPE)
                        .put("controller", domainDid)
                        .put("publicParameters", params.toJSON())));
    }

    /** Document of an issuing organisation: carries its DisIMS CA public key Z = e(g,g)^alpha. */
    public static JSONObject issuerDocument(String issuerDid, Element caPublicKeyZ) {
        DID d = DID.parse(issuerDid);
        // [Technology] W3C DID: DID Core document of an organisation, with its public key Z
        String keyId = issuerDid + "#ca-key-1";
        return new JSONObject()
                .put("@context", new JSONArray().put(DID_CONTEXT))
                .put("id", issuerDid)
                .put("verificationMethod", new JSONArray().put(new JSONObject()
                        .put("id", keyId)
                        .put("type", ISSUER_KEY_TYPE)
                        .put("controller", issuerDid)
                        .put("curve", Curve.CURVE_ID)
                        .put("publicKeyBase64", Codec.b64(caPublicKeyZ))))
                .put("assertionMethod", new JSONArray().put(keyId))
                .put("service", new JSONArray().put(domainService(issuerDid, d.domain())));
    }

    /** Document of a verifying organisation (no keys needed, it only names its domain). */
    public static JSONObject verifierDocument(String verifierDid) {
        DID d = DID.parse(verifierDid);
        return new JSONObject()
                .put("@context", new JSONArray().put(DID_CONTEXT))
                .put("id", verifierDid)
                .put("service", new JSONArray().put(domainService(verifierDid, d.domain())));
    }

    private static JSONObject domainService(String did, String domain) {
        return new JSONObject()
                .put("id", did + "#domain")
                .put("type", DOMAIN_SERVICE_TYPE)
                .put("serviceEndpoint", DID.domainDid(domain));
    }

    public static DomainParameters readParameters(JSONObject domainDoc) {
        JSONArray vms = domainDoc.getJSONArray("verificationMethod");
        for (int i = 0; i < vms.length(); i++) {
            JSONObject vm = vms.getJSONObject(i);
            if (PARAMS_TYPE.equals(vm.optString("type"))) {
                return DomainParameters.fromJSON(vm.getJSONObject("publicParameters"));
            }
        }
        throw new IllegalArgumentException("DID document has no " + PARAMS_TYPE);
    }

    public static Element readIssuerKey(JSONObject issuerDoc) {
        JSONArray vms = issuerDoc.getJSONArray("verificationMethod");
        for (int i = 0; i < vms.length(); i++) {
            JSONObject vm = vms.getJSONObject(i);
            if (ISSUER_KEY_TYPE.equals(vm.optString("type"))) {
                if (!Curve.CURVE_ID.equals(vm.optString("curve"))) {
                    throw new IllegalArgumentException("Unsupported curve " + vm.optString("curve"));
                }
                return Codec.gt(vm.getString("publicKeyBase64"));
            }
        }
        throw new IllegalArgumentException("DID document has no " + ISSUER_KEY_TYPE);
    }

    public static String readDomainDid(JSONObject doc) {
        JSONArray svcs = doc.optJSONArray("service");
        if (svcs != null) {
            for (int i = 0; i < svcs.length(); i++) {
                JSONObject s = svcs.getJSONObject(i);
                if (DOMAIN_SERVICE_TYPE.equals(s.optString("type"))) {
                    return s.getString("serviceEndpoint");
                }
            }
        }
        throw new IllegalArgumentException("DID document has no " + DOMAIN_SERVICE_TYPE + " service");
    }
}
