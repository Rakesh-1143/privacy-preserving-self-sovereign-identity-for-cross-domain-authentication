package PPSSI;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.time.LocalDate;
import java.util.LinkedHashMap;

import org.json.JSONObject;
import org.junit.Before;
import org.junit.Test;

import PPSSI.crypto.Codec;
import PPSSI.crypto.Curve;
import PPSSI.crypto.DomainParameters;
import PPSSI.did.DID;
import PPSSI.did.DIDDocuments;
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

/** End-to-end tests of the proposed PPSSI-CDA features on the simulated ledger. */
public class CrossDomainTest {

    private Ledger ledger;
    private Consortium consortium;
    private DomainAuthority education, finance, healthcare;
    private Issuer college, hospital;
    private Verifier bank, otherBank;
    private Holder student;

    @Before
    public void setUp() {
        ledger = new InMemoryLedger(Account.simulated("gov"));
        consortium = new Consortium(Account.simulated("gov"), ledger);
        education = new DomainAuthority("education", Account.simulated("edu"), ledger);
        finance = new DomainAuthority("finance", Account.simulated("fin"), ledger);
        healthcare = new DomainAuthority("healthcare", Account.simulated("health"), ledger);
        for (DomainAuthority d : new DomainAuthority[] { education, finance, healthcare }) {
            consortium.admitDomain(d);
            d.publish();
        }
        college = new Issuer("education", "college", Account.simulated("college"), ledger);
        college.register();
        education.accredit(college.did(), "DegreeCredential");
        hospital = new Issuer("healthcare", "hospital", Account.simulated("hospital"), ledger);
        hospital.register();
        healthcare.accredit(hospital.did(), "MedicalFitnessCredential");
        bank = new Verifier("finance", "bank", Account.simulated("bank"), ledger);
        bank.register();
        otherBank = new Verifier("finance", "other-bank", Account.simulated("bank2"), ledger);
        otherBank.register();
        finance.trust("education", "DegreeCredential");
        student = new Holder("student", Account.simulated("student"), ledger);
    }

    private LinkedHashMap<String, String> degreeClaims() {
        LinkedHashMap<String, String> c = new LinkedHashMap<>();
        c.put("name", "Test Student");
        c.put("rollNumber", "R-001");
        c.put("degree", "B.Tech CSE");
        c.put("graduationYear", "2027");
        return c;
    }

    private String issueDegree(Holder h, LocalDate expiry) {
        return h.receive(college.issue(h.requestCredential(college.did(), college.newIssuanceNonce()),
                "DegreeCredential", degreeClaims(), expiry));
    }

    private VerificationResult showDegree(Holder h, Verifier v, String... attrs) {
        return v.verify(h.present(v.createRequest("DegreeCredential", attrs)));
    }

    private static void assertRejectedAt(VerificationResult r, String step) {
        assertFalse(r.toString(), r.accepted());
        assertEquals(r.toString(), step, r.failure().name());
    }

    @Test
    public void credentialFromAnotherDomainIsAcceptedAndOnlyRequestedAttributesAreRevealed() {
        issueDegree(student, LocalDate.now().plusYears(1));
        String vp = student.present(bank.createRequest("DegreeCredential", "degree"));
        assertFalse("hidden attributes must not appear in the presentation", vp.contains("Test Student"));
        assertFalse(vp.contains("R-001"));
        VerificationResult r = bank.verify(vp);
        assertTrue(r.toString(), r.accepted());
        assertEquals("B.Tech CSE", r.disclosed().get("degree"));
        assertEquals(1, r.disclosed().size());
        assertEquals(college.did(), r.issuer());
    }

    @Test
    public void vcAndDidDocumentsUseTheW3CFormats() {
        issueDegree(student, LocalDate.now().plusYears(1));
        JSONObject req = bank.createRequest("DegreeCredential", "degree");
        JSONObject vp = new JSONObject(student.present(req));
        assertEquals("https://www.w3.org/2018/credentials/v1", vp.getJSONArray("@context").getString(0));
        assertEquals("VerifiablePresentation", vp.getJSONArray("type").getString(0));
        JSONObject doc = new JSONObject(ledger.resolveDID(college.did()).document());
        assertEquals(DIDDocuments.DID_CONTEXT, doc.getJSONArray("@context").getString(0));
        assertEquals(college.did(), doc.getString("id"));
        assertEquals("education", DID.parse(college.did()).domain());
    }

    @Test
    public void presentationsAreUnlinkable() {
        issueDegree(student, LocalDate.now().plusYears(1));
        VerificationResult a = showDegree(student, bank, "degree");
        VerificationResult b = showDegree(student, bank, "degree");
        assertTrue(a.accepted() && b.accepted());
        assertNotEquals(a.pseudonym(), b.pseudonym());
    }

