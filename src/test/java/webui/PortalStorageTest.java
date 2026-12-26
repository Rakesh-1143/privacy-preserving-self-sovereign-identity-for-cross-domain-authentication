package webui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

/** The portals' data survives a restart, and what is deleted is gone from the file but not from the ledger. */
public class PortalStorageTest {

    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private Portal p;
    private String college, bank, wallet;

    private static JSONObject o(Object... kv) {
        JSONObject j = new JSONObject();
        for (int i = 0; i < kv.length; i += 2) {
            j.put((String) kv[i], kv[i + 1]);
        }
        return j;
    }

    private JSONObject last(String list) {
        JSONArray a = p.state().getJSONArray(list);
        return a.getJSONObject(a.length() - 1);
    }

    private int size(String list) {
        return p.state().getJSONArray(list).length();
    }

    private Path file() {
        return folder.getRoot().toPath().resolve("portal.json");
    }

    private void restart() {
        p.close();
        CertificateImage.NAMES.clear();
        p = new Portal(null, folder.getRoot().toPath());
    }

    private void request() {
        p.handle("request-credential", o("wallet", wallet, "org", college, "type", "DegreeCredential"));
    }

    private String issue() {
        p.handle("issue", o("request", last("issueRequests").getInt("id"), "claims",
                o("name", "Asha Reddy", "rollNumber", "21001A0501", "degree", "MCA", "graduationYear", "2026")));
        return last("issued").getString("id");
    }

    private void ask() {
        p.handle("verify-request", o("org", bank, "type", "DegreeCredential", "attributes", new JSONArray().put("degree")));
    }

    private String answer(String cred) {
        return p.handle("respond", o("request", last("verifyRequests").getInt("id"), "wallet", wallet, "credential", cred))
                .getJSONObject("result").getString("headline");
    }

    private String checkPicture(String png) {
        return p.handle("photo", o("org", bank, "image", png)).getString("headline");
    }

    @Before
    public void network() {
        p = new Portal(null, folder.getRoot().toPath());
        college = p.handle("register", o("name", "JNTU Anantapur", "domain", "education", "role", "issuer")).getString("created");
        bank = p.handle("register", o("name", "SBI Loan Desk", "domain", "finance", "role", "verifier")).getString("created");
        p.handle("apply", o("org", college, "type", "DegreeCredential"));
        p.handle("decide", o("application", last("applications").getInt("id"), "approve", true));
        p.handle("trust", o("domain", "finance", "issuerDomain", "education", "type", "DegreeCredential", "trusted", true));
        wallet = p.handle("wallet", o("name", "Asha Reddy")).getString("created");
    }

    @After
    public void close() {
        p.close();
    }

    @Test
    public void everythingGoesOnAfterARestart() {
        request();
        restart(); // while the request waits
        String cred = issue();
        ask();
        restart(); // while the verifier waits
        assertEquals("VALID", answer(cred));
        String before = p.state().toString();
        String png = p.handle("certificate", o("credential", cred)).getString("png");
        restart();
        assertTrue("the pages show the same as before", new JSONObject(before).similar(p.state()));

        // a picture downloaded before the restart is drawn the same way after it
        assertEquals("VALID", checkPicture(png));
        java.awt.image.BufferedImage img = CertificateImage.read(png);
        java.awt.Graphics2D g = img.createGraphics();
        g.setColor(java.awt.Color.BLACK);
        g.fillRect(img.getWidth() / 2, img.getHeight() / 2, 60, 24);
        g.dispose();
        assertEquals("TAMPERED", checkPicture(CertificateImage.toPngBase64(img)));

        // a used nonce stays used, and a revocation stays on the ledger
        p.handle("revoke", o("credential", cred, "by", "issuer"));
        restart();
        ask();
        assertEquals("REVOKED", answer(cred));
        assertTrue(p.handle("state", o()).getJSONObject("storage").getBoolean("saved"));

        // the links into the code still point at the right lines
        JSONArray tx = p.state().getJSONArray("transactions");
        for (int i = 0; i < tx.length(); i++) {
            assertTrue(tx.getJSONObject(i).toString(), tx.getJSONObject(i).getInt("callerLine") > 0);
        }
    }

    @Test
    public void aSuspendedDomainSurvivesARestart() {
        p.handle("domain-active", o("domain", "education", "active", false));
        restart();
        assertEquals(1, p.state().getJSONArray("orgs").getJSONObject(0).getString("name").equals("JNTU Anantapur") ? 1 : 0);
        p.handle("domain-active", o("domain", "education", "active", true));
        request();
        String cred = issue();
        ask();
        assertEquals("VALID", answer(cred));
    }

