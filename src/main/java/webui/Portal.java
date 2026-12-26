package webui;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.json.JSONArray;
import org.json.JSONObject;

import PPSSI.did.DID;
import PPSSI.ledger.Account;
import PPSSI.ledger.EthereumLedger;
import PPSSI.ledger.InMemoryLedger;
import PPSSI.ledger.Ledger;
import PPSSI.ledger.LedgerException;
import PPSSI.roles.Consortium;
import PPSSI.roles.DomainAuthority;
import PPSSI.roles.Holder;
import PPSSI.roles.Issuer;
import PPSSI.roles.VerificationResult;
import PPSSI.roles.Verifier;

/**
 * Role portals of the PPSSI-CDA network. Every actor acts on its own:
 * <ul>
 * <li>the consortium admits domains;</li>
 * <li>any organisation registers a DID in its domain and applies for accreditation;</li>
 * <li>each domain authority approves or rejects applications and sets which credential types
 * its domain accepts from other domains;</li>
 * <li>a holder asks an organisation for a credential, which the organisation issues;</li>
 * <li>a verifier publishes a request; the holder chooses a credential and what to reveal;</li>
 * <li>the verifier's result comes only from {@link Verifier#verify}: signatures and the
 * on-chain registries. Nothing in this class tells the verifier what the answer should be.</li>
 * </ul>
 * The data is saved in a {@link DataStore} after every change. Deleting something erases it here (keys, personal
 * details, records), while the ledger is append-only: it gets one more transaction, a revocation or a
 * deactivation, and its history stays.
 */
public class Portal {

    private static final int MAX_LEN = 80;
    private static final int LIMIT = 200;

    // ---------------------------------------------------------------- state

    private record Domain(String id, DomainAuthority authority, Instant admitted) {
    }

    private static final class Org {
        String id, name, domain, role, did;
        Account account;
        Issuer issuer;
        Verifier verifier;
        Instant created;
    }

    private static final class Application {
        int id;
        String orgId, type, status = "pending", note = "";
        Instant at;
    }

    private static final class IssueRequest {
        int id;
        String walletId, orgId, type, status = "pending", credentialId;
        JSONObject request;
        Instant at;
    }

    private static final class Wallet {
        String id, name;
        Holder holder;
        Account account;
        final List<String> credentials = new ArrayList<>();
    }

    private static final class IssuedCredential {
        String id, orgId, walletId, type, status = "active";
        JSONObject claims, vc;
        Instant at;
    }

    private static final class VerifyRequest {
        int id;
        String verifierId, type, status = "open", walletId, credentialId;
        List<String> attrs;
        JSONObject request, result;
        Instant at;
    }

    private LoggingLedger ledger;
    private InMemoryLedger registries; // what the ledger wraps, when it is not Ethereum
    private Consortium consortium;
    private EthereumLedger eth;
    private int nextEthAccount;
    private final String ethFile;
    private final DataStore store;
    private final Map<String, Domain> domains = new LinkedHashMap<>();
    /** Deleted domains: suspended on the ledger, where a domain cannot be removed. Admitting the name again brings it back. */
    private final Map<String, Domain> removedDomains = new LinkedHashMap<>();
    private final Map<String, Org> orgs = new LinkedHashMap<>();
    private final List<Application> applications = new ArrayList<>();
    private final List<IssueRequest> issueRequests = new ArrayList<>();
    private final Map<String, Wallet> wallets = new LinkedHashMap<>();
    private final Map<String, IssuedCredential> issued = new LinkedHashMap<>();
    private final List<VerifyRequest> verifyRequests = new ArrayList<>();
    private int seq = 1;

    /** @param ethPropertiesFile null for the in-memory ledger, else ppssi-eth.properties of a deployed chain */
    public Portal(String ethPropertiesFile) {
        this(ethPropertiesFile, null);
    }

    /** @param dataFolder where the data is saved, or null to keep it in memory only */
    public Portal(String ethPropertiesFile, Path dataFolder) {
        this.ethFile = ethPropertiesFile;
        this.store = dataFolder == null ? null
                : new DataStore(dataFolder, ethPropertiesFile == null ? "portal.json" : "portal-ethereum.json");
    }

    /** Frees the data file for another server. */
    public synchronized void close() {
        if (store != null) {
            store.close();
        }
    }

    private Account newAccount(String name) {
        if (eth != null) {
            return eth.account(nextEthAccount++, name);
        }
        return Account.simulated(name + "#" + (seq++));
    }

    private void ensureStarted() {
        if (ledger != null) {
            return;
        }
        Ledger base;
        Account gov;
        if (ethFile != null) {
            try {
                eth = EthereumLedger.fromProperties(ethFile);
            } catch (Exception e) {
                throw new IllegalStateException("Cannot reach the Ethereum chain in " + ethFile + ": " + e.getMessage());
            }
        }
        JSONObject saved = store == null ? null : store.load();
        if (saved != null && restored(saved)) {
            return;
        }
        if (eth != null) {
            nextEthAccount = 0;
            gov = newAccount("Consortium");
            base = eth;
        } else {
            gov = newAccount("Consortium");
            registries = new InMemoryLedger(gov);
            base = registries;
        }
        ledger = new LoggingLedger(base);
        consortium = new Consortium(gov, ledger);
        for (String d : new String[] { "education", "healthcare", "finance", "government" }) {
            admit(d);
        }
    }

    public synchronized void reset() {
        if (eth != null) {
            throw new IllegalStateException("On the Ethereum chain the contracts keep their state: restart the chain "
                    + "(npx hardhat node) and deploy again to start from zero.");
        }
        if (store != null) {
            store.delete();
        }
        clear();
    }

    private void clear() {
        ledger = null;
        domains.clear();
        removedDomains.clear();
        orgs.clear();
        applications.clear();
        issueRequests.clear();
        wallets.clear();
        issued.clear();
        verifyRequests.clear();
        CertificateImage.NAMES.clear();
    }

    // ---------------------------------------------------------------- saved data

    private static JSONObject accountJSON(Account a) {
        return new JSONObject().put("name", a.name()).put("address", a.address());
    }

    /** On Ethereum the private key is not saved: it is looked up again in the properties file. */
    private Account account(JSONObject o) {
        String name = o.getString("name"), address = o.getString("address");
        return eth != null ? eth.account(address, name) : new Account(name, address, null);
    }

