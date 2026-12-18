package webui;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import PPSSI.ledger.Account;
import PPSSI.ledger.InMemoryLedger;
import PPSSI.ledger.Ledger;
import PPSSI.roles.Consortium;
import PPSSI.roles.DomainAuthority;
import PPSSI.roles.Holder;
import PPSSI.roles.Issuer;
import PPSSI.roles.VerificationResult;
import PPSSI.roles.Verifier;

/**
 * "Try it yourself" part of the web demo. The visitor types a student's details, an issuer
 * (accredited JNTUA, or the unaccredited fake university) signs them with the real DisIMS
 * Issue algorithm inside a W3C Verifiable Credential, and the SBI bank (finance domain)
 * checks it with the real PPSSI-CDA cross-domain verifier. The visitor can edit the issued
 * credential before sending it, to see the bank's DisIMS Check catch the change.
 *
 * <p>Nothing is faked: the wallet makes a genuine selective-disclosure presentation from the
 * credential it holds, the visitor's edits are written into that presentation (exactly what a
 * cheating student would do), and {@link Verifier#verify} decides.
 */
public class TryItLab {

    public static final String TYPE = "DegreeCredential";
    /** The fields of the form, in credential order. */
    public static final List<String> FIELDS = List.of("name", "rollNumber", "degree", "graduationYear");
    private static final int MAX_LEN = 80;
    private static final int MAX_WALLETS = 50;

    private Ledger ledger;
    private Issuer jntua, fakeUniv;
    private Verifier bank;
    /** credential id -> the student's wallet that holds it (oldest first, capped). */
    private final LinkedHashMap<String, Holder> wallets = new LinkedHashMap<>();

    /** Same setup as steps 1 and 2 of the step-by-step demo, done once on first use. */
    private void setUp() {
        if (ledger != null) {
            return;
        }
        Account gov = Account.simulated("consortium");
        Ledger l = new InMemoryLedger(gov);
        Consortium consortium = new Consortium(gov, l);
        DomainAuthority education = new DomainAuthority("education", Account.simulated("education-authority"), l);
        DomainAuthority finance = new DomainAuthority("finance", Account.simulated("finance-authority"), l);
        for (DomainAuthority d : new DomainAuthority[] { education, finance }) {
            consortium.admitDomain(d);
            d.publish();
        }
        jntua = new Issuer("education", "jntua", Account.simulated("jntua"), l);
        jntua.register();
        education.accredit(jntua.did(), TYPE);
        fakeUniv = new Issuer("education", "fake-univ", Account.simulated("fake-univ"), l);
        fakeUniv.register(); // has a DID, never accredited
        bank = new Verifier("finance", "sbi-bank", Account.simulated("sbi-bank"), l);
        bank.register();
        finance.trust("education", TYPE);
        ledger = l;
    }

    public synchronized void reset() {
        ledger = null;
        wallets.clear();
    }

