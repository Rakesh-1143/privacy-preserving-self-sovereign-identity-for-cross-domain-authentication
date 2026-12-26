package PPSSI.roles;

import org.json.JSONObject;

import PPSSI.crypto.DomainParameters;
import PPSSI.did.DID;
import PPSSI.did.DIDDocuments;
import PPSSI.ledger.Account;
import PPSSI.ledger.Ledger;

/**
 * The authority of one domain (e.g. a university board for "education").
 * Runs DisIMS Setup for its domain, publishes the parameters in its DID document,
 * accredits issuers of its domain and decides which credential types its members
 * accept from other domains.
 */
public class DomainAuthority {

    private final String domainId;
    private final Account account;
    private final Ledger ledger;
    private final DomainParameters params;

    public DomainAuthority(String domainId, Account account, Ledger ledger) {
        this.domainId = DID.parse(DID.METHOD_PREFIX + domainId).domain();
        this.account = account;
        this.ledger = ledger;
        this.params = DomainParameters.setup(); // DisIMS Setup(1^lambda)
    }

    private DomainAuthority(String domainId, Account account, Ledger ledger, DomainParameters params) {
        this.domainId = domainId;
        this.account = account;
        this.ledger = ledger;
        this.params = params;
    }

    /** The authority as it was saved by {@link #toJSON()}. */
    public static DomainAuthority fromJSON(JSONObject o, Account account, Ledger ledger) {
        return new DomainAuthority(o.getString("domain"), account, ledger,
                DomainParameters.fromJSON(o.getJSONObject("params")));
    }

    public JSONObject toJSON() {
        return new JSONObject().put("domain", domainId).put("params", params.toJSON());
    }

    /** Publish the domain DID document (with the DisIMS public parameters) on the ledger. */
    public void publish() {
        String did = DID.domainDid(domainId);
        // [Algorithm P1.5] Domain Setup: publish the domain DID on the DIDRegistry
        ledger.registerDID(account, did, DIDDocuments.domainDocument(did, params).toString());
    }

    public void accredit(String issuerDid, String credentialType) {
        // [Algorithm P2.4] Issuer Registration: the authority accredits the issuer for one credential type
        ledger.accreditIssuer(account, domainId, issuerDid, credentialType, true);
    }

    public void withdrawAccreditation(String issuerDid, String credentialType) {
        ledger.accreditIssuer(account, domainId, issuerDid, credentialType, false);
    }

    /** Members of this domain will accept credentialType issued by accredited issuers of issuerDomain. */
    public void trust(String issuerDomain, String credentialType) {
        // [Algorithm P3.1] Cross-Domain Trust Rule: this domain accepts a credential type of another domain
        ledger.setCrossDomainTrust(account, domainId, issuerDomain, credentialType, true);
    }

    public void distrust(String issuerDomain, String credentialType) {
        ledger.setCrossDomainTrust(account, domainId, issuerDomain, credentialType, false);
    }

    public String domainId() {
        return domainId;
    }

    public Account account() {
        return account;
    }

    public DomainParameters params() {
        return params;
    }
}
