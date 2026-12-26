package PPSSI.roles;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.json.JSONArray;
import org.json.JSONObject;

import DisIMS.CAKey;
import DisIMS.Credential;
import DisIMS.UKey;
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
 * An issuing organisation (the DisIMS "CA"), e.g. a college. It issues DisIMS credentials
 * wrapped as W3C Verifiable Credentials, and can revoke them on-chain.
 */
public class Issuer {

    private final String did;
    private final Account account;
    private final Ledger ledger;
    private final DomainParameters params;
    private final CAKey caKey;

    private final Set<String> openNonces = new HashSet<>();
    /** credential id -> holder key pk_c the credential was issued to (needed to revoke it). */
    private final Map<String, Element> issuedTo = new HashMap<>();

    public Issuer(String domainId, String name, Account account, Ledger ledger) {
        this.did = DID.entityDid(domainId, name);
        this.account = account;
        this.ledger = ledger;
        // [Algorithm P2.1] Issuer Registration: read the domain parameters from the blockchain
        // the issuer works with the public parameters of its own domain, read from the ledger
        this.params = new DIDResolver(ledger).resolveDomainParameters(domainId);
        // [Algorithm P2.2] Issuer Registration: DisIMS CKeyGen, secret alpha and public key Z
        this.caKey = new CAKey(Curve.pairing(), params.g());
        this.caKey.genKeys(); // DisIMS CKeyGen
    }

    private Issuer(JSONObject o, Account account, Ledger ledger) {
        this.did = o.getString("did");
        this.account = account;
        this.ledger = ledger;
        this.params = DomainParameters.fromJSON(o.getJSONObject("params"));
        this.caKey = new CAKey(Curve.pairing(), params.g(), Codec.zr(o.getString("alpha")));
        o.getJSONArray("openNonces").forEach(n -> openNonces.add((String) n));
        JSONObject keys = o.getJSONObject("issuedTo");
        keys.keySet().forEach(id -> issuedTo.put(id, Codec.g1(keys.getString(id)).getImmutable()));
    }

    /** The issuer as it was saved by {@link #toJSON()}. */
    public static Issuer fromJSON(JSONObject o, Account account, Ledger ledger) {
        return new Issuer(o, account, ledger);
    }

    /** Everything the issuer needs after a restart. It contains the secret key alpha: keep it private. */
    public synchronized JSONObject toJSON() {
        JSONObject keys = new JSONObject();
        issuedTo.forEach((id, pk) -> keys.put(id, Codec.b64(pk)));
        return new JSONObject().put("did", did).put("params", params.toJSON()).put("alpha", Codec.b64(caKey.getAlpha()))
                .put("openNonces", new JSONArray(openNonces)).put("issuedTo", keys);
    }

    /** Publish this organisation's DID document (with its CA public key Z). */
    public void register() {
        // [Algorithm P2.3] Issuer Registration: publish Z in the DID document of the issuer
        ledger.registerDID(account, did, DIDDocuments.issuerDocument(did, caKey.getZ()).toString());
    }

    /** Leave the network: the DID stays on the ledger as deactivated, so nothing it signed is accepted any more. */
    public void deactivate() {
        ledger.deactivateDID(account, did);
    }

    /** Fresh nonce the holder must sign over when requesting a credential. */
    public synchronized String newIssuanceNonce() {
        // [Algorithm P4.1] Credential Issuance: one-time nonce for this request
        String n = Codec.randomNonce();
        openNonces.add(n);
        return n;
    }

    public static String issuanceMessage(String issuerDid, String nonce) {
        return "ppssi-cda/issue|" + issuerDid + "|" + nonce;
    }

