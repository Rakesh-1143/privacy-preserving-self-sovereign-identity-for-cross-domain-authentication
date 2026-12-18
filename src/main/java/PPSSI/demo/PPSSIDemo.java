package PPSSI.demo;

import java.time.LocalDate;
import java.util.LinkedHashMap;

import org.json.JSONObject;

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
 * End-to-end PPSSI-CDA scenario across three domains.
 *
 * <pre>
 *   mvn -q compile exec:java -Dexec.mainClass=PPSSI.demo.PPSSIDemo                      (simulated ledger)
 *   mvn -q compile exec:java -Dexec.mainClass=PPSSI.demo.PPSSIDemo -Dexec.args=ppssi-eth.properties   (Ethereum)
 * </pre>
 */
public class PPSSIDemo {

    private static int step = 0;

    private static void title(String s) {
        System.out.println();
        System.out.println("=== " + (++step) + ". " + s + " ===");
    }

    private static void show(String what, VerificationResult r) {
        System.out.println("  " + what + " -> " + r);
        if (r.accepted()) {
            System.out.println("    verifier learns: " + r.disclosed() + " from " + r.issuer());
        }
    }

    public static void main(String[] args) throws Exception {
        Ledger ledger;
        Account gov, eduA, finA, healthA, jntuaAcc, fakeAcc, apolloAcc, bankAcc, bank2Acc, studentAcc;
        if (args.length > 0) {
            EthereumLedger eth = EthereumLedger.fromProperties(args[0]);
            ledger = eth;
            gov = eth.account(0, "consortium");
            eduA = eth.account(1, "education-authority");
            finA = eth.account(2, "finance-authority");
            healthA = eth.account(3, "healthcare-authority");
            jntuaAcc = eth.account(4, "jntua");
            fakeAcc = eth.account(5, "fake-univ");
            apolloAcc = eth.account(6, "apollo");
            bankAcc = eth.account(7, "sbi-bank");
            bank2Acc = eth.account(8, "hdfc-bank");
            studentAcc = eth.account(9, "student");
            System.out.println("Ledger: Ethereum smart contracts at " + eth.describe());
        } else {
            gov = Account.simulated("consortium");
            eduA = Account.simulated("education-authority");
            finA = Account.simulated("finance-authority");
            healthA = Account.simulated("healthcare-authority");
            jntuaAcc = Account.simulated("jntua");
            fakeAcc = Account.simulated("fake-univ");
            apolloAcc = Account.simulated("apollo");
            bankAcc = Account.simulated("sbi-bank");
            bank2Acc = Account.simulated("hdfc-bank");
            studentAcc = Account.simulated("student");
            ledger = new InMemoryLedger(gov);
            System.out.println("Ledger: in-memory simulation of the PPSSI-CDA smart contracts");
        }

        title("Consortium admits three domains; each runs DisIMS Setup and publishes its DID document");
        Consortium consortium = new Consortium(gov, ledger);
        DomainAuthority education = new DomainAuthority("education", eduA, ledger);
        DomainAuthority finance = new DomainAuthority("finance", finA, ledger);
        DomainAuthority healthcare = new DomainAuthority("healthcare", healthA, ledger);
        for (DomainAuthority d : new DomainAuthority[] { education, finance, healthcare }) {
            consortium.admitDomain(d);
            d.publish();
            System.out.println("  did:ppssi:" + d.domainId() + " published with its own (g, w, v, h, u)");
        }

        title("Organisations register DIDs (common ID format) and get accredited in their domain");
        Issuer jntua = new Issuer("education", "jntua", jntuaAcc, ledger);
        jntua.register();
        education.accredit(jntua.did(), "DegreeCredential");
        Issuer apollo = new Issuer("healthcare", "apollo", apolloAcc, ledger);
        apollo.register();
        healthcare.accredit(apollo.did(), "MedicalFitnessCredential");
        Issuer fakeUniv = new Issuer("education", "fake-univ", fakeAcc, ledger);
        fakeUniv.register(); // registered a DID, but never accredited
        Verifier bank = new Verifier("finance", "sbi-bank", bankAcc, ledger);
        bank.register();
        Verifier bank2 = new Verifier("finance", "hdfc-bank", bank2Acc, ledger);
        bank2.register();
        System.out.println("  issuers: " + jntua.did() + ", " + apollo.did() + ", " + fakeUniv.did() + " (not accredited)");
        System.out.println("  verifiers: " + bank.did() + ", " + bank2.did());

        title("Cross-domain trust rule: finance accepts DegreeCredential from education (not health data)");
        finance.trust("education", "DegreeCredential");
        System.out.println("  finance trusts education/DegreeCredential = "
                + ledger.isTrusted("finance", "education", "DegreeCredential"));
        System.out.println("  finance trusts healthcare/MedicalFitnessCredential = "
                + ledger.isTrusted("finance", "healthcare", "MedicalFitnessCredential"));

        title("JNTUA (education) issues a degree certificate to the student as a W3C VC");
        Holder student = new Holder("Student", studentAcc, ledger);
        LinkedHashMap<String, String> claims = new LinkedHashMap<>();
        claims.put("name", "Asha Reddy");
        claims.put("rollNumber", "21001A0501");
        claims.put("degree", "B.Tech CSE");
        claims.put("cgpa", "8.9");
        claims.put("graduationYear", "2027");
        long t0 = System.nanoTime();
        String vc = jntua.issue(student.requestCredential(jntua.did(), jntua.newIssuanceNonce()), "DegreeCredential",
                claims, LocalDate.now().plusYears(5));
        String degreeId = student.receive(vc);
        System.out.printf("  issued %s and checked with DisIMS UserVerify (%.0f ms)%n", degreeId,
                (System.nanoTime() - t0) / 1e6);
        System.out.println("  VC envelope: type=" + new JSONObject(vc).getJSONArray("type") + ", issuer="
                + new JSONObject(vc).getString("issuer"));

        title("Bank (finance domain) verifies the degree; only degree + year are disclosed");
        JSONObject req = bank.createRequest("DegreeCredential", "degree", "graduationYear");
        t0 = System.nanoTime();
        String vp1 = student.present(req);
        long t1 = System.nanoTime();
        VerificationResult r1 = bank.verify(vp1);
        long t2 = System.nanoTime();
        show("first presentation", r1);
        System.out.printf("  Show %.0f ms, cross-domain verify %.0f ms; name, roll number and CGPA stay hidden%n",
                (t1 - t0) / 1e6, (t2 - t1) / 1e6);

        title("Unlinkability: a second presentation uses a new pseudonym");
        VerificationResult r2 = bank.verify(student.present(bank.createRequest("DegreeCredential", "degree")));
        System.out.println("  pseudonym 1: " + r1.pseudonym().substring(0, 24) + "...");
        System.out.println("  pseudonym 2: " + r2.pseudonym().substring(0, 24) + "...");
        System.out.println("  same? " + r1.pseudonym().equals(r2.pseudonym()) + " (accepted: " + r2.accepted() + ")");

        title("Replay protection");
        show("same presentation sent again to the bank", bank.verify(vp1));
        bank2.createRequest("DegreeCredential", "degree");
        show("bank's presentation forwarded to another bank", bank2.verify(vp1));

        title("Tampering: holder changes the disclosed degree to PhD");
        JSONObject forged = new JSONObject(student.present(bank.createRequest("DegreeCredential", "degree")));
        forged.getJSONArray("verifiableCredential").getJSONObject(0).getJSONObject("credentialSubject").put("degree",
                "PhD");
        show("altered presentation", bank.verify(forged.toString()));

        title("Untrusted cross-domain credential: medical certificate shown to the bank");
        LinkedHashMap<String, String> med = new LinkedHashMap<>();
        med.put("fitForWork", "yes");
        student.receive(apollo.issue(student.requestCredential(apollo.did(), apollo.newIssuanceNonce()),
                "MedicalFitnessCredential", med, LocalDate.now().plusYears(1)));
        show("medical certificate at bank",
                bank.verify(student.present(bank.createRequest("MedicalFitnessCredential", "fitForWork"))));

        title("Fake issuer: a registered but unaccredited university");
        Holder mallory = new Holder("Mallory", Account.simulated("mallory"), ledger);
        LinkedHashMap<String, String> fakeClaims = new LinkedHashMap<>();
        fakeClaims.put("degree", "B.Tech CSE");
        mallory.receive(fakeUniv.issue(mallory.requestCredential(fakeUniv.did(), fakeUniv.newIssuanceNonce()),
                "DegreeCredential", fakeClaims, LocalDate.now().plusYears(5)));
        show("fake degree", bank.verify(mallory.present(bank.createRequest("DegreeCredential", "degree"))));

        title("Smart-contract revocation of a WRONG certificate by the issuer");
        Holder ravi = new Holder("Ravi", Account.simulated("ravi"), ledger);
        LinkedHashMap<String, String> wrong = new LinkedHashMap<>();
        wrong.put("degree", "B.Tech CSE"); // issued by mistake
        String wrongId = ravi.receive(jntua.issue(ravi.requestCredential(jntua.did(), jntua.newIssuanceNonce()),
                "DegreeCredential", wrong, LocalDate.now().plusYears(5)));
        show("before revocation", bank.verify(ravi.present(bank.createRequest("DegreeCredential", "degree"))));
        jntua.revoke(wrongId, Ledger.ISSUER_REVOKED);
        show("after JNTUA revoked it", bank.verify(ravi.present(bank.createRequest("DegreeCredential", "degree"))));

        title("Smart-contract revocation of a LOST certificate by the holder");
        student.reportLost(degreeId);
        show("lost degree used again", bank.verify(student.present(bank.createRequest("DegreeCredential", "degree"))));
        try {
            jntua.revoke(degreeId, Ledger.ISSUER_REVOKED);
        } catch (LedgerException e) {
            System.out.println("  revoking it twice is refused by the contract: " + e.getMessage());
        }

        title("Re-issue: JNTUA issues a fresh degree to the student, which verifies again");
        student.receive(jntua.issue(student.requestCredential(jntua.did(), jntua.newIssuanceNonce()), "DegreeCredential",
                claims, LocalDate.now().plusYears(5)));
        show("new degree", bank.verify(student.present(bank.createRequest("DegreeCredential", "degree"))));
        System.out.println();
        System.out.println("PPSSI-CDA demo finished.");
    }
}