    private static JSONArray domainsJSON(Map<String, Domain> map) {
        JSONArray a = new JSONArray();
        map.values().forEach(d -> a.put(new JSONObject().put("authority", d.authority().toJSON())
                .put("account", accountJSON(d.authority().account())).put("admitted", d.admitted().toString())));
        return a;
    }

    /** Everything that is needed to go on after a restart. */
    private JSONObject snapshot() {
        JSONObject s = new JSONObject().put("seq", seq).put("nextEthAccount", nextEthAccount)
                .put("consortium", accountJSON(consortium.account())).put("log", ledger.export())
                .put("domains", domainsJSON(domains)).put("removedDomains", domainsJSON(removedDomains))
                .put("names", new JSONObject(CertificateImage.NAMES));
        s.put("ledger", eth != null ? new JSONObject().put("chain", eth.describe()) : registries.toJSON());
        JSONArray os = new JSONArray(), as = new JSONArray(), ws = new JSONArray(), ir = new JSONArray(), is = new JSONArray(),
                vr = new JSONArray();
        for (Org o : orgs.values()) {
            os.put(new JSONObject().put("id", o.id).put("name", o.name).put("domain", o.domain).put("role", o.role)
                    .put("did", o.did).put("account", accountJSON(o.account)).put("created", o.created.toString())
                    .put("keys", o.issuer != null ? o.issuer.toJSON() : o.verifier.toJSON()));
        }
        for (Application a : applications) {
            as.put(new JSONObject().put("id", a.id).put("org", a.orgId).put("type", a.type).put("status", a.status)
                    .put("note", a.note).put("at", a.at.toString()));
        }
        for (Wallet w : wallets.values()) {
            ws.put(new JSONObject().put("id", w.id).put("name", w.name).put("account", accountJSON(w.account))
                    .put("holder", w.holder.toJSON()).put("credentials", new JSONArray(w.credentials)));
        }
        for (IssueRequest r : issueRequests) {
            ir.put(new JSONObject().put("id", r.id).put("wallet", r.walletId).put("org", r.orgId).put("type", r.type)
                    .put("status", r.status).put("credential", r.credentialId).put("request", r.request).put("at", r.at.toString()));
        }
        for (IssuedCredential c : issued.values()) {
            is.put(new JSONObject().put("id", c.id).put("org", c.orgId).put("wallet", c.walletId).put("type", c.type)
                    .put("status", c.status).put("claims", c.claims).put("vc", c.vc).put("at", c.at.toString()));
        }
        for (VerifyRequest r : verifyRequests) {
            JSONObject result = r.result == null ? null : new JSONObject(r.result.toString());
            if (result != null) {
                result.getJSONArray("checks").forEach(c -> ((JSONObject) c).put("code",
                        CodeCatalog.code("Verifier.java", ((JSONObject) c).getInt("line"))));
            }
            vr.put(new JSONObject().put("id", r.id).put("verifier", r.verifierId).put("type", r.type).put("status", r.status)
                    .put("wallet", r.walletId).put("credential", r.credentialId).put("attributes", new JSONArray(r.attrs))
                    .put("request", r.request).put("result", result).put("at", r.at.toString()));
        }
        return s.put("orgs", os).put("applications", as).put("wallets", ws).put("issueRequests", ir).put("issued", is)
                .put("verifyRequests", vr);
    }

    /** Continues with the saved data; false when it cannot be used, and then a new network starts. */
    private boolean restored(JSONObject saved) {
        try {
            restore(saved);
            return true;
        } catch (RuntimeException e) {
            clear();
            store.setAside("The saved data could not be used (" + e.getMessage() + ")");
            return false;
        }
    }

    private void restore(JSONObject s) {
        if (eth == null) {
            registries = InMemoryLedger.fromJSON(s.getJSONObject("ledger"));
        }
        LoggingLedger l = new LoggingLedger(eth != null ? eth : registries);
        l.restore(s.getJSONArray("log"));
        seq = s.getInt("seq");
        nextEthAccount = s.getInt("nextEthAccount");
        consortium = new Consortium(account(s.getJSONObject("consortium")), l);
        restoreDomains(s.getJSONArray("domains"), domains, l);
        restoreDomains(s.getJSONArray("removedDomains"), removedDomains, l);
        JSONObject names = s.getJSONObject("names");
        names.keySet().forEach(did -> CertificateImage.NAMES.put(did, names.getString(did)));
        for (Object x : s.getJSONArray("orgs")) {
            JSONObject j = (JSONObject) x;
            Org o = new Org();
            o.id = j.getString("id");
            o.name = j.getString("name");
            o.domain = j.getString("domain");
            o.role = j.getString("role");
            o.did = j.getString("did");
            o.account = account(j.getJSONObject("account"));
            o.created = Instant.parse(j.getString("created"));
            if (o.role.equals("issuer")) {
                o.issuer = Issuer.fromJSON(j.getJSONObject("keys"), o.account, l);
            } else {
                o.verifier = Verifier.fromJSON(j.getJSONObject("keys"), o.account, l);
            }
            orgs.put(o.id, o);
        }
        for (Object x : s.getJSONArray("applications")) {
            JSONObject j = (JSONObject) x;
            Application a = new Application();
            a.id = j.getInt("id");
            a.orgId = j.getString("org");
            a.type = j.getString("type");
            a.status = j.getString("status");
            a.note = j.getString("note");
            a.at = Instant.parse(j.getString("at"));
            applications.add(a);
        }
        for (Object x : s.getJSONArray("wallets")) {
            JSONObject j = (JSONObject) x;
            Wallet w = new Wallet();
            w.id = j.getString("id");
            w.name = j.getString("name");
            w.account = account(j.getJSONObject("account"));
            w.holder = Holder.fromJSON(j.getJSONObject("holder"), w.account, l);
            j.getJSONArray("credentials").forEach(c -> w.credentials.add((String) c));
            wallets.put(w.id, w);
        }
        for (Object x : s.getJSONArray("issueRequests")) {
            JSONObject j = (JSONObject) x;
            IssueRequest r = new IssueRequest();
            r.id = j.getInt("id");
            r.walletId = j.getString("wallet");
            r.orgId = j.getString("org");
            r.type = j.getString("type");
            r.status = j.getString("status");
            r.credentialId = j.optString("credential", null);
            r.request = j.getJSONObject("request");
            r.at = Instant.parse(j.getString("at"));
            issueRequests.add(r);
        }
        for (Object x : s.getJSONArray("issued")) {
            JSONObject j = (JSONObject) x;
            IssuedCredential c = new IssuedCredential();
            c.id = j.getString("id");
            c.orgId = j.getString("org");
            c.walletId = j.getString("wallet");
            c.type = j.getString("type");
            c.status = j.getString("status");
            c.claims = j.getJSONObject("claims");
            c.vc = j.getJSONObject("vc");
            c.at = Instant.parse(j.getString("at"));
            issued.put(c.id, c);
        }
        for (Object x : s.getJSONArray("verifyRequests")) {
            JSONObject j = (JSONObject) x;
            VerifyRequest r = new VerifyRequest();
            r.id = j.getInt("id");
            r.verifierId = j.getString("verifier");
            r.type = j.getString("type");
            r.status = j.getString("status");
            r.walletId = j.optString("wallet", null);
            r.credentialId = j.optString("credential", null);
            r.attrs = new ArrayList<>();
            j.getJSONArray("attributes").forEach(a -> r.attrs.add((String) a));
            r.request = j.getJSONObject("request");
            r.result = j.optJSONObject("result");
            if (r.result != null) {
                r.result.getJSONArray("checks").forEach(x2 -> { // the line that decided it, where it is in today's code
                    JSONObject c = (JSONObject) x2;
                    c.put("line", CodeCatalog.find("Verifier.java", c.getInt("line"), (String) c.remove("code")));
                });
            }
            r.at = Instant.parse(j.getString("at"));
            verifyRequests.add(r);
        }
        ledger = l; // only now: everything was read
    }

