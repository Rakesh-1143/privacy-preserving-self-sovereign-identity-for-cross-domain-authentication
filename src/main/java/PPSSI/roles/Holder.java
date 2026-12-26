package PPSSI.roles;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import DisIMS.Credential;
import DisIMS.CredentialPI;
import PPSSI.crypto.Codec;
import PPSSI.crypto.Curve;
import PPSSI.crypto.SchnorrProof;
import PPSSI.did.DIDResolver;
import PPSSI.ledger.Account;
import PPSSI.ledger.Ledger;
import PPSSI.vc.VCFormat;
import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/**
 * The user's identity wallet (self-sovereign: the credentials and secrets stay here).
 *
 * <p>Privacy design: the wallet keeps one master secret. For every credential it derives
 * a separate DisIMS user key beta_c = H(master, issuer, credentialNonce), so
 * <ul>
 * <li>credentials from different organisations / domains are not linkable through a shared key,</li>
 * <li>a single credential can be revoked (publish pk_c) without touching the others, and</li>
 * <li>every presentation shows a fresh pseudonym pk_UA = g^(beta_c * t) (DisIMS Show), so two
 * presentations of the same credential cannot be linked by verifiers.</li>
 * </ul>
 */
public class Holder {

    private static final class Stored {
        JSONObject vc;
        String issuerDid;
        byte[] credNonce;
        Credential credential;
    }

    private final String name;
    private final Account account;
    private final Ledger ledger;
    private final DIDResolver resolver;
    private final byte[] masterSecret = Codec.randomBytes(32);

    private final Map<String, Stored> pending = new HashMap<>(); // holderKey -> pending request
    private final List<Stored> wallet = new ArrayList<>();

    public Holder(String name, Account account, Ledger ledger) {
        this.name = name;
        this.account = account;
        this.ledger = ledger;
        this.resolver = new DIDResolver(ledger);
    }

    private Element deriveBeta(String issuerDid, byte[] credNonce) {
        // [Technique] Key derivation: a separate key per credential, from one master secret in the wallet
        // [Algorithm P4.2] Credential Issuance: make a new secret key for this credential only, beta_c = H(master secret, issuer DID, credential nonce)
        return Codec.hashToZr(Curve.pairing(), Codec.utf8("ppssi-cda/holder-key/v1"), masterSecret,
                Codec.utf8(issuerDid), credNonce);
    }

    /** Step 1 of issuance: create a fresh credential key and prove possession of it. */
    public JSONObject requestCredential(String issuerDid, String issuerNonce) {
        DIDResolver.ResolvedIssuer issuer = resolver.resolveIssuer(issuerDid);
        Stored s = new Stored();
        s.issuerDid = issuerDid;
        s.credNonce = Codec.randomBytes(16);
        Element beta = deriveBeta(issuerDid, s.credNonce);
        Element pk = issuer.params().g().powZn(beta).getImmutable();
        String pkB64 = Codec.b64(pk);
        pending.put(pkB64, s);
        // [Algorithm P4.3] Credential Issuance: prove possession of beta_c with a Schnorr proof
        return new JSONObject()
                .put("issuer", issuerDid)
                .put("nonce", issuerNonce)
                .put("holderKey", pkB64)
                .put("proof", SchnorrProof.prove(issuer.params().g(), beta, Issuer.issuanceMessage(issuerDid, issuerNonce))
                        .toJSON());
    }

