package PPSSI.ledger;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import PPSSI.crypto.Codec;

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
        this(governance.address());
    }

    private InMemoryLedger(String governance) {
        this.governance = governance;
    }

    /** The registries as they were saved by {@link #toJSON()}. */
    public static InMemoryLedger fromJSON(JSONObject o) {
        InMemoryLedger l = new InMemoryLedger(o.getString("governance"));
        JSONObject d = o.getJSONObject("dids");
        d.keySet().forEach(did -> {
            JSONObject r = d.getJSONObject(did);
            l.dids.put(did, new DIDRecord(r.getString("document"), r.getString("controller"), r.getBoolean("active")));
        });
        JSONObject dom = o.getJSONObject("domains");
        dom.keySet().forEach(id -> l.domains.put(id, new String[] { dom.getJSONArray(id).getString(0), dom.getJSONArray(id).getString(1) }));
        JSONObject iss = o.getJSONObject("issuerDomain");
        iss.keySet().forEach(did -> l.issuerDomain.put(did, iss.getString(did)));
        o.getJSONArray("accredited").forEach(k -> l.accredited.add((String) k));
        o.getJSONArray("crossTrust").forEach(k -> l.crossTrust.add((String) k));
        JSONObject rev = o.getJSONObject("revocations");
        rev.keySet().forEach(did -> rev.getJSONArray(did).forEach(x -> {
            JSONObject e = (JSONObject) x;
            l.append(did, new RevocationEntry(Codec.unb64(e.getString("key")), Codec.unb64(e.getString("proof")),
                    e.getInt("reason"), e.getString("by")));
        }));
        return l;
    }

    public synchronized JSONObject toJSON() {
        JSONObject d = new JSONObject(), dom = new JSONObject(), rev = new JSONObject();
        dids.forEach((did, r) -> d.put(did, new JSONObject().put("document", r.document()).put("controller", r.controller())
                .put("active", r.active())));
        domains.forEach((id, v) -> dom.put(id, new JSONArray(v)));
        revocations.forEach((did, list) -> {
            JSONArray a = new JSONArray();
            list.forEach(e -> a.put(new JSONObject().put("key", Codec.b64(e.key())).put("proof", Codec.b64(e.proof()))
                    .put("reason", e.reason()).put("by", e.by())));
            rev.put(did, a);
        });
        return new JSONObject().put("governance", governance).put("dids", d).put("domains", dom)
                .put("issuerDomain", new JSONObject(issuerDomain)).put("accredited", new JSONArray(accredited))
                .put("crossTrust", new JSONArray(crossTrust)).put("revocations", rev);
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
        require(!revokedKeys.contains(issuerDid + "|" + Codec.hex(key)), "RevocationRegistry: already revoked");
        append(issuerDid, new RevocationEntry(key.clone(), proof.clone(), reason, from.address()));
    }

    private void append(String issuerDid, RevocationEntry e) {
        revokedKeys.add(issuerDid + "|" + Codec.hex(e.key()));
        revocations.computeIfAbsent(issuerDid, k -> new ArrayList<>()).add(e);
    }

    @Override
    public synchronized List<RevocationEntry> revocations(String issuerDid) {
        return List.copyOf(revocations.getOrDefault(issuerDid, List.of()));
    }
}
