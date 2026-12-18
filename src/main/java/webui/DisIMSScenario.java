package webui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import DisIMS.CAKey;
import DisIMS.Credential;
import DisIMS.CredentialPI;
import DisIMS.DisIMS;
import DisIMS.UKey;
import DisIMS.Utility.DisIMSUtiltities;
import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/**
 * The existing work: the original DisIMS algorithms (Setup, CKeyGen, UKeyGen, Issue,
 * UserVerify, Show, Check, MintVerify) run unchanged, with the context-free Show/Check
 * exactly as in the DisIMS console demo. The same story as the PPSSI-CDA side is played,
 * so each row of the page compares like with like.
 */
public class DisIMSScenario extends Scenario {

    private DisIMS sys; // one DisIMS system: one (g, w, v, h, u) for everybody
    private Pairing pairing;
    private Element g, w, v, h, u;
    private CAKey jntua;
    private UKey student;
    private Credential degree;
    private CredentialPI firstProof;
    private Element firstPseudonym;
    private Element[] firstShown;

    @Override
    protected void clear() {
        sys = null;
        jntua = null;
        student = null;
        degree = null;
        firstProof = null;
    }

    private Element attr(String value) {
        return DisIMSUtiltities.generateZrFromHashOfAttribute(value, pairing);
    }

    private Element[] attrs(Map<String, String> claims, List<String> names) {
        List<Element> out = new ArrayList<>();
        for (String n : names) {
            out.add(attr(claims.get(n)));
        }
        return out.toArray(new Element[0]);
    }

    private Credential issue(CAKey ca, UKey user, Map<String, String> claims) {
        Credential c = new Credential(pairing);
        c.generate(attrs(claims, new ArrayList<>(claims.keySet())), ca, user, g, w, v, h, u);
        return c;
    }

    private record Proof(CredentialPI pi, Element pk) {
    }

    private Proof show(Credential c, CAKey ca, UKey user, Element[] shown) {
        CredentialPI pi = new CredentialPI(pairing);
        Element pk = pi.show(c, shown, ca, user, g, w, v, h, u);
        return new Proof(pi, pk);
    }

    private boolean check(Proof p, CAKey ca, Element[] shown) {
        return p.pi().check(p.pk(), ca.getZ(), shown, g, w, v, h, u);
    }