    /** Step 2 of issuance: store the credential after the DisIMS UserVerify check. */
    public String receive(String vcJson) {
        JSONObject vc = new JSONObject(vcJson);
        String issuerDid = vc.getString("issuer");
        DIDResolver.ResolvedIssuer issuer = resolver.resolveIssuer(issuerDid);
        Pairing pairing = Curve.pairing();
        Credential c = new Credential(pairing);
        c.decodeFromJSONString(vc.getJSONObject("proof").getString("proofValue"));

        // find which pending key this credential was issued to
        for (Map.Entry<String, Stored> e : pending.entrySet()) {
            Stored s = e.getValue();
            if (!s.issuerDid.equals(issuerDid)) {
                continue;
            }
            Element beta = deriveBeta(issuerDid, s.credNonce);
            // [Algorithm P4.8] Credential Issuance: the wallet runs DisIMS UserVerify before it stores anything
            boolean ok = c.userVerify(issuer.caKeyZ(), beta, issuer.params().g(), issuer.params().w(),
                    issuer.params().v(), issuer.params().h(), issuer.params().u());
            if (ok && attributesMatch(vc, c)) {
                s.vc = vc;
                s.credential = c;
                pending.remove(e.getKey());
                wallet.add(s);
                return vc.getString("id");
            }
        }
        throw new IllegalArgumentException("credential failed DisIMS UserVerify (wrong issuer key, holder key or attributes)");
    }

    /** The plain-text claims in the VC must be exactly the attributes signed in the DisIMS credential. */
    private static boolean attributesMatch(JSONObject vc, Credential c) {
        String type = VCFormat.credentialType(vc);
        JSONArray order = vc.getJSONObject("proof").getJSONArray("attributeOrder");
        Element[] attrs = c.getAttributes();
        if (order.length() != attrs.length) {
            return false;
        }
        for (int i = 0; i < order.length(); i++) {
            String n = order.getString(i);
            String value = valueOf(vc, n);
            if (value == null || !VCFormat.encodeAttribute(type, n, value).isEqual(attrs[i])) {
                return false;
            }
        }
        return true;
    }

    private static String valueOf(JSONObject vc, String attr) {
        if (VCFormat.ATTR_TYPE.equals(attr)) {
            return VCFormat.credentialType(vc);
        }
        if (VCFormat.ATTR_EXPIRY.equals(attr)) {
            return vc.getString("expirationDate").substring(0, 10);
        }
        JSONObject subject = vc.getJSONObject("credentialSubject");
        return subject.has(attr) ? subject.get(attr).toString() : null;
    }

    /**
     * Answer a verifier's presentation request with a W3C Verifiable Presentation that
     * discloses only the requested attributes (DisIMS selective disclosure), bound to the
     * verifier's DID and nonce.
     */
    public String present(JSONObject request) {
        return present(request, null);
    }

    /**
     * Same as {@link #present(JSONObject)}, but with the credential the holder chose
     * (null: the newest credential of the requested type that has the requested attributes).
     */
    public String present(JSONObject request, String credentialId) {
        String type = request.getString("credentialType");
        // [Technique] Selective disclosure: type and expiry are always shown, everything else is the holder's choice
        // [Algorithm P5.1] Presentation: choose what to reveal, the rest stays in the wallet
        Set<String> wanted = new LinkedHashSet<>();
        wanted.add(VCFormat.ATTR_TYPE);
        wanted.add(VCFormat.ATTR_EXPIRY);
        JSONArray req = request.getJSONArray("requiredAttributes");
        for (int i = 0; i < req.length(); i++) {
            wanted.add(req.getString(i));
        }
        Stored s = credentialId == null ? find(type, wanted) : byId(credentialId);
        DIDResolver.ResolvedIssuer issuer = resolver.resolveIssuer(s.issuerDid);

        // disclosed attributes, in the order they appear in the credential (DisIMS Show requirement)
        JSONArray order = s.vc.getJSONObject("proof").getJSONArray("attributeOrder");
        List<String> disclosed = new ArrayList<>();
        List<Element> disclosedElements = new ArrayList<>();
        JSONObject subject = new JSONObject();
        for (int i = 0; i < order.length(); i++) {
            String n = order.getString(i);
            if (wanted.contains(n)) {
                disclosed.add(n);
                disclosedElements.add(s.credential.getAttributes()[i]);
                if (!n.startsWith("_")) {
                    subject.put(n, valueOf(s.vc, n));
                }
            }
        }

        String verifierDid = request.getString("verifier");
        String nonce = request.getString("nonce");
        Element beta = deriveBeta(s.issuerDid, s.credNonce);
        CredentialPI pi = new CredentialPI(Curve.pairing());
        Element pkUA = pi.show(s.credential, disclosedElements.toArray(new Element[0]), issuer.caKeyZ(), beta,
                issuer.params().g(), issuer.params().w(), issuer.params().v(), issuer.params().h(),
                issuer.params().u(), VCFormat.presentationContext(verifierDid, nonce));

        JSONObject derived = new JSONObject()
                .put("@context", VCFormat.contexts())
                .put("type", new JSONArray().put("VerifiableCredential").put(type))
                .put("issuer", s.issuerDid)
                .put("expirationDate", s.vc.getString("expirationDate"))
                .put("credentialSubject", subject) // only the disclosed claims; no id, no name
                .put("credentialStatus", s.vc.getJSONObject("credentialStatus"))
                .put("proof", new JSONObject()
                        .put("type", VCFormat.PRESENTATION_PROOF_TYPE)
                        .put("verificationMethod", s.issuerDid + "#ca-key-1")
                        .put("disclosedAttributes", new JSONArray(disclosed))
                        .put("pseudonym", Codec.b64(pkUA))
                        .put("proofValue", pi.encodeToJSONStrings()));
        // [Technology] W3C Verifiable Presentation: the standard envelope a verifier receives
        // [Algorithm P5.7] Presentation: send with challenge = nonce and domain = verifier DID
        JSONObject vp = new JSONObject()
                .put("@context", VCFormat.contexts())
                .put("type", new JSONArray().put("VerifiablePresentation"))
                .put("verifiableCredential", new JSONArray().put(derived))
                .put("proof", new JSONObject()
                        .put("type", VCFormat.BINDING_PROOF_TYPE)
                        .put("created", Instant.now().toString())
                        .put("challenge", nonce)
                        .put("domain", verifierDid));
        return vp.toString(2);
    }

