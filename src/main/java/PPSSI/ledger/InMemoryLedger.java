package PPSSI.ledger;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A local simulation of the three PPSSI-CDA smart contracts. It enforces exactly the
 * same access rules and revert messages as the Solidity code, so the whole system can
 * be run and tested without a blockchain node.
 */
public class InMemoryLedger implements Ledger {

    private final String governance;

    private final Map<String, DIDRecord> dids = new HashMap<>();
    private final Map<String, String[]> domains = new HashMap<>(); // domain -> {authority, active}
    private final Map<String, String> issuerDomain = new HashMap<>();
    private final Set<String> accredited = new HashSet<>();
    private final Set<String> crossTrust = new HashSet<>();
    private final Map<String, List<RevocationEntry>> revocations = new HashMap<>();
    private final Set<String> revokedKeys = new HashSet<>();

    public InMemoryLedger(Account governance) {
        this.governance = governance.address();
    }

    // [Technique] Ledger simulation: the rules and messages of the Solidity contracts, without a chain
    private static void require(boolean cond, String msg) {
        if (!cond) {
            throw new LedgerException(msg);
        }
    }

    // ---- DIDRegistry ----
    @Override
    public synchronized void registerDID(Account from, String did, String document) {
        require(!dids.containsKey(did), "DIDRegistry: DID already registered");
        require(did.startsWith("did:ppssi:"), "DIDRegistry: unsupported DID method");
        dids.put(did, new DIDRecord(document, from.address(), true));
    }

    @Override
    public synchronized void updateDID(Account from, String did, String document) {
        DIDRecord r = dids.get(did);
        require(r != null && r.controller().equalsIgnoreCase(from.address()), "DIDRegistry: not controller");
        require(r.active(), "DIDRegistry: DID deactivated");
        dids.put(did, new DIDRecord(document, r.controller(), true));
    }

    @Override
    public synchronized void deactivateDID(Account from, String did) {
        DIDRecord r = dids.get(did);
        require(r != null && r.controller().equalsIgnoreCase(from.address()), "DIDRegistry: not controller");
        dids.put(did, new DIDRecord(r.document(), r.controller(), false));
    }

    @Override
    public synchronized DIDRecord resolveDID(String did) {
        return dids.get(did);
    }

    // ---- TrustRegistry ----
    @Override
    public synchronized void registerDomain(Account from, String domainId, String authorityAddress) {
        require(from.address().equalsIgnoreCase(governance), "TrustRegistry: not governance");
        require(!domains.containsKey(domainId), "TrustRegistry: domain exists");
        domains.put(domainId, new String[] { authorityAddress, "true" });
    }

    @Override
    public synchronized void setDomainActive(Account from, String domainId, boolean active) {
        require(from.address().equalsIgnoreCase(governance), "TrustRegistry: not governance");
        require(domains.containsKey(domainId), "TrustRegistry: unknown domain");
        domains.get(domainId)[1] = Boolean.toString(active);
    }

    private void onlyAuthority(Account from, String domainId) {
        String[] d = domains.get(domainId);
        require(d != null && d[0].equalsIgnoreCase(from.address()), "TrustRegistry: not domain authority");
    }

    @Override
    public synchronized void accreditIssuer(Account from, String domainId, String issuerDid, String type,
            boolean ok) {
        onlyAuthority(from, domainId);
        require(issuerDid.startsWith("did:ppssi:" + domainId + ":"), "TrustRegistry: issuer DID not in this domain");
        issuerDomain.put(issuerDid, domainId);
        String k = issuerDid + "|" + type;
        if (ok) {
            accredited.add(k);
        } else {
            accredited.remove(k);
        }
    }

    @Override
    public synchronized void setCrossDomainTrust(Account from, String verifierDomain, String issuerDomainId,
            String type, boolean trusted) {
        onlyAuthority(from, verifierDomain);
        require(domains.containsKey(issuerDomainId), "TrustRegistry: unknown issuer domain");
        String k = verifierDomain + "|" + issuerDomainId + "|" + type;
        if (trusted) {
            crossTrust.add(k);
        } else {
            crossTrust.remove(k);
        }
    }

    private boolean active(String domainId) {
        String[] d = domains.get(domainId);
        return d != null && Boolean.parseBoolean(d[1]);
    }

    @Override
    public synchronized DomainInfo domainAuthority(String domainId) {
        String[] d = domains.get(domainId);
        return d == null ? new DomainInfo("0x0000000000000000000000000000000000000000", false)
                : new DomainInfo(d[0], Boolean.parseBoolean(d[1]));
    }

    @Override
    public synchronized boolean isAccredited(String issuerDid, String type) {
        String dom = issuerDomain.get(issuerDid);
        return dom != null && active(dom) && accredited.contains(issuerDid + "|" + type);
    }

    @Override
    public synchronized boolean isTrusted(String verifierDomain, String issuerDomainId, String type) {
        if (!(active(verifierDomain) && active(issuerDomainId))) {
            return false;
        }
        if (verifierDomain.equals(issuerDomainId)) {
            return true;
        }
        return crossTrust.contains(verifierDomain + "|" + issuerDomainId + "|" + type);
    }

    // ---- RevocationRegistry ----
    @Override
    public synchronized void revokeByIssuer(Account from, String issuerDid, byte[] key, int reason) {
        DIDRecord r = dids.get(issuerDid);
        require(r != null && r.controller().equalsIgnoreCase(from.address()),
                "RevocationRegistry: not issuer controller");
        require(reason == ISSUER_REVOKED || reason == KEY_COMPROMISED, "RevocationRegistry: bad reason");
        add(from, issuerDid, key, new byte[0], reason);
    }

    @Override
    public synchronized void reportLost(Account from, String issuerDid, byte[] key, byte[] proof) {
        require(proof != null && proof.length > 0, "RevocationRegistry: proof required");
        add(from, issuerDid, key, proof, HOLDER_LOST);
    }

    private void add(Account from, String issuerDid, byte[] key, byte[] proof, int reason) {
        require(key != null && key.length > 0, "RevocationRegistry: empty key");
        String rk = issuerDid + "|" + Arrays.hashCode(key) + "|" + PPSSI.crypto.Codec.hex(key);
        require(!revokedKeys.contains(rk), "RevocationRegistry: already revoked");
        revokedKeys.add(rk);
        revocations.computeIfAbsent(issuerDid, k -> new ArrayList<>())
                .add(new RevocationEntry(key.clone(), proof.clone(), reason, from.address()));
    }

    @Override
    public synchronized List<RevocationEntry> revocations(String issuerDid) {
        return List.copyOf(revocations.getOrDefault(issuerDid, List.of()));
    }
}
