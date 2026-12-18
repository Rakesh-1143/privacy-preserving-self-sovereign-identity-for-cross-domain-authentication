package webui;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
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
    /** credential id -> the organisation that issued it (needed to revoke it). */
    private final Map<String, Issuer> issuedBy = new HashMap<>();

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
        issuedBy.clear();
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
        issuedBy.put(id, issuer);
        if (wallets.size() > MAX_WALLETS) {
            Iterator<String> it = wallets.keySet().iterator();
            issuedBy.remove(it.next());
            it.remove();
        }

        JSONObject full = new JSONObject(vc);
        t = System.nanoTime();
        CertificateImage.Rendered picture = CertificateImage.issue(full);
        String png = CertificateImage.toPngBase64(picture.image());
        long pictureNs = System.nanoTime() - t;
        JSONObject boxes = new JSONObject();
        picture.boxes().forEach((k, b) -> boxes.put(k, new JSONArray().put(b.x).put(b.y).put(b.width).put(b.height)));
        boolean accredited = ledger.isAccredited(issuer.did(), TYPE);
        JSONArray timings = new JSONArray();
        if (setupNs > 1_000_000) {
            timings.put(timing("First-time setup (domains, DIDs, trust rule)", setupNs));
        }
        timings.put(timing("DisIMS Issue by " + (fake ? "fake university" : "JNTUA"), issueNs));
        timings.put(timing("UserVerify in the student's wallet", verifyNs));
        timings.put(timing("Certificate picture drawn, credential hidden in its security strip", pictureNs));
        return new JSONObject()
                .put("certificatePng", png)
                .put("fieldBoxes", boxes)
                .put("claims", new JSONObject(claims))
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
        } else if ("revocation".equals(r.failure().name())) {
            headline = "REVOKED";
            reason = "The certificate was cancelled on the blockchain (" + r.failure().detail().replace("credential was ", "")
                    + "), so the bank rejected it.";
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

    /**
     * Certificate photo check. Body: {"image":"data:image/png;base64,..."}. The bank reads the
     * credential hidden in the picture, lets the real cross-domain verifier check it, and compares
     * the picture with the certificate drawn from the signed values.
     */
    public synchronized JSONObject verifyPhoto(JSONObject body) {
        String data = body.optString("image", "");
        if (data.isEmpty()) {
            throw new IllegalArgumentException("Choose a certificate picture first.");
        }
        long t = System.nanoTime();
        java.awt.image.BufferedImage img = CertificateImage.read(data);
        if (img == null) {
            throw new IllegalArgumentException("This file is not a picture (use PNG or JPG).");
        }
        String hidden = CertificateImage.extract(img);
        long readNs = System.nanoTime() - t;
        JSONArray checks = new JSONArray();
        JSONObject out = new JSONObject().put("ok", true).put("bank", bank == null ? "" : bank.did())
                .put("width", img.getWidth()).put("height", img.getHeight());
        if (hidden == null) {
            checks.put(check("security strip", false, img.getWidth() == CertificateImage.W
                    && img.getHeight() == CertificateImage.H
                            ? "no signed credential found in the security strip (it was painted over, or the picture was re-saved as JPEG)"
                            : "no signed credential found (picture is " + img.getWidth() + " x " + img.getHeight()
                                    + "; a PPSSI-CDA certificate is " + CertificateImage.W + " x " + CertificateImage.H + ")"));
            return out.put("accepted", false).put("headline", "FAKE")
                    .put("reason", "This picture does not carry a PPSSI-CDA digital signature, so nobody can prove who issued it. The bank rejects it.")
                    .put("checks", checks).put("changes", new JSONArray()).put("sees", new JSONObject())
                    .put("markedPng", CertificateImage.toPngBase64(img))
                    .put("timings", new JSONArray().put(timing("Read the security strip", readNs)));
        }
        JSONObject vc;
        try {
            vc = new JSONObject(hidden);
        } catch (Exception e) {
            checks.put(check("security strip", false, "hidden data is not a credential"));
            return out.put("accepted", false).put("headline", "FAKE").put("reason", "The hidden data is not a W3C credential.")
                    .put("checks", checks).put("changes", new JSONArray()).put("sees", new JSONObject())
                    .put("markedPng", CertificateImage.toPngBase64(img)).put("timings", new JSONArray());
        }
        checks.put(check("security strip", true, "signed W3C credential found (" + hidden.length() + " characters), id "
                + vc.optString("id")));

        // 1. the picture must be exactly the certificate the signed values give
        t = System.nanoTime();
        CertificateImage.Rendered expected = CertificateImage.render(vc);
        List<CertificateImage.Change> diffs = CertificateImage.compare(expected, img);
        long compareNs = System.nanoTime() - t;
        JSONArray pixelChanges = new JSONArray();
        for (CertificateImage.Change c : diffs) {
            pixelChanges.put(new JSONObject().put("fields", new JSONArray(c.fields()))
                    .put("box", new JSONArray().put(c.box().x).put(c.box().y).put(c.box().width).put(c.box().height)));
        }
        if (diffs.isEmpty()) {
            checks.put(check("picture", true, "every pixel matches the certificate drawn from the signed values"));
        } else {
            List<String> names = new ArrayList<>();
            for (CertificateImage.Change c : diffs) {
                for (String f : c.fields()) {
                    if (!names.contains(f)) {
                        names.add(f);
                    }
                }
            }
            checks.put(check("picture", false, diffs.size() + " area(s) of the picture were changed after signing"
                    + (names.isEmpty() ? "" : " (" + String.join(", ", labels(names)) + ")")));
        }

        // 2. the real PPSSI-CDA verifier checks the hidden credential (signature, trust, revocation)
        String id = vc.optString("id");
        JSONObject inner = null;
        if (ledger != null && wallets.containsKey(id)) {
            inner = verify(new JSONObject().put("credentialId", id).put("credential", hidden)
                    .put("disclose", new JSONArray(FIELDS)));
            for (int i = 0; i < inner.getJSONArray("checks").length(); i++) {
                checks.put(inner.getJSONArray("checks").get(i));
            }
        } else {
            checks.put(check("wallet", false, "no student wallet holds credential " + id
                    + " (issue a new certificate on this server)"));
        }

        String headline, reason;
        boolean accepted = false;
        if (!diffs.isEmpty()) {
            headline = "TAMPERED";
            reason = "The picture was edited after the college signed it. The changed area is boxed in red.";
        } else if (inner == null) {
            headline = "NOT VERIFIED";
            reason = "The certificate's owner is not known to this server (it was issued before a restart), so it cannot be presented.";
        } else {
            headline = inner.getString("headline");
            reason = inner.getString("reason");
            accepted = inner.getBoolean("accepted");
            if (accepted) {
                reason = "The college's signature, the cross-domain trust rules, the revocation list and every pixel of the picture all check out.";
            }
        }
        java.awt.image.BufferedImage marked = diffs.isEmpty() ? img : CertificateImage.markChanges(img, diffs);
        JSONArray timings = new JSONArray().put(timing("Read the security strip", readNs))
                .put(timing("Compare picture with signed values", compareNs));
        if (inner != null) {
            JSONArray it = inner.getJSONArray("timings");
            for (int i = 0; i < it.length(); i++) {
                timings.put(it.get(i));
            }
        }
        JSONObject sees = new JSONObject();
        JSONObject subject = vc.optJSONObject("credentialSubject");
        if (subject != null) {
            for (String f : FIELDS) {
                if (subject.has(f)) {
                    sees.put(f, subject.get(f).toString());
                }
            }
        }
        return out.put("accepted", accepted).put("headline", headline).put("reason", reason).put("checks", checks)
                .put("changes", pixelChanges).put("sees", sees).put("issuer", vc.optString("issuer"))
                .put("markedPng", CertificateImage.toPngBase64(marked)).put("timings", timings);
    }

    /**
     * Cancel a certificate on the (simulated) blockchain. Body: {"credentialId":..., "by":"issuer"|"holder"}.
     * "issuer": the college revokes a wrongly issued certificate. "holder": the student reports it lost.
     */
    public synchronized JSONObject revoke(JSONObject body) {
        String id = body.optString("credentialId", "");
        Holder student = wallets.get(id);
        Issuer issuer = issuedBy.get(id);
        if (ledger == null || student == null || issuer == null) {
            throw new IllegalStateException("Issue a certificate first.");
        }
        boolean byHolder = "holder".equals(body.optString("by", "issuer"));
        long t = System.nanoTime();
        try {
            if (byHolder) {
                student.reportLost(id);
            } else {
                issuer.revoke(id, PPSSI.ledger.Ledger.ISSUER_REVOKED);
            }
        } catch (PPSSI.ledger.LedgerException e) {
            throw new IllegalStateException("This certificate is already cancelled (" + e.getMessage() + ").");
        }
        long ns = System.nanoTime() - t;
        return new JSONObject().put("ok", true).put("by", byHolder ? "holder" : "issuer")
                .put("message", byHolder
                        ? "The student published this certificate's key with a proof of ownership (RevocationRegistry.reportLost)."
                        : "The college published this certificate's key (RevocationRegistry.revokeByIssuer).")
                .put("revocations", ledger.revocations(issuer.did()).size())
                .put("timings", new JSONArray().put(timing(byHolder ? "Report lost (smart contract)" : "Revoke (smart contract)", ns)));
    }

    private static JSONObject check(String name, boolean ok, String detail) {
        return new JSONObject().put("name", name).put("ok", ok).put("detail", detail);
    }

    private static List<String> labels(List<String> fields) {
        List<String> out = new ArrayList<>();
        for (String f : fields) {
            out.add(switch (f) {
                case "name" -> "name";
                case "rollNumber" -> "roll number";
                case "degree" -> "degree";
                case "graduationYear" -> "graduation year";
                default -> f;
            });
        }
        return out;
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