    private Stored find(String type, Set<String> wanted) {
        for (int k = wallet.size() - 1; k >= 0; k--) { // newest first
            Stored s = wallet.get(k);
            if (!VCFormat.credentialType(s.vc).equals(type)) {
                continue;
            }
            JSONArray order = s.vc.getJSONObject("proof").getJSONArray("attributeOrder");
            Set<String> has = new LinkedHashSet<>();
            for (int i = 0; i < order.length(); i++) {
                has.add(order.getString(i));
            }
            if (has.containsAll(wanted)) {
                return s;
            }
        }
        throw new IllegalStateException(name + " holds no " + type + " with attributes " + wanted);
    }

    private Stored byId(String credentialId) {
        for (Stored s : wallet) {
            if (credentialId.equals(s.vc.getString("id"))) {
                return s;
            }
        }
        throw new IllegalArgumentException("no credential " + credentialId);
    }

    /** Lost certificate: publish this credential's key pk_c with a proof that the holder owns it. */
    public void reportLost(String credentialId) {
        for (Stored s : wallet) {
            if (credentialId.equals(s.vc.getString("id"))) {
                DIDResolver.ResolvedIssuer issuer = resolver.resolveIssuer(s.issuerDid);
                Element beta = deriveBeta(s.issuerDid, s.credNonce);
                Element pk = issuer.params().g().powZn(beta).getImmutable();
                // [Algorithm P7.3] Revocation: the holder proves ownership of the lost credential
                SchnorrProof proof = SchnorrProof.prove(issuer.params().g(), beta, lostMessage(s.issuerDid));
                // [Algorithm P7.4] Revocation: publish the report on the RevocationRegistry
                ledger.reportLost(account, s.issuerDid, pk.toBytes(), proof.toBytes());
                return;
            }
        }
        throw new IllegalArgumentException("no credential " + credentialId);
    }

    public static String lostMessage(String issuerDid) {
        return "ppssi-cda/report-lost|" + issuerDid;
    }

    /** The holder's own copy of a stored credential (all claims). */
    public JSONObject credential(String credentialId) {
        for (Stored s : wallet) {
            if (credentialId.equals(s.vc.getString("id"))) {
                return new JSONObject(s.vc.toString());
            }
        }
        throw new IllegalArgumentException("no credential " + credentialId);
    }

    public String name() {
        return name;
    }
}