    /** The college signs the typed details. Body: {"issuer":"jntua"|"fake-univ","claims":{...}}. */
    public synchronized JSONObject issue(JSONObject body) {
        long t0 = System.nanoTime();
        setUp();
        long setupNs = System.nanoTime() - t0;
        boolean fake = "fake-univ".equals(body.optString("issuer", "jntua"));
        Issuer issuer = fake ? fakeUniv : jntua;
        JSONObject in = body.optJSONObject("claims");
        if (in == null) {
            throw new IllegalArgumentException("Fill in the student's details first.");
        }
        LinkedHashMap<String, String> claims = new LinkedHashMap<>();
        for (String f : FIELDS) {
            String v = in.optString(f, "").trim();
            if (v.isEmpty()) {
                throw new IllegalArgumentException("Please fill in " + label(f) + ".");
            }
            if (v.length() > MAX_LEN) {
                throw new IllegalArgumentException(label(f) + " is too long (" + MAX_LEN + " characters at most).");
            }
            claims.put(f, v);
        }
        if (!claims.get("graduationYear").matches("(19|20)\\d\\d")) {
            throw new IllegalArgumentException("Graduation year should be a year like 2027.");
        }

        Holder student = new Holder(claims.get("name"), Account.simulated("student-" + wallets.size()), ledger);
        long t = System.nanoTime();
        JSONObject request = student.requestCredential(issuer.did(), issuer.newIssuanceNonce());
        String vc = issuer.issue(request, TYPE, claims, LocalDate.now().plusYears(5));
        long issueNs = System.nanoTime() - t;
        t = System.nanoTime();
        String id = student.receive(vc); // DisIMS UserVerify in the wallet; throws if it fails
        long verifyNs = System.nanoTime() - t;
        wallets.put(id, student);
        if (wallets.size() > MAX_WALLETS) {
            Iterator<String> it = wallets.keySet().iterator();
            it.next();
            it.remove();
        }

        JSONObject full = new JSONObject(vc);
        boolean accredited = ledger.isAccredited(issuer.did(), TYPE);
        JSONArray timings = new JSONArray();
        if (setupNs > 1_000_000) {
            timings.put(timing("First-time setup (domains, DIDs, trust rule)", setupNs));
        }
        timings.put(timing("DisIMS Issue by " + (fake ? "fake university" : "JNTUA"), issueNs));
        timings.put(timing("UserVerify in the student's wallet", verifyNs));
        return new JSONObject()
                .put("ok", true)
                .put("credentialId", id)
                .put("issuer", issuer.did())
                .put("issuerName", fake ? "Fake University" : "JNTUA")
                .put("accredited", accredited)
                .put("userVerify", true)
                .put("credential", shorten(full).toString(2))
                .put("proofLength", full.getJSONObject("proof").getString("proofValue").length())
                .put("timings", timings);
    }

    /**
     * The student sends the certificate to the bank. Body: {"credentialId":..., "credential":
     * "(the wallet copy, maybe edited)", "disclose":["degree",...]}.
     */
    public synchronized JSONObject verify(JSONObject body) {
        String id = body.optString("credentialId", "");
        Holder student = wallets.get(id);
        if (ledger == null || student == null) {
            throw new IllegalStateException("Issue a certificate first.");
        }
        JSONObject edited;
        try {
            edited = new JSONObject(body.getString("credential"));
        } catch (Exception e) {
            throw new IllegalArgumentException("The certificate text is not valid JSON any more ("
                    + e.getMessage() + "). Press Restore original, or fix the text.");
        }
        List<String> disclose = new ArrayList<>();
        JSONArray a = body.optJSONArray("disclose");
        for (String f : FIELDS) {
            for (int i = 0; a != null && i < a.length(); i++) {
                if (f.equals(a.optString(i))) {
                    disclose.add(f);
                }
            }
        }

        JSONObject original = student.credential(id);
        JSONObject origSubject = original.getJSONObject("credentialSubject");
        JSONObject editSubject = edited.optJSONObject("credentialSubject");
        if (editSubject == null) {
            editSubject = new JSONObject();
        }

        // 1. the wallet makes a genuine presentation for this bank (fresh nonce, only the asked fields)
        long t = System.nanoTime();
        JSONObject req = bank.createRequest(TYPE, disclose.toArray(new String[0]));
        JSONObject vp = new JSONObject(student.present(req));
        long showNs = System.nanoTime() - t;

        // 2. whatever the visitor changed in the wallet copy goes into what is sent to the bank
        JSONObject sent = vp.getJSONArray("verifiableCredential").getJSONObject(0);
        JSONObject sentSubject = sent.getJSONObject("credentialSubject");
        JSONArray changes = new JSONArray();
        for (String k : new ArrayList<>(origSubject.keySet())) {
            String before = origSubject.get(k).toString();
            String after = editSubject.has(k) ? editSubject.get(k).toString() : null;
            if (after != null && after.equals(before)) {
                continue;
            }
            boolean shown = sentSubject.has(k);
            if (shown) {
                if (after == null) {
                    sentSubject.remove(k);
                } else {
                    sentSubject.put(k, after);
                }
            }
            changes.put(change(k, before, after, shown));
        }
        for (String k : editSubject.keySet()) {
            if (!origSubject.has(k)) { // a claim the college never signed, added by hand
                sentSubject.put(k, editSubject.get(k).toString());
                changes.put(change(k, null, editSubject.get(k).toString(), true));
            }
        }
        for (String k : new String[] { "issuer", "expirationDate" }) {
            String before = original.optString(k);
            String after = edited.optString(k, before);
            if (!after.equals(before)) {
                sent.put(k, after);
                changes.put(change(k, before, after, true));
            }
        }

        // 3. the bank decides, with the real cross-domain verifier
        t = System.nanoTime();
        VerificationResult r = bank.verify(vp.toString());
        long verifyNs = System.nanoTime() - t;

        boolean tamperSent = false, tamperHidden = false;
        for (int i = 0; i < changes.length(); i++) {
            if (changes.getJSONObject(i).getBoolean("sentToBank")) {
                tamperSent = true;
            } else {
                tamperHidden = true;
            }
        }
        String headline, reason;
        if (r.accepted()) {
            headline = "VALID";
            reason = tamperHidden
                    ? "Accepted. You changed a field the bank did not ask to see, so the edited value never reached the bank. Tick that field and send again."
                    : "The bank checked the college's signature and the cross-domain trust rules. Everything is genuine.";
        } else if (tamperSent) {
            headline = "TAMPERED";
            reason = "The certificate was changed after the college signed it, so the bank rejected it.";
        } else if ("trust".equals(r.failure().name())) {
            headline = "UNTRUSTED ISSUER";
            reason = "The issuer is not accredited by the education domain, so the bank rejected it.";
        } else {
            headline = "REJECTED";
            reason = r.failure().detail();
        }

        JSONArray checks = new JSONArray();
        for (VerificationResult.Step s : r.steps()) {
            checks.put(new JSONObject().put("name", s.name()).put("ok", s.ok()).put("detail", s.detail()));
        }
        JSONObject sees = new JSONObject();
        Map<String, String> shownToBank = r.accepted() ? r.disclosed() : new LinkedHashMap<>();
        if (!r.accepted()) {
            for (String k : sentSubject.keySet()) {
                shownToBank.put(k, sentSubject.get(k).toString());
            }
        }
        shownToBank.forEach(sees::put);
        JSONArray hidden = new JSONArray();
        for (String f : FIELDS) {
            if (!disclose.contains(f)) {
                hidden.put(f);
            }
        }
        return new JSONObject()
                .put("ok", true)
                .put("accepted", r.accepted())
                .put("headline", headline)
                .put("reason", reason)
                .put("bank", bank.did())
                .put("checks", checks)
                .put("sees", sees)
                .put("hidden", hidden)
                .put("changes", changes)
                .put("presentation", shorten(vp).toString(2))
                .put("timings", new JSONArray()
                        .put(timing("Show (wallet makes the proof)", showNs))
                        .put(timing("Cross-domain verify (bank)", verifyNs)));
    }