    @Override
    protected StepResult doStep(int step, List<String> disclose) {
        LinkedHashMap<String, String> claims = degreeClaims();
        long t;
        switch (step) {
            case 1: {
                t = System.nanoTime();
                sys = new DisIMS();
                long d = System.nanoTime() - t;
                pairing = sys.getPairing();
                g = sys.getG();
                w = sys.getW();
                v = sys.getV();
                h = sys.getH();
                u = sys.getU();
                return new StepResult(1, "DONE", "info", "One DisIMS system is set up for everybody.")
                        .line("Setup made one set of public parameters (g, w, v, h, u) for the whole system.")
                        .line("g = " + shortHex(g.toBytes()))
                        .line("Every university, student and bank must use this same set. There is no idea of separate domains.")
                        .time("DisIMS Setup", d);
            }
            case 2: {
                t = System.nanoTime();
                jntua = new CAKey(pairing, g);
                jntua.genKeys();
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                student = new UKey(pairing, g);
                student.genKeys();
                long d2 = System.nanoTime() - t;
                return new StepResult(2, "DONE", "info", "JNTUA (CA) and the student make their keys.")
                        .line("JNTUA's public key Z = " + shortHex(jntua.getZ().toBytes()))
                        .line("Student's public key pk_U = " + shortHex(student.getPk_U().toBytes()))
                        .line("No DID, no public registry: a bank must get JNTUA's key Z from JNTUA directly.")
                        .line("The student uses one key for every certificate.")
                        .time("CKeyGen (JNTUA)", d1).time("UKeyGen (student)", d2);
            }
            case 3: {
                t = System.nanoTime();
                degree = issue(jntua, student, claims);
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                boolean ok = degree.userVerify(jntua.getZ(), student.getBeta(), g, w, v, h, u);
                long d2 = System.nanoTime() - t;
                return new StepResult(3, String.valueOf(ok).toUpperCase(), ok ? "ok" : "weak",
                        "JNTUA issues the degree; the student's UserVerify says " + ok + ".")
                        .line("Signed: " + String.join(", ", claims.values()))
                        .line("The credential holds only the attribute values: no standard format, no type, no expiry date, no issuer ID.")
                        .time("Issue", d1).time("UserVerify", d2);
            }
            case 4: {
                List<String> names = wanted(disclose);
                firstShown = attrs(claims, names);
                t = System.nanoTime();
                Proof p = show(degree, jntua, student, firstShown);
                long d1 = System.nanoTime() - t;
                t = System.nanoTime();
                boolean ok = check(p, jntua, firstShown);
                long d2 = System.nanoTime() - t;
                firstProof = p.pi();
                firstPseudonym = p.pk();
                Map<String, String> seen = new LinkedHashMap<>();
                for (String n : names) {
                    seen.put(n, claims.get(n));
                }
                return new StepResult(4, String.valueOf(ok).toUpperCase(), ok ? "ok" : "weak",
                        "Check says " + ok + ", but only inside the university's own DisIMS system.")
                        .sees(seen, hiddenOf(names))
                        .line("Works only because the bank uses JNTUA's own system parameters and was handed JNTUA's key Z.")
                        .time("Show (student)", d1).time("Check (bank)", d2);
            }
            case 5: {
                t = System.nanoTime();
                Proof p2 = show(degree, jntua, student, firstShown);
                long d1 = System.nanoTime() - t;
                boolean ok = check(p2, jntua, firstShown);
                boolean same = p2.pk().isEqual(firstPseudonym);
                t = System.nanoTime();
                boolean mint = CredentialPI.mintVerify(new CredentialPI[] { firstProof, p2.pi() },
                        new Element[] { firstPseudonym, p2.pk() }, jntua.getZ(),
                        new Element[][] { firstShown, firstShown }, pairing, g, w, v, h, u);
                long d2 = System.nanoTime() - t;
                return new StepResult(5, same ? "LINKED" : "NEW PSEUDONYM", same ? "weak" : "ok",
                        "A second Show gives a different pseudonym (Check " + ok + ").")
                        .line("pseudonym 1 = " + shortHex(firstPseudonym.toBytes()))
                        .line("pseudonym 2 = " + shortHex(p2.pk().toBytes()))
                        .line("Same? " + same + ". DisIMS already gives this unlinkability.")
                        .line("MintVerify (DisIMS batch check of both proofs): " + mint)
                        .time("Show", d1).time("MintVerify (2 proofs)", d2);
            }
            case 6: {
                DisIMS bankSys = new DisIMS(); // the finance domain runs its own DisIMS Setup
                Proof p = show(degree, jntua, student, firstShown);
                t = System.nanoTime();
                boolean ok = p.pi().check(p.pk(), jntua.getZ(), firstShown, bankSys.getG(), bankSys.getW(),
                        bankSys.getV(), bankSys.getH(), bankSys.getU());
                long d = System.nanoTime() - t;
                return new StepResult(6, String.valueOf(ok).toUpperCase(), ok ? "info" : "limit",
                        "A bank in another domain (its own DisIMS system) cannot verify the degree: Check says " + ok
                                + ".")
                        .line("The finance domain ran its own Setup, so its (g, w, v, h, u) differ from education's.")
                        .line("DisIMS has no DID documents to look up the education system's parameters,")
                        .line("and no trust rules that say which domains or certificate types a bank accepts.")
                        .time("Check with the bank's own parameters", d);
            }
            case 7: {
                t = System.nanoTime();
                boolean again = check(new Proof(firstProof, firstPseudonym), jntua, firstShown);
                long d = System.nanoTime() - t;
                boolean other = check(new Proof(firstProof, firstPseudonym), jntua, firstShown);
                boolean bad = again || other;
                return new StepResult(7, String.valueOf(bad).toUpperCase(), bad ? "weak" : "ok",
                        bad ? "The old proof from step 4 is accepted again: replay works."
                                : "The old proof is refused.")
                        .line("Same proof sent again to the bank: Check = " + again)
                        .line("Same proof forwarded to another bank: Check = " + other)
                        .line("The DisIMS proof is not tied to one bank or to a one-time number (nonce).")
                        .time("Check (replayed proof)", d);
            }
            case 8: {
                Element[] real = attrs(claims, List.of("degree"));
                Proof p = show(degree, jntua, student, real);
                Element[] forged = { attr("PhD") };
                t = System.nanoTime();
                boolean ok = check(p, jntua, forged);
                long d = System.nanoTime() - t;
                return new StepResult(8, String.valueOf(ok).toUpperCase(), ok ? "weak" : "ok",
                        "The degree is changed to PhD: Check says " + ok + ".")
                        .line("DisIMS signatures catch the change. Both systems are equal here.")
                        .time("Check (altered value)", d);
            }
            case 9: {
                CAKey fake = new CAKey(pairing, g); // anyone can make CA keys
                fake.genKeys();
                UKey mallory = new UKey(pairing, g);
                mallory.genKeys();
                LinkedHashMap<String, String> fakeClaims = new LinkedHashMap<>();
                fakeClaims.put("degree", "B.Tech CSE");
                Credential c = issue(fake, mallory, fakeClaims);
                Element[] shown = attrs(fakeClaims, List.of("degree"));
                Proof p = show(c, fake, mallory, shown);
                t = System.nanoTime();
                boolean ok = check(p, fake, shown);
                long d = System.nanoTime() - t;
                return new StepResult(9, String.valueOf(ok).toUpperCase(), ok ? "weak" : "ok",
                        "A fake university's degree passes Check (" + ok + ") when the bank is given its key.")
                        .line("A fake university makes its own CA key and issues \"B.Tech CSE\".")
                        .line("DisIMS has no list of accredited issuers, so nothing tells the bank this CA is not real.")
                        .time("Check (fake issuer)", d);
            }
            case 10: {
                UKey ravi = new UKey(pairing, g);
                ravi.genKeys();
                LinkedHashMap<String, String> wrong = new LinkedHashMap<>();
                wrong.put("degree", "B.Tech CSE");
                Credential c = issue(jntua, ravi, wrong);
                Element[] shown = attrs(wrong, List.of("degree"));
                boolean before = check(show(c, jntua, ravi, shown), jntua, shown);
                t = System.nanoTime();
                boolean after = check(show(c, jntua, ravi, shown), jntua, shown);
                long d = System.nanoTime() - t;
                return new StepResult(10, String.valueOf(after).toUpperCase(), after ? "weak" : "ok",
                        "JNTUA wants to cancel a wrongly issued degree, but it still passes Check (" + after + ").")
                        .line("Before JNTUA wants to cancel it: Check = " + before)
                        .line("After: Check = " + after + ". The original DisIMS code has no revocation list or contract.")
                        .time("Show + Check after cancel request", d);
            }
            case 11: {
                t = System.nanoTime();
                boolean ok = check(show(degree, jntua, student, firstShown), jntua, firstShown);
                long d = System.nanoTime() - t;
                return new StepResult(11, String.valueOf(ok).toUpperCase(), ok ? "weak" : "ok",
                        "The student loses the phone with the degree: whoever has it still passes Check (" + ok + ").")
                        .line("There is no way for the student to report a lost certificate in DisIMS.")
                        .time("Show + Check with the lost wallet", d);
            }
            case 12: {
                t = System.nanoTime();
                Credential fresh = issue(jntua, student, claims);
                boolean ok = fresh.userVerify(jntua.getZ(), student.getBeta(), g, w, v, h, u);
                long d = System.nanoTime() - t;
                boolean oldStill = check(show(degree, jntua, student, firstShown), jntua, firstShown);
                return new StepResult(12, String.valueOf(ok).toUpperCase(), oldStill ? "limit" : "ok",
                        "A new degree is issued (UserVerify " + ok + "), but the old one also still passes Check ("
                                + oldStill + ").")
                        .line("Two valid copies of the same degree now exist.")
                        .time("Issue + UserVerify", d);
            }
            default:
                throw new IllegalArgumentException("no step " + step);
        }
    }
}
