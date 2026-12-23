package webui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

import DisIMS.CAKey;
import DisIMS.Credential;
import DisIMS.CredentialPI;
import DisIMS.DisIMS;
import DisIMS.UKey;
import DisIMS.Utility.DisIMSUtiltities;
import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/**
 * Runs the eight algorithms of the base paper (DisIMS) once, unchanged, on the original
 * DisIMS classes, and reports what each one returned and how long it took. Used by the
 * "Algorithms" page so every base-paper algorithm can be seen running from the website.
 */
public final class BaseAlgorithms {

    private BaseAlgorithms() {
    }

    private static double ms(long ns) {
        return Math.round(ns / 1e4) / 100.0;
    }

    private static JSONObject row(String name, boolean ok, long ns, String detail) {
        return new JSONObject().put("name", name).put("ok", ok).put("ms", ms(ns)).put("detail", detail);
    }

    private static String shortHex(Element e) {
        byte[] b = e.toBytes();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(6, b.length); i++) {
            sb.append(String.format("%02x", b[i]));
        }
        return sb + "...";
    }

    public static JSONObject runAll() {
        JSONArray rows = new JSONArray();
        long t;

        // 1. Setup
        t = System.nanoTime();
        DisIMS sys = new DisIMS();
        Pairing pairing = sys.getPairing();
        Element g = sys.getG(), w = sys.getW(), v = sys.getV(), h = sys.getH(), u = sys.getU();
        rows.put(row("Setup", true, System.nanoTime() - t, "params = (e, q, g, w, v, h, u) on the type A curve"));

        // 2. CKeyGen
        t = System.nanoTime();
        CAKey ca = new CAKey(pairing, g);
        ca.genKeys();
        rows.put(row("CKeyGen", true, System.nanoTime() - t, "mpk_CA = e(g,g)^alpha = " + shortHex(ca.getZ())));

        // 3. UKeyGen
        t = System.nanoTime();
        UKey user = new UKey(pairing, g);
        user.genKeys();
        rows.put(row("UKeyGen", true, System.nanoTime() - t, "pk_U = g^beta = " + shortHex(user.getPk_U())));

        // 4. Issue
        Map<String, String> claims = new LinkedHashMap<>();
        claims.put("name", "Asha Reddy");
        claims.put("rollNumber", "21001A0501");
        claims.put("degree", "B.Tech CSE");
        claims.put("graduationYear", "2026");
        List<Element> attrs = new ArrayList<>();
        for (String value : claims.values()) {
            attrs.add(DisIMSUtiltities.generateZrFromHashOfAttribute(value, pairing));
        }
        Element[] all = attrs.toArray(new Element[0]);
        t = System.nanoTime();
        Credential c = new Credential(pairing);
        c.generate(all, ca, user, g, w, v, h, u);
        rows.put(row("Issue", true, System.nanoTime() - t, "credential c = (c0, c1, {c2,i, c3,i}) on " + all.length
                + " attributes: " + String.join(", ", claims.keySet())));

        // 5. UserVerify
        t = System.nanoTime();
        boolean uv = c.userVerify(ca.getZ(), user.getBeta(), g, w, v, h, u);
        rows.put(row("UserVerify", uv, System.nanoTime() - t, "returned " + uv + " (the credential is correctly formed)"));

        // 6. Show (reveal degree and year only)
        Element[] shown = { all[2], all[3] };
        t = System.nanoTime();
        CredentialPI pi1 = new CredentialPI(pairing);
        Element pk1 = pi1.show(c, shown, ca, user, g, w, v, h, u);
        long showNs = System.nanoTime() - t;
        CredentialPI pi2 = new CredentialPI(pairing);
        Element pk2 = pi2.show(c, shown, ca, user, g, w, v, h, u);
        rows.put(row("Show", !pk1.isEqual(pk2), showNs, "revealed degree and graduationYear only; pseudonym pk_UA = "
                + shortHex(pk1) + " (a second Show gives " + shortHex(pk2) + ")"));

        // 7. Check
        t = System.nanoTime();
        boolean ok = pi1.check(pk1, ca.getZ(), shown, g, w, v, h, u);
        long checkNs = System.nanoTime() - t;
        Element[] wrong = { DisIMSUtiltities.generateZrFromHashOfAttribute("PhD", pairing), all[3] };
        boolean forged = pi1.check(pk1, ca.getZ(), wrong, g, w, v, h, u);
        rows.put(row("Check", ok && !forged, checkNs, "genuine proof: " + ok + "; same proof with degree changed to PhD: "
                + forged));

        // 8. MintVerify (batch of the two proofs)
        t = System.nanoTime();
        boolean mint = CredentialPI.mintVerify(new CredentialPI[] { pi1, pi2 }, new Element[] { pk1, pk2 }, ca.getZ(),
                new Element[][] { shown, shown }, pairing, g, w, v, h, u);
        rows.put(row("MintVerify", mint, System.nanoTime() - t, "batch check of 2 shown credentials returned " + mint));

        boolean allOk = true;
        for (int i = 0; i < rows.length(); i++) {
            allOk &= rows.getJSONObject(i).getBoolean("ok");
        }
        return new JSONObject().put("ok", true).put("allPassed", allOk).put("algorithms", rows);
    }
}