    @Test
    public void replayAndForwardingAreRejected() {
        issueDegree(student, LocalDate.now().plusYears(1));
        String vp = student.present(bank.createRequest("DegreeCredential", "degree"));
        assertTrue(bank.verify(vp).accepted());
        assertRejectedAt(bank.verify(vp), "binding");
        otherBank.createRequest("DegreeCredential", "degree");
        assertRejectedAt(otherBank.verify(vp), "binding");
    }

    @Test
    public void reboundPresentationFailsTheCryptographicCheck() {
        // an attacker rewrites the binding to a fresh nonce of the other bank: the DisIMS proof breaks
        issueDegree(student, LocalDate.now().plusYears(1));
        JSONObject vp = new JSONObject(student.present(bank.createRequest("DegreeCredential", "degree")));
        JSONObject req2 = otherBank.createRequest("DegreeCredential", "degree");
        vp.getJSONObject("proof").put("domain", otherBank.did()).put("challenge", req2.getString("nonce"));
        assertRejectedAt(otherBank.verify(vp.toString()), "DisIMS Check");
    }

    @Test
    public void alteredAttributeIsRejected() {
        issueDegree(student, LocalDate.now().plusYears(1));
        JSONObject vp = new JSONObject(student.present(bank.createRequest("DegreeCredential", "degree")));
        vp.getJSONArray("verifiableCredential").getJSONObject(0).getJSONObject("credentialSubject").put("degree", "PhD");
        assertRejectedAt(bank.verify(vp.toString()), "DisIMS Check");
    }

    @Test
    public void extraUnprovenClaimIsRejected() {
        issueDegree(student, LocalDate.now().plusYears(1));
        JSONObject vp = new JSONObject(student.present(bank.createRequest("DegreeCredential", "degree")));
        vp.getJSONArray("verifiableCredential").getJSONObject(0).getJSONObject("credentialSubject").put("cgpa", "10");
        assertRejectedAt(bank.verify(vp.toString()), "disclosure");
    }

    @Test
    public void untrustedDomainAndUnaccreditedIssuerAreRejected() {
        LinkedHashMap<String, String> med = new LinkedHashMap<>();
        med.put("fitForWork", "yes");
        student.receive(hospital.issue(student.requestCredential(hospital.did(), hospital.newIssuanceNonce()),
                "MedicalFitnessCredential", med, LocalDate.now().plusYears(1)));
        assertRejectedAt(bank.verify(student.present(bank.createRequest("MedicalFitnessCredential", "fitForWork"))),
                "trust");

        Issuer rogue = new Issuer("education", "rogue", Account.simulated("rogue"), ledger);
        rogue.register();
        Holder h = new Holder("h", Account.simulated("h"), ledger);
        h.receive(rogue.issue(h.requestCredential(rogue.did(), rogue.newIssuanceNonce()), "DegreeCredential",
                degreeClaims(), LocalDate.now().plusYears(1)));
        assertRejectedAt(showDegree(h, bank, "degree"), "trust");
    }

    @Test
    public void trustCanBeWithdrawnAndDomainsSuspended() {
        issueDegree(student, LocalDate.now().plusYears(1));
        assertTrue(showDegree(student, bank, "degree").accepted());
        finance.distrust("education", "DegreeCredential");
        assertRejectedAt(showDegree(student, bank, "degree"), "trust");
        finance.trust("education", "DegreeCredential");
        String vp = student.present(bank.createRequest("DegreeCredential", "degree"));
        consortium.suspendDomain("education");
        assertRejectedAt(bank.verify(vp), "issuer DID");
    }

    @Test
    public void expiredCredentialIsRejected() {
        issueDegree(student, LocalDate.now().minusDays(1));
        assertRejectedAt(showDegree(student, bank, "degree"), "expiry");
    }

    @Test
    public void missingRequiredAttributeIsRejected() {
        issueDegree(student, LocalDate.now().plusYears(1));
        JSONObject req = bank.createRequest("DegreeCredential", "degree", "graduationYear");
        JSONObject weaker = new JSONObject(req.toString());
        weaker.put("requiredAttributes", new org.json.JSONArray().put("degree"));
        assertRejectedAt(bank.verify(student.present(weaker)), "disclosure");
    }

    @Test
    public void issuerRevocationOfAWrongCertificate() {
        String id = issueDegree(student, LocalDate.now().plusYears(1));
        assertTrue(showDegree(student, bank, "degree").accepted());
        college.revoke(id, Ledger.ISSUER_REVOKED);
        assertRejectedAt(showDegree(student, bank, "degree"), "revocation");
    }

