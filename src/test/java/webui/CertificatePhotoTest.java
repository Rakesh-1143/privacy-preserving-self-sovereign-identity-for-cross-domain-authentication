package webui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;

import javax.imageio.ImageIO;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

/** The certificate photo check: genuine, edited, unsigned, fake-issuer and cancelled pictures. */
public class CertificatePhotoTest {

    private static JSONObject claims() {
        return new JSONObject().put("name", "Asha Reddy").put("rollNumber", "21001A0501")
                .put("degree", "B.Tech CSE").put("graduationYear", "2026");
    }

    private static BufferedImage decode(String b64) throws Exception {
        return CertificateImage.read(b64);
    }

    private static String png(BufferedImage img) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ImageIO.write(img, "png", b);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(b.toByteArray());
    }

    private static String jpg(BufferedImage img) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        ImageIO.write(img, "jpg", b);
        return Base64.getEncoder().encodeToString(b.toByteArray());
    }

    @Test
    public void genuinePictureIsValidAndEditedPictureIsCaught() throws Exception {
        TryItLab lab = new TryItLab();
        JSONObject issued = lab.issue(new JSONObject().put("issuer", "jntua").put("claims", claims()));
        String original = issued.getString("certificatePng");
        BufferedImage img = decode(original);
        assertNotNull(CertificateImage.extract(img));

        JSONObject ok = lab.verifyPhoto(new JSONObject().put("image", original));
        assertEquals(ok.toString(), "VALID", ok.getString("headline"));
        assertTrue(ok.getBoolean("accepted"));

        // paint over the year, like a forger in an image editor
        JSONArray box = issued.getJSONObject("fieldBoxes").getJSONArray("graduationYear");
        Graphics2D g = img.createGraphics();
        g.setColor(new Color(0xfbf8f0));
        g.fillRect(box.getInt(0), box.getInt(1), box.getInt(2), box.getInt(3));
        g.setColor(new Color(0x1b2a4a));
        g.setFont(new Font(Font.SERIF, Font.BOLD, 26));
        g.drawString("2020", box.getInt(0) + 6, box.getInt(1) + box.getInt(3) - 10);
        g.dispose();
        JSONObject bad = lab.verifyPhoto(new JSONObject().put("image", png(img)));
        assertEquals("TAMPERED", bad.getString("headline"));
        assertFalse(bad.getBoolean("accepted"));
        assertTrue(bad.getJSONArray("changes").toString().contains("graduationYear"));
    }

    @Test
    public void unsignedOrRecompressedPictureIsFake() throws Exception {
        TryItLab lab = new TryItLab();
        JSONObject issued = lab.issue(new JSONObject().put("issuer", "jntua").put("claims", claims()));
        BufferedImage plain = new BufferedImage(800, 600, BufferedImage.TYPE_INT_RGB);
        assertEquals("FAKE", lab.verifyPhoto(new JSONObject().put("image", png(plain))).getString("headline"));

        BufferedImage cert = decode(issued.getString("certificatePng"));
        assertNull(CertificateImage.extract(decode(jpg(cert))));
        assertEquals("FAKE", lab.verifyPhoto(new JSONObject().put("image", jpg(cert))).getString("headline"));
    }

    @Test
    public void fakeUniversityAndCancelledCertificatesAreRejected() throws Exception {
        TryItLab lab = new TryItLab();
        JSONObject fake = lab.issue(new JSONObject().put("issuer", "fake-univ").put("claims", claims()));
        assertEquals("UNTRUSTED ISSUER",
                lab.verifyPhoto(new JSONObject().put("image", fake.getString("certificatePng"))).getString("headline"));

        JSONObject issued = lab.issue(new JSONObject().put("issuer", "jntua").put("claims", claims()));
        lab.revoke(new JSONObject().put("credentialId", issued.getString("credentialId")).put("by", "holder"));
        JSONObject r = lab.verifyPhoto(new JSONObject().put("image", issued.getString("certificatePng")));
        assertEquals("REVOKED", r.getString("headline"));

        JSONObject second = lab.issue(new JSONObject().put("issuer", "jntua").put("claims", claims()));
        lab.revoke(new JSONObject().put("credentialId", second.getString("credentialId")).put("by", "issuer"));
        assertEquals("REVOKED",
                lab.verifyPhoto(new JSONObject().put("image", second.getString("certificatePng"))).getString("headline"));
    }

    private static JSONObject credential(CredentialCatalog.Type t, JSONObject claims) {
        return new JSONObject().put("type", new JSONArray().put("VerifiableCredential").put(t.id()))
                .put("issuer", "did:ppssi:" + t.domain() + ":sample-office").put("id", "urn:uuid:2a75a9fd-7804-4ee5-a8d2-360eed543293")
                .put("issuanceDate", "2026-12-26T10:42:02Z").put("expirationDate", "2031-12-26T00:00:00Z").put("credentialSubject", claims);
    }

    /** Every value of every certificate type, painted over as the forgery tool does it, is found, and only that value is named. */
    @Test
    public void everyEditedFieldOfEveryTypeIsCaught() {
        for (CredentialCatalog.Type t : CredentialCatalog.all()) {
            JSONObject c = new JSONObject();
            t.fields().forEach(f -> c.put(f, CredentialCatalog.field(f).example()));
            JSONObject vc = credential(t, c);
            BufferedImage original = CertificateImage.issue(vc).image();
            CertificateImage.Rendered again = CertificateImage.render(new JSONObject(CertificateImage.extract(original)));
            assertTrue(t.id(), CertificateImage.compare(again, original).isEmpty());
            for (String f : t.fields()) {
                BufferedImage img = new BufferedImage(original.getWidth(), original.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = img.createGraphics();
                g.drawImage(original, 0, 0, null);
                java.awt.Rectangle b = again.boxes().get(f);
                g.setColor(Color.WHITE);
                g.fill(b);
                g.setColor(new Color(0x1f2937));
                g.setFont(new Font(Font.SERIF, Font.BOLD, (int) (b.height * 0.62)));
                g.drawString("X", b.x + b.width / 2, b.y + b.height * 3 / 4);
                g.dispose();
                assertNotNull(CertificateImage.extract(img));
                java.util.Set<String> named = new java.util.HashSet<>();
                CertificateImage.compare(again, img).forEach(x -> named.addAll(x.fields()));
                assertEquals(t.id(), java.util.Set.of(f), named);
            }
        }
    }

    /** The longest values the forms allow stay on the page. */
    @Test
    public void longValuesStayOnThePage() {
        String words = "Sri Venkata Satya Naga Lakshmi Narasimha Subrahmanyeswara Prasad Rao Chowdary Ge";
        for (CredentialCatalog.Type t : CredentialCatalog.all()) {
            JSONObject c = new JSONObject();
            t.fields().forEach(f -> {
                String kind = CredentialCatalog.field(f).kind();
                c.put(f, kind.equals("name") || kind.equals("text") ? words : kind.equals("id") ? "A".repeat(40)
                        : kind.equals("amount") ? "999999999999.99" : CredentialCatalog.field(f).example());
            });
            CertificateImage.Rendered r = CertificateImage.render(credential(t, c));
            java.awt.Rectangle page = new java.awt.Rectangle(30, 30, r.image().getWidth() - 60, r.image().getHeight() - CertificateImage.STRIP - 60);
            assertEquals(t.id(), t.fields().size(), r.boxes().size());
            r.boxes().forEach((f, b) -> assertTrue(t.id() + " " + f + b, page.contains(b)));
        }
    }

    @Test
    public void valuesArePrintedTheIndianWay() {
        assertEquals("1,23,45,678.50", CertificateDesign.grouped("12345678.50"));
        assertEquals("999", CertificateDesign.grouped("999"));
        assertEquals("Rupees Four Lakh Eighty Thousand Only", CertificateDesign.inWords("480000"));
        assertEquals("Rupees One Crore Two Lakh Three Hundred Five and Fifty Paise Only", CertificateDesign.inWords("10200305.5"));
        assertEquals("14 March 2026", CertificateDesign.day("2026-03-14"));
    }
}
