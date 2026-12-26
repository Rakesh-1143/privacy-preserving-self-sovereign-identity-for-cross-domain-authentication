package webui;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONObject;

import PPSSI.ledger.Account;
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
 * The proposed work: the same story run through the PPSSI-CDA roles (consortium, domain
 * authorities, issuers, holder wallet, cross-domain verifier) on the in-memory ledger,
 * which enforces the same rules as the Solidity contracts. Mirrors PPSSI.demo.PPSSIDemo.
 */
public class PPSSIScenario extends Scenario {

    private Ledger ledger;
    private DomainAuthority education, finance, healthcare;
    private Issuer jntua, apollo, fakeUniv;
    private Verifier bank, bank2;
    private Holder student;
    private String degreeId;
    private String vp1;
    private VerificationResult r1;
    private List<String> shownAttrs;

    @Override
    protected void clear() {
        ledger = null;
        student = null;
        vp1 = null;
        r1 = null;
    }

    private static StepResult verdict(int step, VerificationResult r, boolean wantAccepted, String summary) {
        boolean acc = r.accepted();
        StepResult s = new StepResult(step, acc ? "ACCEPTED" : "REJECTED", acc == wantAccepted ? "ok" : "weak",
                summary);
        for (VerificationResult.Step st : r.steps()) {
            s.check(st.name(), st.ok(), st.detail(), st.line());
        }
        return s;
    }

    private VerificationResult present(Holder h, Verifier v, String type, String... attrs) {
        return v.verify(h.present(v.createRequest(type, attrs)));
    }

