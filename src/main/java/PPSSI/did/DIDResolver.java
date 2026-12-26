package PPSSI.did;

import org.json.JSONObject;

import PPSSI.crypto.DomainParameters;
import PPSSI.ledger.Ledger;
import it.unisa.dia.gas.jpbc.Element;

/**
 * Resolves an issuer DID to everything a verifier in ANY domain needs to check its
 * credentials: the issuer's CA key Z and the DisIMS parameters of the issuer's domain.
 * The domain parameters are only accepted when the domain DID is controlled by the
 * domain authority recorded in the TrustRegistry (prevents a fake domain document).
 */
public class DIDResolver {

    public record ResolvedIssuer(String issuerDid, String domainId, Element caKeyZ, DomainParameters params) {
    }

    private final Ledger ledger;

    public DIDResolver(Ledger ledger) {
        this.ledger = ledger;
    }

    public JSONObject resolveDocument(String did) {
        Ledger.DIDRecord r = ledger.resolveDID(did);
        if (r == null) {
            throw new IllegalStateException("DID not found on ledger: " + did);
        }
        if (!r.active()) {
            throw new IllegalStateException("DID is deactivated: " + did);
        }
        return new JSONObject(r.document());
    }

    public DomainParameters resolveDomainParameters(String domainId) {
        String domainDid = DID.domainDid(domainId);
        Ledger.DIDRecord r = ledger.resolveDID(domainDid);
        if (r == null || !r.active()) {
            throw new IllegalStateException("Domain DID not found or inactive: " + domainDid);
        }
        Ledger.DomainInfo info = ledger.domainAuthority(domainId);
        if (!info.active()) {
            throw new IllegalStateException("Domain '" + domainId + "' is not admitted or is suspended in the TrustRegistry");
        }
        // [Technique] Cross-domain resolution: a fake domain document is refused, only the admitted authority counts
        if (!info.authority().equalsIgnoreCase(r.controller())) {
            throw new IllegalStateException("Domain DID " + domainDid + " is not controlled by the registered domain authority");
        }
        return DIDDocuments.readParameters(new JSONObject(r.document()));
    }

    public ResolvedIssuer resolveIssuer(String issuerDid) {
        DID d = DID.parse(issuerDid);
        if (d.isDomain()) {
            throw new IllegalArgumentException("Issuer must be an organisation DID, not a domain: " + issuerDid);
        }
        JSONObject doc = resolveDocument(issuerDid);
        if (!issuerDid.equals(doc.optString("id"))) {
            throw new IllegalStateException("DID document id does not match " + issuerDid);
        }
        String domainDid = DIDDocuments.readDomainDid(doc);
        if (!DID.domainDid(d.domain()).equals(domainDid)) {
            throw new IllegalStateException("Issuer document names a different domain: " + domainDid);
        }
        Element z = DIDDocuments.readIssuerKey(doc);
        return new ResolvedIssuer(issuerDid, d.domain(), z, resolveDomainParameters(d.domain()));
    }
}
