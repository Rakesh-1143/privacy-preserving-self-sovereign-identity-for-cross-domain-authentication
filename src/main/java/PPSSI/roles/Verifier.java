package PPSSI.roles;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import DisIMS.CredentialPI;
import PPSSI.crypto.Codec;
import PPSSI.crypto.Curve;
import PPSSI.crypto.DomainParameters;
import PPSSI.crypto.SchnorrProof;
import PPSSI.did.DID;
import PPSSI.did.DIDDocuments;
import PPSSI.did.DIDResolver;
import PPSSI.ledger.Account;
import PPSSI.ledger.Ledger;
import PPSSI.vc.VCFormat;
import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/**
 * A verifying organisation of any domain (e.g. a bank). It checks a credential issued in
 * another domain using only public, on-chain information:
 * <ol>
 * <li>W3C format and binding to this verifier + a fresh nonce (no replay)</li>
 * <li>issuer DID and domain parameters (DIDRegistry)</li>
 * <li>issuer accredited in its domain + this domain trusts that domain (TrustRegistry)</li>
 * <li>required attributes disclosed, credential type and expiry</li>
 * <li>DisIMS Check of the selective-disclosure proof</li>
 * <li>DisIMS Revoke against the RevocationRegistry</li>
 * </ol>
 */
public class Verifier {

    private static final Duration REQUEST_TTL = Duration.ofMinutes(5);

    private final String did;
    private final String domainId;
    private final Account account;
    private final Ledger ledger;
    private final DIDResolver resolver;
    private final Clock clock;
    private final Map<String, JSONObject> openRequests = new HashMap<>();

    public Verifier(String domainId, String name, Account account, Ledger ledger) {
        this(domainId, name, account, ledger, Clock.systemUTC());
    }

    public Verifier(String domainId, String name, Account account, Ledger ledger, Clock clock) {
        this.did = DID.entityDid(domainId, name);
        this.domainId = domainId;
        this.account = account;
        this.ledger = ledger;
        this.resolver = new DIDResolver(ledger);
        this.clock = clock;
    }

    /** The verifier as it was saved by {@link #toJSON()}, with the requests that are still open. */
    public static Verifier fromJSON(JSONObject o, Account account, Ledger ledger) {
        DID d = DID.parse(o.getString("did"));
        Verifier v = new Verifier(d.domain(), d.entity(), account, ledger);
        JSONObject open = o.getJSONObject("openRequests");
        open.keySet().forEach(n -> v.openRequests.put(n, open.getJSONObject(n)));
        return v;
    }

    public synchronized JSONObject toJSON() {
        return new JSONObject().put("did", did).put("openRequests", new JSONObject(openRequests));
    }

    /** Leave the network: the DID stays on the ledger as deactivated. */
    public void deactivate() {
        ledger.deactivateDID(account, did);
    }

    /** Drop an open request: a proof made for it is refused. */
    public synchronized void cancelRequest(String nonce) {
        openRequests.remove(nonce);
    }

    public void register() {
        ledger.registerDID(account, did, DIDDocuments.verifierDocument(did).toString());
    }

    /** What the verifier asks for: a credential type and the attributes it really needs. */
    public synchronized JSONObject createRequest(String credentialType, String... requiredAttributes) {
        JSONObject r = new JSONObject()
                .put("verifier", did)
                .put("nonce", Codec.randomNonce())
                .put("credentialType", credentialType)
                .put("requiredAttributes", new JSONArray(requiredAttributes))
                .put("expires", clock.instant().plus(REQUEST_TTL).toString());
        openRequests.put(r.getString("nonce"), r);
        return new JSONObject(r.toString());
    }