    @Override
    protected StepResult doStep(int step, List<String> disclose) throws Exception {
        LinkedHashMap<String, String> claims = degreeClaims();
        long t;
        switch (step) {
            case 1: {
                Account gov = Account.simulated("consortium");
                ledger = new InMemoryLedger(gov);
                t = System.nanoTime();
                Consortium consortium = new Consortium(gov, ledger);
                education = new DomainAuthority("education", Account.simulated("education-authority"), ledger);
                finance = new DomainAuthority("finance", Account.simulated("finance-authority"), ledger);
                healthcare = new DomainAuthority("healthcare", Account.simulated("healthcare-authority"), ledger);
                StepResult r = new StepResult(1, "DONE", "info",
                        "The consortium admits 3 domains; each runs DisIMS Setup and publishes a DID document.");
                for (DomainAuthority d : new DomainAuthority[] { education, finance, healthcare }) {
                    consortium.admitDomain(d);
                    d.publish();
                    r.line("did:ppssi:" + d.domainId() + " published with its own (g, w, v, h, u)");
                }
                return r.line("Any organisation in any domain can look these parameters up on the ledger.")
                        .time("Setup of 3 domains + publish", System.nanoTime() - t);
            }
            case 2: {
                t = System.nanoTime();
                jntua = new Issuer("education", "jntua", Account.simulated("jntua"), ledger);
                jntua.register();
                education.accredit(jntua.did(), "DegreeCredential");
                apollo = new Issuer("healthcare", "apollo", Account.simulated("apollo"), ledger);
                apollo.register();
                healthcare.accredit(apollo.did(), "MedicalFitnessCredential");
                fakeUniv = new Issuer("education", "new-college", Account.simulated("new-college"), ledger);
                fakeUniv.register(); // registered a DID, never accredited
                bank = new Verifier("finance", "sbi-bank", Account.simulated("sbi-bank"), ledger);
                bank.register();
                bank2 = new Verifier("finance", "hdfc-bank", Account.simulated("hdfc-bank"), ledger);
                bank2.register();
                // [Algorithm P3.3] Cross-Domain Trust Rule: finance accepts degrees, it does not accept medical data
                finance.trust("education", "DegreeCredential");
                long d = System.nanoTime() - t;
                return new StepResult(2, "DONE", "info",
                        "Organisations get DIDs; JNTUA is accredited; finance trusts degrees from education.")
                        .line("Issuer: " + jntua.did() + " (accredited for DegreeCredential)")
                        .line("Issuer: " + apollo.did() + " (accredited for MedicalFitnessCredential)")
                        .line("Issuer: " + fakeUniv.did() + " (DID only, NOT accredited)")
                        .line("Banks: " + bank.did() + ", " + bank2.did())
                        .line("Trust rule: finance accepts education/DegreeCredential = "
                                + ledger.isTrusted("finance", "education", "DegreeCredential"))
                        .line("Trust rule: finance accepts healthcare/MedicalFitnessCredential = "
                                + ledger.isTrusted("finance", "healthcare", "MedicalFitnessCredential"))
                        .time("DIDs + accreditation + trust rule", d);
            }
            case 3: {
                student = new Holder("Student", Account.simulated("student"), ledger);
                t = System.nanoTime();
                JSONObject req = student.requestCredential(jntua.did(), jntua.newIssuanceNonce());
                String vc = jntua.issue(req, "DegreeCredential", claims, LocalDate.now().plusYears(5));
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                degreeId = student.receive(vc); // throws if DisIMS UserVerify fails
                long d2 = System.nanoTime() - t;
                JSONObject o = new JSONObject(vc);
                JSONObject shortVc = new JSONObject()
                        .put("@context", o.get("@context"))
                        .put("id", o.get("id"))
                        .put("type", o.get("type"))
                        .put("issuer", o.get("issuer"))
                        .put("expirationDate", o.get("expirationDate"))
                        .put("credentialSubject", o.get("credentialSubject"))
                        .put("credentialStatus", o.opt("credentialStatus"))
                        .put("proof", new JSONObject().put("type", o.getJSONObject("proof").get("type"))
                                .put("proofValue", "(DisIMS credential, " + o.getJSONObject("proof")
                                        .getString("proofValue").length() + " characters)"));
                return new StepResult(3, "TRUE", "ok",
                        "JNTUA issues the degree as a W3C Verifiable Credential; the wallet's UserVerify says true.")
                        .line("Credential " + degreeId)
                        .line("The student uses a fresh key for this certificate (no shared key across organisations).")
                        .json("W3C Verifiable Credential (proof shortened)", shortVc.toString(2))
                        .time("Issue (with holder key proof)", d1).time("UserVerify in wallet", d2);
            }
            case 4: {
                shownAttrs = wanted(disclose);
                JSONObject req = bank.createRequest("DegreeCredential", shownAttrs.toArray(new String[0]));
                t = System.nanoTime();
                vp1 = student.present(req);
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                r1 = bank.verify(vp1);
                long d2 = System.nanoTime() - t;
                Map<String, String> seen = new LinkedHashMap<>(r1.disclosed());
                return verdict(4, r1, true, "SBI bank (finance domain) verifies a degree from the education domain: "
                        + (r1.accepted() ? "accepted." : "rejected."))
                        .sees(seen, hiddenOf(shownAttrs))
                        .line("The bank also learns the issuer " + r1.issuer() + " and that the degree is not expired.")
                        .time("Show (wallet)", d1).time("Cross-domain verify (bank)", d2);
            }
            case 5: {
                t = System.nanoTime();
                VerificationResult r2 = present(student, bank, "DegreeCredential", "degree");
                long d = System.nanoTime() - t;
                boolean same = r2.pseudonym() != null && r2.pseudonym().equals(r1.pseudonym());
                return new StepResult(5, same ? "LINKED" : "NEW PSEUDONYM", same ? "weak" : "ok",
                        "A second presentation uses a new pseudonym (accepted: " + r2.accepted() + ").")
                        .line("pseudonym 1 = " + r1.pseudonym().substring(0, 20) + "...")
                        .line("pseudonym 2 = " + r2.pseudonym().substring(0, 20) + "...")
                        .line("Same? " + same + ". The bank cannot link the two visits.")
                        .time("Show + verify", d);
            }
            case 6: {
                LinkedHashMap<String, String> med = new LinkedHashMap<>();
                med.put("fitForWork", "yes");
                student.receive(apollo.issue(student.requestCredential(apollo.did(), apollo.newIssuanceNonce()),
                        "MedicalFitnessCredential", med, LocalDate.now().plusYears(1)));
                t = System.nanoTime();
                VerificationResult r = present(student, bank, "MedicalFitnessCredential", "fitForWork");
                long d = System.nanoTime() - t;
                return verdict(6, r, false,
                        "Cross-domain trust rules work: the bank accepted the education degree in step 4, and here "
                                + (r.accepted() ? "accepts" : "refuses") + " a health certificate it does not trust.")
                        .line("The bank looked up the education domain's parameters from its DID document (step 4).")
                        .line("A valid medical certificate from Apollo (healthcare) is refused, because finance has no trust rule for it.")
                        .time("Show + verify", d);
            }
            case 7: {
                t = System.nanoTime();
                VerificationResult again = bank.verify(vp1);
                long d = System.nanoTime() - t;
                bank2.createRequest("DegreeCredential", "degree");
                VerificationResult fwd = bank2.verify(vp1);
                boolean bad = again.accepted() || fwd.accepted();
                StepResult s = new StepResult(7, bad ? "ACCEPTED" : "REJECTED", bad ? "weak" : "ok",
                        bad ? "The old presentation was accepted again." : "Replay and forwarding are both refused.")
                        .line("Same presentation sent again to SBI: " + (again.accepted() ? "ACCEPTED" : "REJECTED")
                                + (again.failure() != null ? " (" + again.failure().detail() + ")" : ""))
                        .line("Forwarded by SBI to HDFC: " + (fwd.accepted() ? "ACCEPTED" : "REJECTED")
                                + (fwd.failure() != null ? " (" + fwd.failure().detail() + ")" : ""));
                return s.time("Verify (replayed)", d);
            }
            case 8: {
                JSONObject forged = new JSONObject(
                        student.present(bank.createRequest("DegreeCredential", "degree")));
                forged.getJSONArray("verifiableCredential").getJSONObject(0).getJSONObject("credentialSubject")
                        .put("degree", "PhD");
                t = System.nanoTime();
                VerificationResult r = bank.verify(forged.toString());
                long d = System.nanoTime() - t;
                return verdict(8, r, false, "The degree is changed to PhD: " + (r.accepted() ? "accepted." : "rejected."))
                        .time("Verify (altered)", d);
            }
            case 9: {
                Holder mallory = new Holder("Mallory", Account.simulated("mallory"), ledger);
                LinkedHashMap<String, String> fakeClaims = new LinkedHashMap<>();
                fakeClaims.put("degree", "B.Tech CSE");
                mallory.receive(fakeUniv.issue(mallory.requestCredential(fakeUniv.did(), fakeUniv.newIssuanceNonce()),
                        "DegreeCredential", fakeClaims, LocalDate.now().plusYears(5)));
                t = System.nanoTime();
                VerificationResult r = present(mallory, bank, "DegreeCredential", "degree");
                long d = System.nanoTime() - t;
                return verdict(9, r, false, "A degree from an unaccredited college: " + (r.accepted() ? "accepted." : "rejected."))
                        .line("The college registered a DID, but the education authority never approved its application.")
                        .time("Show + verify", d);
            }
            case 10: {
                Holder ravi = new Holder("Ravi", Account.simulated("ravi"), ledger);
                LinkedHashMap<String, String> wrong = new LinkedHashMap<>();
                wrong.put("degree", "B.Tech CSE"); // issued by mistake
                String wrongId = ravi.receive(jntua.issue(ravi.requestCredential(jntua.did(), jntua.newIssuanceNonce()),
                        "DegreeCredential", wrong, LocalDate.now().plusYears(5)));
                VerificationResult before = present(ravi, bank, "DegreeCredential", "degree");
                t = System.nanoTime();
                jntua.revoke(wrongId, Ledger.ISSUER_REVOKED);
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                VerificationResult after = present(ravi, bank, "DegreeCredential", "degree");
                long d2 = System.nanoTime() - t;
                return verdict(10, after, false, "JNTUA cancels a wrongly issued degree on the smart contract: "
                        + (after.accepted() ? "still accepted." : "now rejected."))
                        .line("Before revocation: " + (before.accepted() ? "ACCEPTED" : "REJECTED"))
                        .line("After JNTUA's revoke transaction: " + (after.accepted() ? "ACCEPTED" : "REJECTED"))
                        .time("Revoke (contract call)", d1).time("Show + verify after revoke", d2);
            }
            case 11: {
                t = System.nanoTime();
                student.reportLost(degreeId);
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                VerificationResult r = present(student, bank, "DegreeCredential", "degree");
                long d2 = System.nanoTime() - t;
                String twice;
                try {
                    jntua.revoke(degreeId, Ledger.ISSUER_REVOKED);
                    twice = "accepted (unexpected)";
                } catch (LedgerException e) {
                    twice = "refused by the contract: " + e.getMessage();
                }
                return verdict(11, r, false, "The student reports the lost degree; using it again is "
                        + (r.accepted() ? "still accepted." : "rejected."))
                        .line("The student publishes this certificate's key with a proof of ownership.")
                        .line("Revoking it a second time: " + twice)
                        .time("Report lost (contract call)", d1).time("Show + verify after report", d2);
            }
            case 12: {
                t = System.nanoTime();
                student.receive(jntua.issue(student.requestCredential(jntua.did(), jntua.newIssuanceNonce()),
                        "DegreeCredential", claims, LocalDate.now().plusYears(5)));
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                VerificationResult r = present(student, bank, "DegreeCredential", "degree");
                long d2 = System.nanoTime() - t;
                return verdict(12, r, true, "JNTUA re-issues the degree: the new one is "
                        + (r.accepted() ? "accepted" : "rejected") + ", and the lost one stays revoked.")
                        .time("Issue + UserVerify", d1).time("Show + verify", d2);
            }
            default:
                throw new IllegalArgumentException("no step " + step);
        }
    }
}
