package webui;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import org.json.JSONArray;
import org.json.JSONObject;

import PPSSI.ledger.Account;
import PPSSI.ledger.Ledger;

/**
 * Wraps a {@link Ledger} (in-memory or Ethereum) and records every smart-contract transaction,
 * successful or reverted, so the portals can show the blockchain activity.
 */
public class LoggingLedger implements Ledger {

    public record Tx(int n, Instant at, String contract, String function, String from, String args, boolean ok,
            String error, double ms, String caller, int callerLine, String callerCode) {
    }

    private final Ledger inner;
    private final List<Tx> log = new ArrayList<>();
    private static final int MAX = 500;

    public LoggingLedger(Ledger inner) {
        this.inner = inner;
    }

    /** The protocol method that sent the transaction, for example DomainAuthority.accredit. */
    private static StackWalker.StackFrame caller() {
        return StackWalker.getInstance().walk(s -> s.filter(f -> f.getClassName().startsWith("PPSSI.roles.")
                || f.getClassName().equals(Portal.class.getName())).findFirst().orElse(null));
    }

    private synchronized void record(String contract, String function, Account from, String args, boolean ok,
            String error, long ns) {
        StackWalker.StackFrame c = caller();
        log.add(new Tx(log.isEmpty() ? 1 : log.get(log.size() - 1).n() + 1, Instant.now(), contract, function,
                from.name(), args, ok, error, Math.round(ns / 1e4) / 100.0,
                c == null ? "" : c.getClassName() + "." + c.getMethodName(), c == null ? 0 : c.getLineNumber(),
                c == null ? "" : CodeCatalog.code(file(c.getClassName() + "."), c.getLineNumber())));
        if (log.size() > MAX) {
            log.remove(0);
        }
    }

    /** The source file of Class.method. */
    private static String file(String caller) {
        String cls = caller.substring(0, caller.lastIndexOf('.'));
        return cls.substring(cls.lastIndexOf('.') + 1) + ".java";
    }

    /** The whole log, for the data file. */
    public synchronized JSONArray export() {
        JSONArray a = toJSON(MAX);
        for (int i = 0; i < a.length(); i++) {
            a.getJSONObject(i).put("callerCode", log.get(log.size() - 1 - i).callerCode());
        }
        return a;
    }

    /** Puts a saved log back. If the project's code changed in between, each link moves to where its line is now. */
    public synchronized void restore(JSONArray saved) {
        for (int i = saved.length() - 1; i >= 0; i--) {
            JSONObject x = saved.getJSONObject(i);
            String caller = x.getString("caller"), code = x.getString("callerCode");
            log.add(new Tx(x.getInt("n"), Instant.parse(x.getString("at")), x.getString("contract"), x.getString("function"),
                    x.getString("from"), x.getString("args"), x.getBoolean("ok"), x.getString("error"), x.getDouble("ms"),
                    caller, caller.isEmpty() ? 0 : CodeCatalog.find(file(caller), x.getInt("callerLine"), code), code));
        }
    }

    private void tx(String contract, String function, Account from, String args, Runnable call) {
        long t = System.nanoTime();
        try {
            call.run();
            record(contract, function, from, args, true, null, System.nanoTime() - t);
        } catch (RuntimeException e) {
            record(contract, function, from, args, false, e.getMessage(), System.nanoTime() - t);
            throw e;
        }
    }

    public synchronized JSONArray toJSON(int last) {
        JSONArray a = new JSONArray();
        for (int i = log.size() - 1; i >= 0 && a.length() < last; i--) {
            Tx x = log.get(i);
            a.put(new JSONObject().put("n", x.n()).put("at", x.at().toString()).put("contract", x.contract())
                    .put("function", x.function()).put("from", x.from()).put("args", x.args()).put("ok", x.ok())
                    .put("error", x.error() == null ? "" : x.error()).put("ms", x.ms())
                    .put("caller", x.caller()).put("callerLine", x.callerLine()));
        }
        return a;
    }

    public synchronized int count() {
        return log.isEmpty() ? 0 : log.get(log.size() - 1).n();
    }

    private static <T> T read(Supplier<T> s) {
        return s.get();
    }

    // ---- DIDRegistry ----
    @Override
    public void registerDID(Account from, String did, String document) {
        tx("DIDRegistry", "register", from, did, () -> inner.registerDID(from, did, document));
    }

    @Override
    public void updateDID(Account from, String did, String document) {
        tx("DIDRegistry", "update", from, did, () -> inner.updateDID(from, did, document));
    }

    @Override
    public void deactivateDID(Account from, String did) {
        tx("DIDRegistry", "deactivate", from, did, () -> inner.deactivateDID(from, did));
    }

    @Override
    public DIDRecord resolveDID(String did) {
        return read(() -> inner.resolveDID(did));
    }

    // ---- TrustRegistry ----
    @Override
    public void registerDomain(Account governance, String domainId, String authorityAddress) {
        tx("TrustRegistry", "registerDomain", governance, domainId,
                () -> inner.registerDomain(governance, domainId, authorityAddress));
    }

    @Override
    public void setDomainActive(Account governance, String domainId, boolean active) {
        tx("TrustRegistry", "setDomainActive", governance, domainId + ", " + active,
                () -> inner.setDomainActive(governance, domainId, active));
    }

    @Override
    public void accreditIssuer(Account authority, String domainId, String issuerDid, String credentialType, boolean ok) {
        tx("TrustRegistry", "accreditIssuer", authority, issuerDid + ", " + credentialType + ", " + ok,
                () -> inner.accreditIssuer(authority, domainId, issuerDid, credentialType, ok));
    }

    @Override
    public void setCrossDomainTrust(Account authority, String verifierDomain, String issuerDomain,
            String credentialType, boolean trusted) {
        tx("TrustRegistry", "setCrossDomainTrust", authority,
                verifierDomain + " \u2190 " + issuerDomain + ", " + credentialType + ", " + trusted,
                () -> inner.setCrossDomainTrust(authority, verifierDomain, issuerDomain, credentialType, trusted));
    }

    @Override
    public DomainInfo domainAuthority(String domainId) {
        return read(() -> inner.domainAuthority(domainId));
    }

    @Override
    public boolean isAccredited(String issuerDid, String credentialType) {
        return read(() -> inner.isAccredited(issuerDid, credentialType));
    }

    @Override
    public boolean isTrusted(String verifierDomain, String issuerDomain, String credentialType) {
        return read(() -> inner.isTrusted(verifierDomain, issuerDomain, credentialType));
    }

    // ---- RevocationRegistry ----
    @Override
    public void revokeByIssuer(Account issuer, String issuerDid, byte[] key, int reason) {
        tx("RevocationRegistry", "revokeByIssuer", issuer, issuerDid + ", reason " + reason,
                () -> inner.revokeByIssuer(issuer, issuerDid, key, reason));
    }

    @Override
    public void reportLost(Account sender, String issuerDid, byte[] key, byte[] proof) {
        tx("RevocationRegistry", "reportLost", sender, issuerDid + ", with ownership proof",
                () -> inner.reportLost(sender, issuerDid, key, proof));
    }

    @Override
    public List<RevocationEntry> revocations(String issuerDid) {
        return read(() -> inner.revocations(issuerDid));
    }
}