    private void restoreDomains(JSONArray saved, Map<String, Domain> into, Ledger l) {
        for (Object x : saved) {
            JSONObject j = (JSONObject) x;
            DomainAuthority a = DomainAuthority.fromJSON(j.getJSONObject("authority"), account(j.getJSONObject("account")), l);
            Ledger.DIDRecord r = l.resolveDID(DID.domainDid(a.domainId()));
            if (r == null || !r.controller().equalsIgnoreCase(a.account().address())
                    || !new JSONObject(r.document()).toString().contains(a.params().toJSON().getString("g"))) {
                throw new IllegalStateException("it belongs to another blockchain, for example one that was restarted");
            }
            into.put(a.domainId(), new Domain(a.domainId(), a, Instant.parse(j.getString("admitted"))));
        }
    }

    // ---------------------------------------------------------------- helpers

    private static String text(JSONObject in, String key, String what) {
        String v = in.optString(key, "").trim();
        if (v.isEmpty()) {
            throw new IllegalArgumentException("Please fill in " + what + ".");
        }
        if (v.length() > MAX_LEN) {
            throw new IllegalArgumentException(what + " is too long (" + MAX_LEN + " characters at most).");
        }
        return v;
    }

    private static String slug(String name) {
        String s = name.toLowerCase().replaceAll("[^a-z0-9]+", "-").replaceAll("(^-+|-+$)", "");
        return s.isEmpty() ? "org" : s.length() > 40 ? s.substring(0, 40) : s;
    }

    private Org org(String id) {
        Org o = orgs.get(id);
        if (o == null) {
            throw new IllegalArgumentException("Unknown organisation.");
        }
        return o;
    }

    private Wallet wallet(String id) {
        Wallet w = wallets.get(id);
        if (w == null) {
            throw new IllegalArgumentException("Unknown wallet.");
        }
        return w;
    }

    private static void cap(List<?> l) {
        while (l.size() > LIMIT) {
            l.remove(0);
        }
    }

    private String orgName(String did) {
        for (Org o : orgs.values()) {
            if (o.did.equals(did)) {
                return o.name;
            }
        }
        return CertificateImage.NAMES.getOrDefault(did, did); // a deleted organisation
    }

    private static JSONObject timing(String what, long ns) {
        return new JSONObject().put("what", what).put("ms", Math.round(ns / 1e5) / 10.0);
    }

    // ---------------------------------------------------------------- consortium

    private void admit(String domainId) {
        Account a = newAccount(Character.toUpperCase(domainId.charAt(0)) + domainId.substring(1) + " authority");
        DomainAuthority auth = new DomainAuthority(domainId, a, ledger);
        consortium.admitDomain(auth);
        auth.publish();
        domains.put(domainId, new Domain(domainId, auth, Instant.now()));
    }

    public synchronized JSONObject admitDomain(JSONObject in) {
        ensureStarted();
        String id = slug(text(in, "domain", "the domain name"));
        if (domains.containsKey(id)) {
            throw new IllegalArgumentException("Domain '" + id + "' is already admitted.");
        }
        if (removedDomains.containsKey(id)) { // it is still on the ledger, with its authority and trust rules
            ledger.setDomainActive(consortium.account(), id, true);
            domains.put(id, removedDomains.remove(id));
        } else {
            admit(id);
        }
        return state();
    }

    public synchronized JSONObject setDomainActive(JSONObject in) {
        ensureStarted();
        String id = in.optString("domain");
        if (!domains.containsKey(id)) {
            throw new IllegalArgumentException("Unknown domain.");
        }
        if (in.optBoolean("active")) {
            ledger.setDomainActive(consortium.account(), id, true);
        } else {
            consortium.suspendDomain(id);
        }
        return state();
    }

    // ---------------------------------------------------------------- organisations