    @Test
    public void holderRevocationOfALostCertificateOnlyAffectsThatCertificate() {
        Holder other = new Holder("other", Account.simulated("other"), ledger);
        issueDegree(other, LocalDate.now().plusYears(1));
        String id = issueDegree(student, LocalDate.now().plusYears(1));
        student.reportLost(id);
        assertRejectedAt(showDegree(student, bank, "degree"), "revocation");
        assertTrue(showDegree(other, bank, "degree").accepted());
        issueDegree(student, LocalDate.now().plusYears(1)); // re-issued certificate works
        assertTrue(showDegree(student, bank, "degree").accepted());
    }

    @Test
    public void lostReportWithoutValidProofIsIgnored() {
        issueDegree(student, LocalDate.now().plusYears(1));
        DomainParameters p = DomainParameters.setup();
        byte[] randomKey = p.g().toBytes();
        ledger.reportLost(Account.simulated("x"), college.did(), randomKey, Codec.utf8("{\"R\":\"x\",\"z\":\"y\"}"));
        VerificationResult r = showDegree(student, bank, "degree");
        assertTrue(r.toString(), r.accepted());
    }

    @Test
    public void onlyTheIssuerCanIssuerRevoke() {
        try {
            ledger.revokeByIssuer(Account.simulated("mallory"), college.did(), new byte[] { 1 }, Ledger.ISSUER_REVOKED);
            fail();
        } catch (LedgerException e) {
            assertEquals("RevocationRegistry: not issuer controller", e.getMessage());
        }
    }

    @Test
    public void onlyTheDomainAuthorityCanAccreditOrSetTrust() {
        try {
            ledger.accreditIssuer(Account.simulated("mallory"), "education", "did:ppssi:education:x", "DegreeCredential",
                    true);
            fail();
        } catch (LedgerException e) {
            assertEquals("TrustRegistry: not domain authority", e.getMessage());
        }
        try {
            ledger.setCrossDomainTrust(Account.simulated("edu"), "finance", "education", "X", true);
            fail();
        } catch (LedgerException e) {
            assertEquals("TrustRegistry: not domain authority", e.getMessage());
        }
    }

    @Test
    public void squattedDomainDidIsNotTrusted() {
        // someone registers parameters for a domain the consortium never admitted
        Account squatter = Account.simulated("squatter");
        ledger.registerDID(squatter, "did:ppssi:shadow",
                DIDDocuments.domainDocument("did:ppssi:shadow", DomainParameters.setup()).toString());
        try {
            new Issuer("shadow", "uni", squatter, ledger);
            fail("issuer must not accept parameters of an unadmitted domain");
        } catch (IllegalStateException expected) {
            // ok
        }
    }

    @Test
    public void issuanceNeedsFreshNonceAndProofOfPossession() {
        String nonce = college.newIssuanceNonce();
        JSONObject req = student.requestCredential(college.did(), nonce);
        college.issue(req, "DegreeCredential", degreeClaims(), LocalDate.now().plusYears(1));
        try {
            college.issue(req, "DegreeCredential", degreeClaims(), LocalDate.now().plusYears(1));
            fail("nonce reuse");
        } catch (IllegalArgumentException expected) {
        }
        JSONObject stolen = student.requestCredential(college.did(), college.newIssuanceNonce());
        stolen.put("holderKey", Codec.b64(Curve.pairing().getG1().newRandomElement().getImmutable()));
        try {
            college.issue(stolen, "DegreeCredential", degreeClaims(), LocalDate.now().plusYears(1));
            fail("key without proof of possession");
        } catch (IllegalArgumentException expected) {
        }
    }

    @Test
    public void holderRejectsCredentialWithAlteredClaims() {
        String vc = college.issue(student.requestCredential(college.did(), college.newIssuanceNonce()),
                "DegreeCredential", degreeClaims(), LocalDate.now().plusYears(1));
        JSONObject bad = new JSONObject(vc);
        bad.getJSONObject("credentialSubject").put("degree", "PhD");
        try {
            student.receive(bad.toString());
            fail();
        } catch (IllegalArgumentException expected) {
        }
    }

    @Test
    public void didSyntax() {
        assertEquals("education", DID.parse("did:ppssi:education:jntua").domain());
        assertEquals("jntua", DID.parse("did:ppssi:education:jntua").entity());
        assertTrue(DID.parse("did:ppssi:education").isDomain());
        try {
            DID.parse("did:web:example.com");
            fail();
        } catch (IllegalArgumentException expected) {
        }
    }
}