    private static JSONObject change(String field, String before, String after, boolean sent) {
        return new JSONObject().put("field", field).put("from", before == null ? JSONObject.NULL : before)
                .put("to", after == null ? JSONObject.NULL : after).put("sentToBank", sent);
    }

    private static JSONObject timing(String what, long nanos) {
        return new JSONObject().put("what", what).put("ms", Math.round(nanos / 1e5) / 10.0);
    }

    private static String label(String f) {
        return switch (f) {
            case "name" -> "the student's name";
            case "rollNumber" -> "the roll number";
            case "degree" -> "the degree";
            case "graduationYear" -> "the graduation year";
            default -> f;
        };
    }

    /** Copy for display: the long pairing-based proof values are shortened. */
    private static JSONObject shorten(JSONObject o) {
        JSONObject c = new JSONObject(o.toString());
        shortenIn(c);
        return c;
    }

    private static void shortenIn(Object x) {
        if (x instanceof JSONObject o) {
            for (String k : o.keySet()) {
                Object v = o.get(k);
                if ("proofValue".equals(k) && v instanceof String s && s.length() > 60) {
                    o.put(k, s.substring(0, 40) + "... (" + s.length() + " characters, DisIMS proof)");
                } else if ("pseudonym".equals(k) && v instanceof String s && s.length() > 40) {
                    o.put(k, s.substring(0, 24) + "...");
                } else {
                    shortenIn(v);
                }
            }
        } else if (x instanceof JSONArray a) {
            for (int i = 0; i < a.length(); i++) {
                shortenIn(a.get(i));
            }
        }
    }
}