    public synchronized JSONObject registerOrg(JSONObject in) {
        ensureStarted();
        String name = text(in, "name", "the organisation's name");
        String domain = in.optString("domain");
        if (!domains.containsKey(domain)) {
            throw new IllegalArgumentException("Choose a domain.");
        }
        String role = "verifier".equals(in.optString("role")) ? "verifier" : "issuer";
        for (Org o : orgs.values()) {
            if (o.domain.equals(domain) && o.role.equals(role) && o.name.equalsIgnoreCase(name)) {
                throw new IllegalArgumentException(name + " is already registered in the " + domain + " domain.");
            }
        }
        String base = slug(name), id = base;
        for (int i = 2; orgs.containsKey(domain + ":" + id) || ledger.resolveDID(DID.entityDid(domain, id)) != null; i++) {
            id = base + "-" + i;
        }
        Org o = new Org();
        o.id = domain + ":" + id;
        o.name = name;
        o.domain = domain;
        o.role = role;
        o.account = newAccount(name);
        o.created = Instant.now();
        long t = System.nanoTime();
        if (role.equals("issuer")) {
            o.issuer = new Issuer(domain, id, o.account, ledger); // DisIMS CKeyGen
            o.issuer.register();
            o.did = o.issuer.did();
        } else {
            o.verifier = new Verifier(domain, id, o.account, ledger);
            o.verifier.register();
            o.did = o.verifier.did();
        }
        long ns = System.nanoTime() - t;
        CertificateImage.NAMES.put(o.did, name);
        orgs.put(o.id, o);
        return state().put("created", o.id).put("timings", new JSONArray().put(timing(
                role.equals("issuer") ? "CKeyGen + DID registered on the DIDRegistry" : "DID registered on the DIDRegistry", ns)));
    }

    public synchronized JSONObject apply(JSONObject in) {
        ensureStarted();
        Org o = org(in.optString("org"));
        if (o.issuer == null) {
            throw new IllegalArgumentException("Only issuing organisations apply for accreditation.");
        }
        String type = in.optString("type");
        if (type.equals("all")) { // every type of the domain it is not accredited for and has not asked for yet
            for (CredentialCatalog.Type t : CredentialCatalog.ofDomain(o.domain)) {
                if (!ledger.isAccredited(o.did, t.id()) && !isPending(o, t.id())) {
                    addApplication(o, t.id());
                }
            }
            return state();
        }
        CredentialCatalog.Type t = CredentialCatalog.get(type);
        if (t == null || !t.domain().equals(o.domain)) {
            throw new IllegalArgumentException("Choose a credential type of the " + o.domain + " domain.");
        }
        if (isPending(o, type)) {
            throw new IllegalArgumentException("An application for " + t.title() + " is already waiting.");
        }
        addApplication(o, type);
        return state();
    }

    private boolean isPending(Org o, String type) {
        return applications.stream()
                .anyMatch(a -> a.orgId.equals(o.id) && a.type.equals(type) && a.status.equals("pending"));
    }

    private void addApplication(Org o, String type) {
        Application a = new Application();
        a.id = seq++;
        a.orgId = o.id;
        a.type = type;
        a.at = Instant.now();
        applications.add(a);
        cap(applications);
    }

    // ---------------------------------------------------------------- domain authorities