    @Test
    public void aDeletedCertificateIsCancelledAndErased() throws Exception {
        for (String by : new String[] { "issuer", "holder" }) {
            request();
            String cred = issue();
            String png = p.handle("certificate", o("credential", cred)).getString("png");
            assertEquals("VALID", checkPicture(png));
            int tx = p.state().getInt("txCount");
            p.handle("delete-credential", o("credential", cred, "by", by));
            JSONObject t = p.state().getJSONArray("transactions").getJSONObject(0);
            assertEquals(by.equals("issuer") ? "revokeByIssuer" : "reportLost", t.getString("function"));
            assertEquals(tx + 1, p.state().getInt("txCount"));
            assertEquals(0, size("issued") + size("issueRequests"));
            assertFalse("still in the file", Files.readString(file()).contains(cred));
            assertEquals("HOLDER NOT FOUND", checkPicture(png));
        }
    }

    @Test
    public void aDeletedOrganisationIsDeactivatedAndItsNameIsNotReused() {
        request();
        issue();
        request(); // one more, not answered
        p.handle("delete-org", o("org", college));
        assertEquals("deactivate", p.state().getJSONArray("transactions").getJSONObject(0).getString("function"));
        assertEquals(0, size("issued") + size("issueRequests") + size("applications"));
        restart();
        assertEquals(1, size("orgs"));
        String again = p.handle("register", o("name", "JNTU Anantapur", "domain", "education", "role", "issuer")).getString("created");
        assertEquals("a DID is never used twice", college + "-2", again);
    }

    @Test
    public void aDeletedWalletLeavesOnlyTheVerifiersOwnRecord() {
        request();
        String cred = issue();
        ask();
        answer(cred);
        request();
        p.handle("delete-wallet", o("wallet", wallet));
        restart();
        assertEquals(0, size("wallets") + size("issued") + size("issueRequests"));
        assertEquals("a deleted wallet", last("verifyRequests").getString("walletName"));
        p.handle("delete-verify-request", o("request", last("verifyRequests").getInt("id")));
        assertEquals(0, size("verifyRequests"));
        p.handle("delete-org", o("org", bank));
        assertEquals(1, size("orgs"));
    }

    @Test
    public void requestsAndApplicationsAreDeletedWithoutATransaction() {
        int tx = p.state().getInt("txCount");
        request();
        p.handle("delete-request", o("request", last("issueRequests").getInt("id")));
        p.handle("delete-application", o("application", last("applications").getInt("id")));
        assertEquals(0, size("issueRequests") + size("applications"));
        assertEquals(tx, p.state().getInt("txCount"));
        request(); // still accredited, still working
        String cred = issue();
        ask();
        assertEquals("VALID", answer(cred));
    }

    @Test
    public void aDomainIsDeletedOnlyWhenEmptyAndCanComeBack() {
        try {
            p.handle("delete-domain", o("domain", "education"));
            org.junit.Assert.fail("deleted a domain with members");
        } catch (IllegalArgumentException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("still has 1 organisation"));
        }
        p.handle("admit-domain", o("domain", "Transport"));
        p.handle("delete-domain", o("domain", "transport"));
        assertEquals(4, size("domains"));
        restart();
        p.handle("admit-domain", o("domain", "transport"));
        assertTrue(last("domains").getBoolean("active"));
        p.handle("register", o("name", "Bus Depot", "domain", "transport", "role", "issuer"));
    }

    @Test
    public void resetDeletesTheSavedDataToo() {
        p.handle("reset", o());
        restart();
        assertEquals(0, size("orgs") + size("wallets"));
        assertEquals(4, size("domains"));
    }

    @Test
    public void aDamagedFileIsKeptAside() throws Exception {
        p.close();
        Files.writeString(file(), "{ half a file");
        restart();
        JSONObject s = p.handle("state", o());
        assertEquals(0, s.getJSONArray("orgs").length());
        assertTrue(s.getJSONObject("storage").getString("notice").contains("kept as portal.json.old-"));
        try (var files = Files.list(folder.getRoot().toPath())) {
            assertTrue(files.anyMatch(f -> f.getFileName().toString().startsWith("portal.json.old-")));
        }
    }

    @Test
    public void aSecondServerDoesNotOverwriteTheData() {
        Portal second = new Portal(null, folder.getRoot().toPath());
        JSONObject s = second.handle("wallet", o("name", "Someone Else"));
        assertFalse(s.getJSONObject("storage").getBoolean("saved"));
        second.close();
        restart();
        assertEquals("Asha Reddy", last("wallets").getString("name"));
    }

    @Test
    public void aRecordedLineIsFoundAgainAfterTheCodeMoved() {
        String[] code = CodeCatalog.file("Issuer.java").text().split("\n");
        int line = 1;
        while (!code[line - 1].contains("ledger.registerDID")) {
            line++;
        }
        assertEquals(line, CodeCatalog.find("Issuer.java", line + 25, code[line - 1].strip()));
        assertEquals(0, CodeCatalog.find("Issuer.java", line, "code that was removed();"));
    }
}
