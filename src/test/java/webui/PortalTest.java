package webui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** The role portals: every outcome comes from the registries and signatures, not from labels. */
public class PortalTest {

    private final Portal p = new Portal(null);

    private static JSONObject o(Object... kv) {
        JSONObject j = new JSONObject();
        for (int i = 0; i < kv.length; i += 2) {
            j.put((String) kv[i], kv[i + 1]);
        }
        return j;
    }

    private String register(String name, String domain, String role) {
        return p.registerOrg(o("name", name, "domain", domain, "role", role)).getString("created");
    }

    private int lastId(String list) {
        JSONArray a = p.state().getJSONArray(list);
        return a.getJSONObject(a.length() - 1).getInt("id");
    }

    private void approveLatest() {
        p.decide(o("application", lastId("applications"), "approve", true));
    }

    private String issueTo(String wallet, String org, String type, JSONObject claims) {
        p.requestCredential(o("wallet", wallet, "org", org, "type", type));
        p.issue(o("request", lastId("issueRequests"), "claims", claims));
        JSONArray c = p.state().getJSONArray("issued");
        return c.getJSONObject(c.length() - 1).getString("id");
    }

    private JSONObject ask(String verifier, String type, String wallet, String cred, String... attrs) {
        p.newVerifyRequest(o("org", verifier, "type", type, "attributes", new JSONArray(attrs)));
        return p.respond(o("request", lastId("verifyRequests"), "wallet", wallet, "credential", cred)).getJSONObject("result");
    }

    private static JSONObject degree(String name) {
        return o("name", name, "rollNumber", "21001A0501", "degree", "B.Tech CSE", "graduationYear", "2026");
    }

    @Test
    public void everyDomainIssuesAndOtherDomainsVerifyByRegistryState() {
        String college = register("Sri Venkateswara University", "education", "issuer");
        String other = register("New Age Institute", "education", "issuer"); // registers, applies, gets rejected
        String hospital = register("City Hospital", "healthcare", "issuer");
        String office = register("District Revenue Office", "government", "issuer");
        String bank = register("State Bank", "finance", "verifier");
        String employer = register("Infotech Ltd", "government", "verifier");

        p.apply(o("org", college, "type", "DegreeCredential"));
        approveLatest();
        p.apply(o("org", other, "type", "DegreeCredential"));
        p.decide(o("application", lastId("applications"), "approve", false));
        p.apply(o("org", hospital, "type", "MedicalFitnessCredential"));
        approveLatest();
        p.apply(o("org", office, "type", "CitizenIdCredential"));
        approveLatest();

        String w = p.createWallet(o("name", "Asha Reddy")).getString("created");
        String deg = issueTo(w, college, "DegreeCredential", degree("Asha Reddy"));
        String deg2 = issueTo(w, other, "DegreeCredential", degree("Asha Reddy"));
        String med = issueTo(w, hospital, "MedicalFitnessCredential",
                o("name", "Asha Reddy", "patientId", "P-1001", "bloodGroup", "O+", "fitness", "Fit"));
        String cid = issueTo(w, office, "CitizenIdCredential",
                o("name", "Asha Reddy", "idNumber", "ID-77", "dateOfBirth", "2004-05-01", "district", "Tirupati"));

        // no trust rule yet: finance does not accept education degrees
        assertEquals("DOMAIN NOT TRUSTED", ask(bank, "DegreeCredential", w, deg, "degree").getString("headline"));
        p.setTrust(o("domain", "finance", "issuerDomain", "education", "type", "DegreeCredential", "trusted", true));
        JSONObject ok = ask(bank, "DegreeCredential", w, deg, "degree", "graduationYear");
        assertTrue(ok.toString(), ok.getBoolean("accepted"));
        assertFalse(ok.getJSONObject("disclosed").has("name"));
        // the rejected college's signature is genuine, but the registry says it is not accredited
        assertEquals("ISSUER NOT ACCREDITED", ask(bank, "DegreeCredential", w, deg2, "degree").getString("headline"));

        p.setTrust(o("domain", "government", "issuerDomain", "healthcare", "type", "MedicalFitnessCredential", "trusted", true));
        assertTrue(ask(employer, "MedicalFitnessCredential", w, med, "fitness").getBoolean("accepted"));
        p.setTrust(o("domain", "finance", "issuerDomain", "government", "type", "CitizenIdCredential", "trusted", true));
        assertTrue(ask(bank, "CitizenIdCredential", w, cid, "name", "district").getBoolean("accepted"));

        // revocation by the issuer, then a lost report by the holder
        p.revoke(o("credential", deg, "by", "issuer"));
        assertEquals("REVOKED", ask(bank, "DegreeCredential", w, deg, "degree").getString("headline"));
        p.revoke(o("credential", med, "by", "holder"));
        assertEquals("REVOKED", ask(employer, "MedicalFitnessCredential", w, med, "fitness").getString("headline"));

        // a certificate picture of the citizen ID, genuine and then edited
        String png = p.certificate(o("credential", cid)).getString("png");
        JSONObject photo = p.photo(o("org", bank, "image", "data:image/png;base64," + png));
        assertEquals(photo.toString(), "VALID", photo.getString("headline"));
        java.awt.image.BufferedImage img = CertificateImage.read(png);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(java.awt.Color.BLACK);
        g.fillRect(500, 360, 200, 30);
        g.dispose();
        assertEquals("TAMPERED", p.photo(o("org", bank, "image", CertificateImage.toPngBase64(img))).getString("headline"));

        assertTrue(p.state().getInt("txCount") > 15);
    }
}