    public synchronized JSONObject decide(JSONObject in) {
        ensureStarted();
        int id = in.optInt("application");
        Application a = applications.stream().filter(x -> x.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown application."));
        if (!a.status.equals("pending")) {
            throw new IllegalArgumentException("This application was already decided.");
        }
        Org o = org(a.orgId);
        boolean approve = in.optBoolean("approve");
        if (approve) {
            domains.get(o.domain).authority().accredit(o.did, a.type);
        }
        a.status = approve ? "approved" : "rejected";
        a.note = in.optString("note", "");
        return state();
    }

    public synchronized JSONObject withdraw(JSONObject in) {
        ensureStarted();
        Org o = org(in.optString("org"));
        domains.get(o.domain).authority().withdrawAccreditation(o.did, in.optString("type"));
        for (Application a : applications) {
            if (a.orgId.equals(o.id) && a.type.equals(in.optString("type")) && a.status.equals("approved")) {
                a.status = "withdrawn";
            }
        }
        return state();
    }

    public synchronized JSONObject setTrust(JSONObject in) {
        ensureStarted();
        Domain d = domains.get(in.optString("domain"));
        String from = in.optString("issuerDomain"), type = in.optString("type");
        if (d == null || !domains.containsKey(from) || CredentialCatalog.get(type) == null) {
            throw new IllegalArgumentException("Unknown domain or credential type.");
        }
        if (in.optBoolean("trusted")) {
            d.authority().trust(from, type);
        } else {
            d.authority().distrust(from, type);
        }
        return state();
    }

    // ---------------------------------------------------------------- wallets and issuance

    public synchronized JSONObject createWallet(JSONObject in) {
        ensureStarted();
        Wallet w = new Wallet();
        w.name = text(in, "name", "your name");
        w.id = "w" + (seq++);
        w.account = newAccount(w.name + " (wallet)");
        w.holder = new Holder(w.name, w.account, ledger);
        wallets.put(w.id, w);
        return state().put("created", w.id);
    }

    public synchronized JSONObject requestCredential(JSONObject in) {
        ensureStarted();
        Wallet w = wallet(in.optString("wallet"));
        Org o = org(in.optString("org"));
        if (o.issuer == null) {
            throw new IllegalArgumentException(o.name + " does not issue credentials.");
        }
        String type = in.optString("type");
        CredentialCatalog.Type t = CredentialCatalog.get(type);
        if (t == null || !t.domain().equals(o.domain)) {
            throw new IllegalArgumentException("Choose a credential type of " + o.name + "'s domain.");
        }
        IssueRequest r = new IssueRequest();
        r.id = seq++;
        r.walletId = w.id;
        r.orgId = o.id;
        r.type = type;
        r.at = Instant.now();
        // the wallet makes a fresh key for this credential and proves it owns it
        r.request = w.holder.requestCredential(o.did, o.issuer.newIssuanceNonce());
        issueRequests.add(r);
        cap(issueRequests);
        return state();
    }

    public synchronized JSONObject issue(JSONObject in) {
        ensureStarted();
        int id = in.optInt("request");
        IssueRequest r = issueRequests.stream().filter(x -> x.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown request."));
        if (!r.status.equals("pending")) {
            throw new IllegalArgumentException("This request was already handled.");
        }
        Org o = org(r.orgId);
        if (!in.optBoolean("approve", true)) {
            r.status = "rejected";
            return state();
        }
        CredentialCatalog.Type t = CredentialCatalog.get(r.type);
        JSONObject c = in.optJSONObject("claims");
        if (c == null) {
            c = new JSONObject();
        }
        LinkedHashMap<String, String> claims = new LinkedHashMap<>();
        for (String f : t.fields()) {
            claims.put(f, text(c, f, CredentialCatalog.label(f)));
        }
        CredentialCatalog.validate(t, claims);
        Wallet w = wallet(r.walletId);
        long t0 = System.nanoTime();
        String vc = o.issuer.issue(r.request, r.type, claims, LocalDate.now().plusYears(t.validYears())); // DisIMS Issue
        long issueNs = System.nanoTime() - t0;
        t0 = System.nanoTime();
        String credId = w.holder.receive(vc); // DisIMS UserVerify in the wallet
        long uvNs = System.nanoTime() - t0;
        IssuedCredential ic = new IssuedCredential();
        ic.id = credId;
        ic.orgId = o.id;
        ic.walletId = w.id;
        ic.type = r.type;
        ic.claims = new JSONObject(claims);
        ic.vc = new JSONObject(vc);
        ic.at = Instant.now();
        issued.put(credId, ic);
        w.credentials.add(credId);
        r.status = "issued";
        r.credentialId = credId;
        return state().put("timings", new JSONArray().put(timing("DisIMS Issue by " + o.name, issueNs))
                .put(timing("UserVerify in " + w.name + "'s wallet", uvNs)));
    }

    public synchronized JSONObject certificate(JSONObject in) {
        ensureStarted();
        IssuedCredential ic = issued.get(in.optString("credential"));
        if (ic == null) {
            throw new IllegalArgumentException("Unknown credential.");
        }
        CertificateImage.Rendered r = CertificateImage.issue(ic.vc);
        JSONObject boxes = new JSONObject();
        r.boxes().forEach((k, b) -> boxes.put(k, new JSONArray().put(b.x).put(b.y).put(b.width).put(b.height)));
        return new JSONObject().put("ok", true).put("png", CertificateImage.toPngBase64(r.image())).put("boxes", boxes)
                .put("file", slug(CredentialCatalog.title(ic.type)) + "-" + slug(wallet(ic.walletId).name) + ".png");
    }

    public synchronized JSONObject revoke(JSONObject in) {
        ensureStarted();
        IssuedCredential ic = issued.get(in.optString("credential"));
        if (ic == null) {
            throw new IllegalArgumentException("Unknown credential.");
        }
        boolean byHolder = "holder".equals(in.optString("by"));
        try {
            if (byHolder) {
                wallet(ic.walletId).holder.reportLost(ic.id);
            } else {
                org(ic.orgId).issuer.revoke(ic.id, Ledger.ISSUER_REVOKED);
            }
        } catch (LedgerException e) {
            throw new IllegalStateException("Already cancelled: " + e.getMessage());
        }
        ic.status = byHolder ? "reported lost" : "revoked";
        return state();
    }

    // ---------------------------------------------------------------- verification

    public synchronized JSONObject newVerifyRequest(JSONObject in) {
        ensureStarted();
        Org o = org(in.optString("org"));
        if (o.verifier == null) {
            throw new IllegalArgumentException(o.name + " is not a verifying organisation.");
        }
        CredentialCatalog.Type t = CredentialCatalog.get(in.optString("type"));
        if (t == null) {
            throw new IllegalArgumentException("Choose a credential type.");
        }
        List<String> attrs = new ArrayList<>();
        JSONArray a = in.optJSONArray("attributes");
        for (String f : t.fields()) {
            for (int i = 0; a != null && i < a.length(); i++) {
                if (f.equals(a.optString(i))) {
                    attrs.add(f);
                }
            }
        }
        if (attrs.isEmpty()) {
            throw new IllegalArgumentException("Tick at least one detail you need.");
        }
        VerifyRequest r = new VerifyRequest();
        r.id = seq++;
        r.verifierId = o.id;
        r.type = t.id();
        r.attrs = attrs;
        r.at = Instant.now();
        r.request = o.verifier.createRequest(t.id(), attrs.toArray(new String[0])); // fresh nonce, 5 minutes
        verifyRequests.add(r);
        cap(verifyRequests);
        return state();
    }

    /** The holder answers a request with the credential and extra details it chose. */
    public synchronized JSONObject respond(JSONObject in) {
        ensureStarted();
        int id = in.optInt("request");
        VerifyRequest r = verifyRequests.stream().filter(x -> x.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown request."));
        if (!r.status.equals("open")) {
            throw new IllegalArgumentException("This request was already answered.");
        }
        Wallet w = wallet(in.optString("wallet"));
        String credId = in.optString("credential");
        if (!w.credentials.contains(credId)) {
            throw new IllegalArgumentException("Choose one of your credentials.");
        }
        JSONObject req = new JSONObject(r.request.toString());
        Set<String> share = new LinkedHashSet<>(r.attrs);
        JSONArray extra = in.optJSONArray("extra");
        for (int i = 0; extra != null && i < extra.length(); i++) {
            share.add(extra.getString(i));
        }
        req.put("requiredAttributes", new JSONArray(new ArrayList<>(share)));
        long t0 = System.nanoTime();
        String vp = w.holder.present(req, credId); // DisIMS Show, bound to the verifier and nonce
        long showNs = System.nanoTime() - t0;
        r.walletId = w.id;
        r.credentialId = credId;
        r.status = "answered";
        r.result = verifyAndExplain(org(r.verifierId), vp);
        JSONObject verifyTime = r.result.getJSONArray("timings").getJSONObject(0);
        r.result.put("timings", new JSONArray().put(timing("Show in " + w.name + "'s wallet", showNs)).put(verifyTime));
        return state().put("result", r.result);
    }

    /** Runs the verifier and turns its first failed step into a headline. */
    private JSONObject verifyAndExplain(Org verifier, String vp) {
        long t0 = System.nanoTime();
        VerificationResult res = verifier.verifier.verify(vp);
        long ns = System.nanoTime() - t0;
        JSONObject vc = new JSONObject(vp).getJSONArray("verifiableCredential").getJSONObject(0);
        String issuerDid = vc.optString("issuer");
        String type = vc.optJSONArray("type") == null ? "" : vc.getJSONArray("type").optString(1);
        String issuerDomain = issuerDid.startsWith("did:ppssi:") ? issuerDid.split(":")[2] : "?";
        String headline, reason;
        VerificationResult.Step f = res.failure();
        if (res.accepted()) {
            headline = "VALID";
            reason = "Signed by " + orgName(issuerDid) + ", accredited in the " + issuerDomain + " domain, accepted by the "
                    + verifier.domain + " domain, and not revoked.";
        } else {
            String d = f.detail();
            switch (f.name()) {
                case "binding" -> {
                    headline = d.contains("expired") ? "REQUEST EXPIRED" : "REPLAY REJECTED";
                    reason = d;
                }
                case "issuer DID" -> {
                    headline = "UNKNOWN ISSUER";
                    reason = d;
                }
                case "trust" -> {
                    if (d.contains("not an accredited")) {
                        headline = "ISSUER NOT ACCREDITED";
                        reason = orgName(issuerDid) + " has a DID in the " + issuerDomain
                                + " domain, but the " + issuerDomain + " authority has not accredited it for "
                                + CredentialCatalog.title(type) + " (TrustRegistry).";
                    } else if (d.contains("does not accept")) {
                        headline = "DOMAIN NOT TRUSTED";
                        reason = "The " + verifier.domain + " domain has no trust rule for " + CredentialCatalog.title(type)
                                + " from the " + issuerDomain + " domain (TrustRegistry).";
                    } else {
                        headline = "WRONG CERTIFICATE";
                        reason = d;
                    }
                }
                case "disclosure" -> {
                    headline = "MISSING DETAILS";
                    reason = d;
                }
                case "expiry" -> {
                    headline = "EXPIRED";
                    reason = d;
                }
                case "DisIMS Check" -> {
                    headline = "TAMPERED";
                    reason = "The signature does not match the details received: they were changed after signing.";
                }
                case "revocation" -> {
                    headline = "REVOKED";
                    reason = "This certificate is on the RevocationRegistry: " + d.replace("credential was ", "") + ".";
                }
                default -> {
                    headline = "REJECTED";
                    reason = d;
                }
            }
        }
        JSONArray checks = new JSONArray();
        for (VerificationResult.Step s : res.steps()) {
            checks.put(new JSONObject().put("name", s.name()).put("ok", s.ok()).put("detail", s.detail())
                    .put("line", s.line()));
        }
        JSONObject disclosed = new JSONObject();
        res.disclosed().forEach(disclosed::put);
        if (!res.accepted()) {
            JSONObject subject = vc.optJSONObject("credentialSubject");
            if (subject != null) {
                for (String k : subject.keySet()) {
                    disclosed.put(k, subject.get(k).toString());
                }
            }
        }
        return new JSONObject().put("accepted", res.accepted()).put("headline", headline).put("reason", reason)
                .put("checks", checks).put("disclosed", disclosed).put("issuer", issuerDid).put("issuerName", orgName(issuerDid))
                .put("type", type).put("timings", new JSONArray().put(timing("Cross-domain verification", ns)));
    }

    /**
     * A verifier checks a certificate picture. The picture carries the signed credential in its
     * security strip; the holder's wallet then proves ownership with a fresh presentation to this
     * verifier (in real use, the holder confirms on their phone).
     */
    public synchronized JSONObject photo(JSONObject in) {
        ensureStarted();
        Org v = org(in.optString("org"));
        if (v.verifier == null) {
            throw new IllegalArgumentException(v.name + " is not a verifying organisation.");
        }
        java.awt.image.BufferedImage img = CertificateImage.read(in.optString("image", ""));
        if (img == null) {
            throw new IllegalArgumentException("This file is not a picture (use the PNG downloaded from a wallet).");
        }
        JSONArray checks = new JSONArray();
        String hidden = CertificateImage.extract(img);
        JSONObject out = new JSONObject().put("ok", true);
        if (hidden == null) {
            checks.put(new JSONObject().put("name", "security strip").put("ok", false)
                    .put("detail", "no signed credential in the picture (another picture, a screenshot, a JPEG copy or a painted-over strip)"));
            return out.put("accepted", false).put("headline", "NOT A SIGNED CERTIFICATE")
                    .put("reason", "Nothing in this picture is signed, so nobody can prove who issued it.")
                    .put("checks", checks).put("markedPng", CertificateImage.toPngBase64(img));
        }
        JSONObject vc = new JSONObject(hidden);
        checks.put(new JSONObject().put("name", "security strip").put("ok", true).put("detail", "signed W3C credential found, id " + vc.optString("id")));
        List<CertificateImage.Change> diffs = CertificateImage.compare(CertificateImage.render(vc), img);
        if (diffs.isEmpty()) {
            checks.put(new JSONObject().put("name", "picture").put("ok", true).put("detail", "every pixel matches the signed values"));
        } else {
            List<String> names = new ArrayList<>();
            diffs.forEach(c -> c.fields().forEach(x -> {
                if (!names.contains(x)) {
                    names.add(CredentialCatalog.label(x));
                }
            }));
            checks.put(new JSONObject().put("name", "picture").put("ok", false)
                    .put("detail", diffs.size() + " area(s) changed after signing" + (names.isEmpty() ? "" : " (" + String.join(", ", names) + ")")));
        }
        IssuedCredential ic = issued.get(vc.optString("id"));
        JSONObject inner = null;
        if (ic != null) {
            Wallet w = wallet(ic.walletId);
            CredentialCatalog.Type t = CredentialCatalog.get(ic.type);
            JSONObject req = v.verifier.createRequest(ic.type, t.fields().toArray(new String[0]));
            // [Algorithm P8.3] Certificate Image Check: the wallet proves ownership, then P6 checks everything
            inner = verifyAndExplain(v, w.holder.present(req, ic.id));
            for (int i = 0; i < inner.getJSONArray("checks").length(); i++) {
                checks.put(inner.getJSONArray("checks").get(i));
            }
        } else {
            checks.put(new JSONObject().put("name", "holder").put("ok", false).put("detail", "no wallet on this network holds credential " + vc.optString("id")));
        }
        String headline, reason;
        boolean accepted = false;
        if (!diffs.isEmpty()) {
            headline = "TAMPERED";
            reason = "The picture was edited after it was signed. The changed area is boxed in red.";
        } else if (inner == null) {
            headline = "HOLDER NOT FOUND";
            reason = "No wallet on this network holds this certificate (it may have been deleted), so ownership cannot be proven.";
        } else {
            headline = inner.getString("headline");
            reason = inner.getString("reason");
            // [Algorithm P8.4] Certificate Image Check: VALID only when the picture and all 7 checks pass
            accepted = inner.getBoolean("accepted");
        }
        java.awt.image.BufferedImage marked = diffs.isEmpty() ? img : CertificateImage.markChanges(img, diffs);
        return out.put("accepted", accepted).put("headline", headline).put("reason", reason).put("checks", checks)
                .put("issuerName", orgName(vc.optString("issuer"))).put("markedPng", CertificateImage.toPngBase64(marked));
    }

    // ---------------------------------------------------------------- deleting

    public synchronized JSONObject deleteDomain(JSONObject in) {
        ensureStarted();
        String id = in.optString("domain");
        if (!domains.containsKey(id)) {
            throw new IllegalArgumentException("Unknown domain.");
        }
        long members = orgs.values().stream().filter(o -> o.domain.equals(id)).count();
        if (members > 0) {
            throw new IllegalArgumentException("The " + id + " domain still has " + members + " organisation"
                    + (members == 1 ? "" : "s") + ". Delete " + (members == 1 ? "it" : "them") + " first, on the Organisation page.");
        }
        if (ledger.domainAuthority(id).active()) {
            consortium.suspendDomain(id);
        }
        removedDomains.put(id, domains.remove(id));
        return state();
    }

    public synchronized JSONObject deleteOrg(JSONObject in) {
        ensureStarted();
        Org o = org(in.optString("org"));
        if (o.issuer != null) {
            o.issuer.deactivate(); // from here every verifier refuses what it signed
        } else {
            o.verifier.deactivate();
        }
        issued.values().stream().filter(c -> c.orgId.equals(o.id)).toList().forEach(this::eraseCredential);
        issueRequests.stream().filter(r -> r.orgId.equals(o.id)).toList().forEach(this::eraseIssueRequest);
        applications.removeIf(a -> a.orgId.equals(o.id));
        verifyRequests.removeIf(r -> r.verifierId.equals(o.id));
        orgs.remove(o.id);
        return state();
    }

    public synchronized JSONObject deleteWallet(JSONObject in) {
        ensureStarted();
        Wallet w = wallet(in.optString("wallet"));
        for (String id : List.copyOf(w.credentials)) {
            cancelByHolder(issued.get(id));
            eraseCredential(issued.get(id));
        }
        issueRequests.stream().filter(r -> r.walletId.equals(w.id)).toList().forEach(this::eraseIssueRequest);
        wallets.remove(w.id);
        return state();
    }

    /** An active certificate is cancelled on the RevocationRegistry first, so a copy of it is worth nothing. */
    public synchronized JSONObject deleteCredential(JSONObject in) {
        ensureStarted();
        IssuedCredential ic = issued.get(in.optString("credential"));
        if (ic == null) {
            throw new IllegalArgumentException("Unknown credential.");
        }
        if ("holder".equals(in.optString("by"))) {
            cancelByHolder(ic);
        } else if (ic.status.equals("active")) {
            org(ic.orgId).issuer.revoke(ic.id, Ledger.ISSUER_REVOKED);
        }
        eraseCredential(ic);
        return state();
    }

    private void cancelByHolder(IssuedCredential ic) {
        // in a suspended domain nothing is accepted and no key can be read; erasing the credential is enough
        if (ic.status.equals("active") && ledger.domainAuthority(org(ic.orgId).domain).active()) {
            wallet(ic.walletId).holder.reportLost(ic.id);
            ic.status = "reported lost";
        }
    }

    private void eraseCredential(IssuedCredential ic) {
        Wallet w = wallet(ic.walletId);
        w.holder.forget(ic.id);
        w.credentials.remove(ic.id);
        org(ic.orgId).issuer.forget(ic.id);
        issueRequests.removeIf(r -> ic.id.equals(r.credentialId));
        issued.remove(ic.id);
    }

    public synchronized JSONObject deleteApplication(JSONObject in) {
        ensureStarted();
        int id = in.optInt("application");
        if (!applications.removeIf(a -> a.id == id)) {
            throw new IllegalArgumentException("Unknown application.");
        }
        return state();
    }

    public synchronized JSONObject deleteIssueRequest(JSONObject in) {
        ensureStarted();
        int id = in.optInt("request");
        eraseIssueRequest(issueRequests.stream().filter(r -> r.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown request.")));
        return state();
    }

    private void eraseIssueRequest(IssueRequest r) {
        if (!r.status.equals("issued")) {
            org(r.orgId).issuer.cancelRequest(r.request.getString("nonce"));
            wallet(r.walletId).holder.cancelRequest(r.request.getString("holderKey"));
        }
        issueRequests.remove(r);
    }

    public synchronized JSONObject deleteVerifyRequest(JSONObject in) {
        ensureStarted();
        int id = in.optInt("request");
        VerifyRequest r = verifyRequests.stream().filter(x -> x.id == id).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown request."));
        org(r.verifierId).verifier.cancelRequest(r.request.getString("nonce"));
        verifyRequests.remove(r);
        return state();
    }

    // ---------------------------------------------------------------- state for the pages

    public synchronized JSONObject state() {
        ensureStarted();
        JSONObject s = new JSONObject().put("ok", true)
                .put("ledger", eth != null ? "Ethereum: " + eth.describe() : "In-memory ledger (same rules as the Solidity contracts)")
                .put("ethereum", eth != null);
        JSONArray ds = new JSONArray();
        for (Domain d : domains.values()) {
            Ledger.DomainInfo info = ledger.domainAuthority(d.id());
            JSONArray types = new JSONArray();
            CredentialCatalog.ofDomain(d.id()).forEach(t -> types.put(t.id()));
            JSONArray trusts = new JSONArray();
            for (CredentialCatalog.Type t : CredentialCatalog.all()) {
                if (!t.domain().equals(d.id()) && domains.containsKey(t.domain())) {
                    trusts.put(new JSONObject().put("issuerDomain", t.domain()).put("type", t.id())
                            .put("trusted", ledger.isTrusted(d.id(), t.domain(), t.id())));
                }
            }
            ds.put(new JSONObject().put("id", d.id()).put("did", DID.domainDid(d.id())).put("active", info.active())
                    .put("authority", d.authority().account().address()).put("types", types).put("trust", trusts));
        }
        s.put("domains", ds);
        JSONArray types = new JSONArray();
        for (CredentialCatalog.Type t : CredentialCatalog.all()) {
            JSONArray f = new JSONArray();
            t.fields().forEach(x -> {
                CredentialCatalog.Field d = CredentialCatalog.field(x);
                f.put(new JSONObject().put("id", x).put("label", d.label()).put("kind", d.kind()).put("example", d.example())
                        .put("options", new JSONArray(d.options())));
            });
            types.put(new JSONObject().put("id", t.id()).put("domain", t.domain()).put("title", t.title())
                    .put("validYears", t.validYears()).put("fields", f));
        }
        s.put("types", types);
        JSONArray os = new JSONArray();
        for (Org o : orgs.values()) {
            JSONArray acc = new JSONArray();
            if (o.issuer != null) {
                CredentialCatalog.ofDomain(o.domain).forEach(t -> {
                    if (ledger.isAccredited(o.did, t.id())) {
                        acc.put(t.id());
                    }
                });
            }
            os.put(new JSONObject().put("id", o.id).put("name", o.name).put("domain", o.domain).put("role", o.role)
                    .put("did", o.did).put("address", o.account.address()).put("accredited", acc));
        }
        s.put("orgs", os);
        JSONArray as = new JSONArray();
        for (Application a : applications) {
            as.put(new JSONObject().put("id", a.id).put("org", a.orgId).put("orgName", orgs.get(a.orgId).name)
                    .put("domain", orgs.get(a.orgId).domain).put("type", a.type).put("status", a.status).put("at", a.at.toString()));
        }
        s.put("applications", as);
        JSONArray ws = new JSONArray();
        for (Wallet w : wallets.values()) {
            JSONArray cs = new JSONArray();
            for (String id : w.credentials) {
                IssuedCredential ic = issued.get(id);
                cs.put(credJSON(ic));
            }
            ws.put(new JSONObject().put("id", w.id).put("name", w.name).put("credentials", cs));
        }
        s.put("wallets", ws);
        JSONArray ir = new JSONArray();
        for (IssueRequest r : issueRequests) {
            ir.put(new JSONObject().put("id", r.id).put("wallet", r.walletId).put("walletName", wallets.get(r.walletId).name)
                    .put("org", r.orgId).put("orgName", orgs.get(r.orgId).name).put("type", r.type).put("status", r.status)
                    .put("credential", r.credentialId == null ? "" : r.credentialId).put("at", r.at.toString()));
        }
        s.put("issueRequests", ir);
        JSONArray is = new JSONArray();
        issued.values().forEach(ic -> is.put(credJSON(ic)));
        s.put("issued", is);
        JSONArray vr = new JSONArray();
        for (VerifyRequest r : verifyRequests) {
            vr.put(new JSONObject().put("id", r.id).put("verifier", r.verifierId).put("verifierName", orgs.get(r.verifierId).name)
                    .put("verifierDomain", orgs.get(r.verifierId).domain).put("type", r.type).put("attributes", new JSONArray(r.attrs))
                    .put("status", r.status).put("wallet", r.walletId == null ? "" : r.walletId)
                    .put("walletName", r.walletId == null ? "" : wallets.containsKey(r.walletId) ? wallets.get(r.walletId).name : "a deleted wallet")
                    .put("credential", r.credentialId == null ? "" : r.credentialId)
                    .put("expires", r.request.getString("expires")).put("nonce", r.request.getString("nonce"))
                    .put("result", r.result == null ? JSONObject.NULL : r.result).put("at", r.at.toString()));
        }
        s.put("verifyRequests", vr);
        s.put("transactions", ledger.toJSON(60)).put("txCount", ledger.count());
        return s;
    }

    private JSONObject credJSON(IssuedCredential ic) {
        return new JSONObject().put("id", ic.id).put("org", ic.orgId).put("orgName", orgs.get(ic.orgId).name)
                .put("issuerDomain", orgs.get(ic.orgId).domain).put("issuerDid", orgs.get(ic.orgId).did)
                .put("wallet", ic.walletId).put("walletName", wallets.get(ic.walletId).name).put("type", ic.type)
                .put("title", CredentialCatalog.title(ic.type)).put("claims", ic.claims).put("status", ic.status)
                .put("issuerAccredited", ledger.isAccredited(orgs.get(ic.orgId).did, ic.type))
                .put("expires", ic.vc.optString("expirationDate").substring(0, 10)).put("at", ic.at.toString());
    }

    /** These change nothing that has to be kept. */
    private static final Set<String> READ_ONLY = Set.of("state", "certificate", "photo");

    /** POST /api/portal/{action}. The data is saved after every action, also after one that a contract refused. */
    public synchronized JSONObject handle(String action, JSONObject in) {
        boolean starting = ledger == null;
        JSONObject out;
        try {
            out = run(action, in);
        } finally {
            if (store != null && ledger != null && (starting || !READ_ONLY.contains(action))) {
                store.save(snapshot());
            }
        }
        return store == null ? out : out.put("storage", store.status());
    }

    private JSONObject run(String action, JSONObject in) {
        return switch (action) {
            case "state" -> state();
            case "reset" -> {
                reset();
                yield state();
            }
            case "admit-domain" -> admitDomain(in);
            case "domain-active" -> setDomainActive(in);
            case "register" -> registerOrg(in);
            case "apply" -> apply(in);
            case "decide" -> decide(in);
            case "withdraw" -> withdraw(in);
            case "trust" -> setTrust(in);
            case "wallet" -> createWallet(in);
            case "request-credential" -> requestCredential(in);
            case "issue" -> issue(in);
            case "certificate" -> certificate(in);
            case "revoke" -> revoke(in);
            case "delete-domain" -> deleteDomain(in);
            case "delete-org" -> deleteOrg(in);
            case "delete-application" -> deleteApplication(in);
            case "delete-wallet" -> deleteWallet(in);
            case "delete-request" -> deleteIssueRequest(in);
            case "delete-credential" -> deleteCredential(in);
            case "delete-verify-request" -> deleteVerifyRequest(in);
            case "verify-request" -> newVerifyRequest(in);
            case "respond" -> respond(in);
            case "photo" -> photo(in);
            default -> throw new java.util.NoSuchElementException();
        };
    }
}