    /**
     * DisIMS Issue, wrapped as a W3C Verifiable Credential.
     *
     * @param request the holder's request: its key pk_c and a proof that it knows beta_c
     * @param claims  attribute name -> value (checked by the organisation out of band)
     */
    public synchronized String issue(JSONObject request, String credentialType, LinkedHashMap<String, String> claims,
            LocalDate expiry) {
        if (!did.equals(request.getString("issuer"))) {
            throw new IllegalArgumentException("request is for another issuer");
        }
        // [Technique] Replay protection: a nonce is removed when it is used, so it works only once
        // [Algorithm P4.4] Credential Issuance: refuse an unknown nonce or a wrong proof of possession
        String nonce = request.getString("nonce");
        if (!openNonces.remove(nonce)) {
            throw new IllegalArgumentException("unknown or reused issuance nonce");
        }
        Element pkC = Codec.g1(request.getString("holderKey"));
        SchnorrProof pop = SchnorrProof.fromJSON(request.getJSONObject("proof"));
        if (!pop.verify(params.g(), pkC, issuanceMessage(did, nonce))) {
            throw new IllegalArgumentException("holder did not prove possession of its key");
        }
        for (String name : claims.keySet()) {
            if (name.startsWith("_")) {
                throw new IllegalArgumentException("attribute names starting with _ are reserved");
            }
        }

        // attribute order: meta attributes first, then the claims
        List<String> order = new ArrayList<>();
        List<Element> attrs = new ArrayList<>();
        order.add(VCFormat.ATTR_TYPE);
        attrs.add(VCFormat.encodeAttribute(credentialType, VCFormat.ATTR_TYPE, credentialType));
        order.add(VCFormat.ATTR_EXPIRY);
        attrs.add(VCFormat.encodeAttribute(credentialType, VCFormat.ATTR_EXPIRY, expiry.toString()));
        for (Map.Entry<String, String> c : claims.entrySet()) {
            order.add(c.getKey());
            attrs.add(VCFormat.encodeAttribute(credentialType, c.getKey(), c.getValue()));
        }

        Pairing pairing = Curve.pairing();
        Credential c = new Credential(pairing);
        // [Algorithm P4.6] Credential Issuance: DisIMS Issue signs all attributes with alpha
        c.generate(attrs.toArray(new Element[0]), caKey, UKey.publicOnly(pairing, params.g(), pkC), params.g(),
                params.w(), params.v(), params.h(), params.u());

        String id = "urn:uuid:" + UUID.randomUUID();
        issuedTo.put(id, pkC);

        JSONObject subject = new JSONObject();
        claims.forEach(subject::put);
        // [Technology] W3C Verifiable Credential: common format, so every organisation can read it
        // [Algorithm P4.7] Credential Issuance: wrap the DisIMS credential in a W3C VC
        JSONObject vc = new JSONObject()
                .put("@context", VCFormat.contexts())
                .put("id", id)
                .put("type", new JSONArray().put("VerifiableCredential").put(credentialType))
                .put("issuer", did)
                .put("issuanceDate", Instant.now().toString())
                .put("expirationDate", expiry + "T23:59:59Z")
                .put("credentialSubject", subject)
                .put("credentialStatus", new JSONObject()
                        .put("id", did + "#revocation")
                        .put("type", VCFormat.STATUS_TYPE)
                        .put("statusPurpose", "revocation"))
                .put("proof", new JSONObject()
                        .put("type", VCFormat.CREDENTIAL_PROOF_TYPE)
                        .put("created", Instant.now().toString())
                        .put("verificationMethod", did + "#ca-key-1")
                        .put("proofPurpose", "assertionMethod")
                        .put("attributeOrder", new JSONArray(order))
                        .put("proofValue", c.encodeToJSONString()));
        return vc.toString(2);
    }

    /** Revoke a wrong / invalid certificate this organisation issued (smart-contract call). */
    public void revoke(String credentialId, int reason) {
        Element pkC = issuedTo.get(credentialId);
        if (pkC == null) {
            throw new IllegalArgumentException("unknown credential " + credentialId);
        }
        // [Technique] Revocation: only this credential is cancelled, the holder's others stay valid
        // [Algorithm P7.1] Revocation: the issuer publishes pk_c of the wrong certificate
        ledger.revokeByIssuer(account, did, pkC.toBytes(), reason);
    }

    /** Drop a request that will not be answered: its nonce cannot be used any more. */
    public synchronized void cancelRequest(String nonce) {
        openNonces.remove(nonce);
    }

    /** Erase the record of an issued credential. What is on the ledger stays there. */
    public synchronized void forget(String credentialId) {
        issuedTo.remove(credentialId);
    }

    public String did() {
        return did;
    }

    public Account account() {
        return account;
    }
}
