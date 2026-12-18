package PPSSI.ledger;

import java.util.List;

/**
 * The on-chain part of PPSSI-CDA: the three smart contracts in contracts/contracts.
 * <ul>
 * <li>DIDRegistry - W3C DID documents for did:ppssi (common ID format)</li>
 * <li>TrustRegistry - accredited issuers per domain and cross-domain trust rules</li>
 * <li>RevocationRegistry - fast revocation of lost / wrong certificates</li>
 * </ul>
 * {@link InMemoryLedger} simulates them with identical rules; {@link EthereumLedger}
 * calls the real contracts on an Ethereum node (local Hardhat node or Sepolia).
 */
public interface Ledger {

    int ISSUER_REVOKED = 1;
    int HOLDER_LOST = 2;
    int KEY_COMPROMISED = 3;

    record DIDRecord(String document, String controller, boolean active) {
    }

    record DomainInfo(String authority, boolean active) {
    }

    record RevocationEntry(byte[] key, byte[] proof, int reason, String by) {
    }

    // ---- DIDRegistry ----
    void registerDID(Account from, String did, String document);

    void updateDID(Account from, String did, String document);

    void deactivateDID(Account from, String did);

    /** @return the record, or null when the DID was never registered */
    DIDRecord resolveDID(String did);

    // ---- TrustRegistry ----
    void registerDomain(Account governance, String domainId, String authorityAddress);

    void setDomainActive(Account governance, String domainId, boolean active);

    void accreditIssuer(Account authority, String domainId, String issuerDid, String credentialType, boolean ok);

    void setCrossDomainTrust(Account authority, String verifierDomain, String issuerDomain, String credentialType,
            boolean trusted);

    DomainInfo domainAuthority(String domainId);

    boolean isAccredited(String issuerDid, String credentialType);

    boolean isTrusted(String verifierDomain, String issuerDomain, String credentialType);

    // ---- RevocationRegistry ----
    void revokeByIssuer(Account issuer, String issuerDid, byte[] key, int reason);

    void reportLost(Account sender, String issuerDid, byte[] key, byte[] proof);

    List<RevocationEntry> revocations(String issuerDid);
}
