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
}