    public VerificationResult verify(String vpJson) {
        VerificationResult res = new VerificationResult();
        JSONObject vp;
        JSONObject vc;
        try {
            // [Algorithm P6.1] Cross-Domain Verification: format, it must be a W3C presentation with one credential
            vp = new JSONObject(vpJson);
            if (!VCFormat.hasVcContext(vp) || !VCFormat.hasType(vp, "VerifiablePresentation")) {
                return res.fail("format", "not a W3C Verifiable Presentation");
            }
            JSONArray vcs = vp.getJSONArray("verifiableCredential");
            if (vcs.length() != 1) {
                return res.fail("format", "expected exactly one credential");
            }
            vc = vcs.getJSONObject(0);
            if (!VCFormat.hasVcContext(vc) || !VCFormat.hasType(vc, "VerifiableCredential")
                    || !VCFormat.PRESENTATION_PROOF_TYPE.equals(vc.getJSONObject("proof").optString("type"))) {
                return res.fail("format", "credential is not in the PPSSI-CDA W3C VC format");
            }
            res.pass("format", "W3C VC data model v1.1, proof " + VCFormat.PRESENTATION_PROOF_TYPE);
        } catch (Exception e) {
            return res.fail("format", "unreadable presentation: " + e.getMessage());
        }

        // [Technique] Replay protection: a copied or forwarded proof stops here
        // [Algorithm P6.2] Cross-Domain Verification: binding to this verifier and a single-use nonce
        // 1. binding to this verifier and a fresh, single-use nonce
        JSONObject binding = vp.getJSONObject("proof");
        String nonce = binding.optString("challenge");
        if (!did.equals(binding.optString("domain"))) {
            return res.fail("binding", "presentation was made for " + binding.optString("domain") + ", not for " + did);
        }
        JSONObject request;
        synchronized (this) {
            request = openRequests.remove(nonce);
        }
        if (request == null) {
            return res.fail("binding", "unknown or already used nonce (replay)");
        }
        if (clock.instant().isAfter(Instant.parse(request.getString("expires")))) {
            return res.fail("binding", "presentation request expired");
        }
        res.pass("binding", "bound to " + did + " and single-use nonce " + nonce);

        // [Algorithm P6.3] Cross-Domain Verification: issuer key Z and domain parameters from the blockchain
        // 2. resolve issuer DID + domain parameters
        String issuerDid = vc.getString("issuer");
        String type = VCFormat.credentialType(vc);
        DIDResolver.ResolvedIssuer issuer;
        try {
            issuer = resolver.resolveIssuer(issuerDid);
        } catch (Exception e) {
            return res.fail("issuer DID", e.getMessage());
        }
        res.pass("issuer DID", issuerDid + " resolved; domain '" + issuer.domainId() + "' parameters resolved");

        // [Algorithm P6.4] Cross-Domain Verification: is the issuer accredited, and does this domain trust that domain
        // 3. cross-domain trust
        if (!type.equals(request.getString("credentialType"))) {
            return res.fail("trust", "requested " + request.getString("credentialType") + " but got " + type);
        }
        if (!ledger.isAccredited(issuerDid, type)) {
            return res.fail("trust", issuerDid + " is not an accredited issuer of " + type);
        }
        if (!ledger.isTrusted(domainId, issuer.domainId(), type)) {
            return res.fail("trust", "domain '" + domainId + "' does not accept " + type + " from domain '"
                    + issuer.domainId() + "'");
        }
        res.pass("trust", issuerDid + " accredited for " + type + "; '" + domainId + "' trusts '"
                + issuer.domainId() + "'");

        // [Algorithm P6.5] Cross-Domain Verification: all requested details are present and the credential is not expired
        // 4. disclosure policy + expiry
        JSONObject proof = vc.getJSONObject("proof");
        JSONArray disclosedNames = proof.getJSONArray("disclosedAttributes");
        JSONObject subject = vc.getJSONObject("credentialSubject");
        Map<String, String> values = new LinkedHashMap<>();
        List<Element> attrs = new ArrayList<>();
        String expiry = vc.optString("expirationDate", "");
        for (int i = 0; i < disclosedNames.length(); i++) {
            String n = disclosedNames.getString(i);
            String v;
            if (VCFormat.ATTR_TYPE.equals(n)) {
                v = type;
            } else if (VCFormat.ATTR_EXPIRY.equals(n)) {
                v = expiry.length() >= 10 ? expiry.substring(0, 10) : "";
            } else if (subject.has(n)) {
                v = subject.get(n).toString();
                values.put(n, v);
            } else {
                return res.fail("disclosure", "attribute " + n + " listed but has no value");
            }
            attrs.add(VCFormat.encodeAttribute(type, n, v));
        }
        List<String> names = new ArrayList<>();
        for (int i = 0; i < disclosedNames.length(); i++) {
            names.add(disclosedNames.getString(i));
        }
        JSONArray required = request.getJSONArray("requiredAttributes");
        for (int i = 0; i < required.length(); i++) {
            if (!values.containsKey(required.getString(i))) {
                return res.fail("disclosure", "required attribute " + required.getString(i) + " not disclosed");
            }
        }
        if (!names.contains(VCFormat.ATTR_TYPE) || !names.contains(VCFormat.ATTR_EXPIRY)) {
            return res.fail("disclosure", "credential type and expiry must be disclosed");
        }
        if (subject.length() != values.size()) {
            return res.fail("disclosure", "credentialSubject carries claims that are not covered by the proof");
        }
        LocalDate exp;
        try {
            exp = LocalDate.parse(expiry.substring(0, 10));
        } catch (Exception e) {
            return res.fail("expiry", "bad expirationDate");
        }
        if (LocalDate.ofInstant(clock.instant(), java.time.ZoneOffset.UTC).isAfter(exp)) {
            return res.fail("expiry", "credential expired on " + exp);
        }
        res.pass("disclosure", "disclosed only " + values.keySet() + " (+ signed type and expiry " + exp + ")");

        // [Algorithm P6.6] Cross-Domain Verification: DisIMS Check, an edited value fails here
        // 5. DisIMS Check of the selective-disclosure proof, bound to this verifier + nonce
        Pairing pairing = Curve.pairing();
        DomainParameters p = issuer.params();
        CredentialPI pi = new CredentialPI(pairing);
        Element pkUA;
        try {
            pi.decodeFromJsonString(proof.getString("proofValue"));
            pkUA = Codec.g1(proof.getString("pseudonym"));
        } catch (Exception e) {
            return res.fail("DisIMS Check", "malformed proof");
        }
        boolean ok = pi.check(pkUA, issuer.caKeyZ(), attrs.toArray(new Element[0]), p.g(), p.w(), p.v(), p.h(),
                p.u(), VCFormat.presentationContext(did, nonce));
        if (!ok) {
            return res.fail("DisIMS Check", "proof does not verify against the issuer key (forged or altered)");
        }
        res.pass("DisIMS Check", "issuer signature on disclosed attributes and holder ownership proven");

        // [Algorithm P6.7 P7.5] Cross-Domain Verification: DisIMS Revoke test against the RevocationRegistry
        // 6. revocation (DisIMS Revoke: e(pk_UA, g) == e(pk_c, W) for each published pk_c)
        Element lhs = pairing.pairing(pkUA, p.g());
        int checked = 0;
        for (Ledger.RevocationEntry e : ledger.revocations(issuerDid)) {
            Element pkC;
            try {
                pkC = Codec.g1FromBytes(e.key());
            } catch (Exception ex) {
                continue;
            }
            if (e.reason() == Ledger.HOLDER_LOST) {
                // only honour a holder report that proves knowledge of beta_c
                try {
                    if (!SchnorrProof.fromBytes(e.proof()).verify(p.g(), pkC, Holder.lostMessage(issuerDid))) {
                        continue;
                    }
                } catch (Exception ex) {
                    continue;
                }
            }
            checked++;
            if (lhs.isEqual(pairing.pairing(pkC, pi.getW()))) {
                String why = switch (e.reason()) {
                    case Ledger.HOLDER_LOST -> "reported lost by its holder";
                    case Ledger.KEY_COMPROMISED -> "key compromised";
                    default -> "revoked by the issuer";
                };
                return res.fail("revocation", "credential was " + why);
            }
        }
        res.pass("revocation", "not revoked (" + checked + " revocation entries checked)");

        res.setDisclosed(values);
        res.setIssuer(issuerDid, type, proof.getString("pseudonym"));
        return res;
    }

    public String did() {
        return did;
    }
}
