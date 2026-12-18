package PPSSI;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import DisIMS.CAKey;
import DisIMS.Credential;
import DisIMS.CredentialPI;
import DisIMS.UKey;
import DisIMS.Utility.DisIMSUtiltities;
import PPSSI.crypto.Curve;
import PPSSI.crypto.DomainParameters;
import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/** The original DisIMS algorithms must behave exactly as before, and the new context binding must hold. */
public class DisIMSCompatibilityTest {

    private final Pairing pairing = Curve.pairing();
    private final DomainParameters p = DomainParameters.setup();

    private Element attr(String s) {
        return DisIMSUtiltities.generateZrFromHashOfAttribute(s, pairing);
    }

    private Credential issue(CAKey ca, UKey u, Element[] attrs) {
        Credential c = new Credential(pairing);
        c.generate(attrs, ca, u, p.g(), p.w(), p.v(), p.h(), p.u());
        return c;
    }

    @Test
    public void originalIssueUserVerifyShowCheckMintVerifyStillWork() {
        CAKey ca = new CAKey(pairing, p.g());
        ca.genKeys();
        UKey u = new UKey(pairing, p.g());
        u.genKeys();
        Element a1 = attr("First Attribute"), a2 = attr("Second Attribute"), a3 = attr("Third Attribute");
        Credential c = issue(ca, u, new Element[] { a1, a2, a3 });
        assertTrue(c.userVerify(ca.getZ(), u.getBeta(), p.g(), p.w(), p.v(), p.h(), p.u()));

        CredentialPI pi = new CredentialPI(pairing);
        Element[] shown = { a1, a3 };
        Element pk = pi.show(c, shown, ca, u, p.g(), p.w(), p.v(), p.h(), p.u());
        assertTrue(pi.check(pk, ca.getZ(), shown, p.g(), p.w(), p.v(), p.h(), p.u()));
        assertFalse(pi.check(pk, ca.getZ(), new Element[] { a1, a2 }, p.g(), p.w(), p.v(), p.h(), p.u()));

        CredentialPI pi2 = new CredentialPI(pairing);
        Element pk2 = pi2.show(c, new Element[] { a2 }, ca, u, p.g(), p.w(), p.v(), p.h(), p.u());
        assertTrue(CredentialPI.mintVerify(new CredentialPI[] { pi, pi2 }, new Element[] { pk, pk2 }, ca.getZ(),
                new Element[][] { shown, { a2 } }, pairing, p.g(), p.w(), p.v(), p.h(), p.u()));
    }

    @Test
    public void contextBoundProofOnlyVerifiesInItsOwnContext() {
        CAKey ca = new CAKey(pairing, p.g());
        ca.genKeys();
        UKey u = new UKey(pairing, p.g());
        u.genKeys();
        Element a1 = attr("x"), a2 = attr("y");
        Credential c = issue(ca, u, new Element[] { a1, a2 });
        CredentialPI pi = new CredentialPI(pairing);
        byte[] ctx = "verifier-A|nonce-1".getBytes();
        Element pk = pi.show(c, new Element[] { a2 }, ca.getZ(), u.getBeta(), p.g(), p.w(), p.v(), p.h(), p.u(), ctx);
        assertTrue(pi.check(pk, ca.getZ(), new Element[] { a2 }, p.g(), p.w(), p.v(), p.h(), p.u(), ctx));
        assertFalse(pi.check(pk, ca.getZ(), new Element[] { a2 }, p.g(), p.w(), p.v(), p.h(), p.u(),
                "verifier-B|nonce-1".getBytes()));
        assertFalse(pi.check(pk, ca.getZ(), new Element[] { a2 }, p.g(), p.w(), p.v(), p.h(), p.u()));
    }

    @Test
    public void credentialJsonRoundTrip() {
        CAKey ca = new CAKey(pairing, p.g());
        ca.genKeys();
        UKey u = new UKey(pairing, p.g(), pairing.getZr().newRandomElement());
        Credential c = issue(ca, UKey.publicOnly(pairing, p.g(), u.getPk_U()), new Element[] { attr("a"), attr("b") });
        Credential back = new Credential(pairing);
        back.decodeFromJSONString(c.encodeToJSONString());
        assertTrue(c.equals(back));
        assertTrue(back.userVerify(ca.getZ(), u.getBeta(), p.g(), p.w(), p.v(), p.h(), p.u()));
    }

    @Test
    public void disimsRevokeEquationDetectsTheHolderKey() {
        CAKey ca = new CAKey(pairing, p.g());
        ca.genKeys();
        UKey u = new UKey(pairing, p.g());
        u.genKeys();
        UKey other = new UKey(pairing, p.g());
        other.genKeys();
        Element a = attr("a");
        Credential c = issue(ca, u, new Element[] { a });
        CredentialPI pi = new CredentialPI(pairing);
        Element pkUA = pi.show(c, new Element[] { a }, ca, u, p.g(), p.w(), p.v(), p.h(), p.u());
        // Revoke(params, pk_UA, pi_c, pk_U): e(pk_UA, g) == e(pk_U, W)
        assertTrue(pairing.pairing(pkUA, p.g()).isEqual(pairing.pairing(u.getPk_U(), pi.getW())));
        assertFalse(pairing.pairing(pkUA, p.g()).isEqual(pairing.pairing(other.getPk_U(), pi.getW())));
    }
}
