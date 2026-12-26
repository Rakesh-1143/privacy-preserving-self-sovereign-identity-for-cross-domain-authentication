package webui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.CRC32;
import java.util.zip.DataFormatException;
import java.util.zip.Deflater;
import java.util.zip.Inflater;

import javax.imageio.ImageIO;

import org.json.JSONObject;

/**
 * The certificate as a picture (PNG), for the "certificate photo check".
 *
 * <p>When the college issues a degree, the signed W3C Verifiable Credential is drawn as a
 * certificate and also hidden inside the picture: its bytes are written into the lowest bit
 * of every colour in the "security strip" at the bottom of the certificate (invisible to the
 * eye). When a picture is uploaded, the bank
 * <ol>
 * <li>reads the hidden credential back (none found: the picture was not issued with PPSSI-CDA),</li>
 * <li>lets the real PPSSI-CDA verifier check it (issuer signature, trust, revocation), and</li>
 * <li>draws the certificate again from the signed values and compares it with the upload pixel
 * by pixel, so a name, year or degree painted over in an image editor is found and boxed in red.</li>
 * </ol>
 */
public final class CertificateImage {

    public static final int W = 1200;
    public static final int H = 850;
    /** Height of the security strip at the bottom that carries the hidden credential. */
    public static final int STRIP = 96;

    private static final byte[] MAGIC = "PPS1".getBytes(StandardCharsets.US_ASCII);
    private static final Color NAVY = new Color(0x1b2a4a);
    private static final Color GOLD = new Color(0xb08d3c);
    private static final Color PAPER = new Color(0xfbf8f0);
    private static final Color INK = new Color(0x22262e);

    private CertificateImage() {
    }

    /** One picture plus where each signed value is drawn on it. */
    public record Rendered(BufferedImage image, Map<String, Rectangle> boxes) {
    }

    /** A changed area found when comparing the upload with the certificate the college signed. */
    public record Change(Rectangle box, List<String> fields) {
    }

    /** Draws the certificate for a signed credential (no hidden data yet). Same input, same pixels. */
    public static Rendered render(JSONObject vc) {
        JSONObject s = vc.getJSONObject("credentialSubject");
        String issuerDid = vc.optString("issuer");
        BufferedImage img = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);

        g.setColor(PAPER);
        g.fillRect(0, 0, W, H);
        // borders
        g.setColor(NAVY);
        g.setStroke(new BasicStroke(10));
        g.drawRect(18, 18, W - 36, H - STRIP - 30);
        g.setColor(GOLD);
        g.setStroke(new BasicStroke(2));
        g.drawRect(32, 32, W - 64, H - STRIP - 58);

        Map<String, Rectangle> boxes = new LinkedHashMap<>();
        String issuerName = issuerName(issuerDid);
        String domain = issuerDid.startsWith("did:ppssi:") ? issuerDid.split(":")[2] : "";
        String domainLabel = domain.isEmpty() ? "" : Character.toUpperCase(domain.charAt(0)) + domain.substring(1) + " domain  \u2022  ";
        centered(g, issuerName.toUpperCase(), new Font(Font.SERIF, Font.BOLD, 34), NAVY, 100);
        centered(g, domainLabel + issuerDid, new Font(Font.SANS_SERIF, Font.PLAIN, 16), GOLD, 130);
        Font label = new Font(Font.SERIF, Font.PLAIN, 22);
        Font value = new Font(Font.SERIF, Font.BOLD, 26);
        String type = credentialType(vc);
        if ("DegreeCredential".equals(type)) {
            centered(g, "Degree Certificate", new Font(Font.SERIF, Font.BOLD | Font.ITALIC, 52), INK, 205);
            centered(g, "This is to certify that", new Font(Font.SERIF, Font.PLAIN, 22), INK, 260);
            boxes.put("name", centered(g, s.optString("name"), new Font(Font.SERIF, Font.BOLD, 44), NAVY, 320));
            boxes.put("rollNumber", pair(g, "Roll number:", s.optString("rollNumber"), label, value, 375));
            centered(g, "has been awarded the degree of", label, INK, 425);
            boxes.put("degree", centered(g, s.optString("degree"), new Font(Font.SERIF, Font.BOLD, 36), NAVY, 478));
            boxes.put("graduationYear", pair(g, "Year of graduation:", s.optString("graduationYear"), label, value, 530));
        } else {
            centered(g, CredentialCatalog.title(type), new Font(Font.SERIF, Font.BOLD | Font.ITALIC, 48), INK, 205);
            centered(g, "This is to certify that", new Font(Font.SERIF, Font.PLAIN, 22), INK, 255);
            boxes.put("name", centered(g, s.optString("name"), new Font(Font.SERIF, Font.BOLD, 42), NAVY, 312));
            int y = 372;
            for (String f : s.keySet().stream()
                    .sorted(java.util.Comparator.comparingInt(k -> CredentialCatalog.order(type, k))).toList()) {
                if (f.equals("name")) {
                    continue;
                }
                boxes.put(f, pair(g, CredentialCatalog.label(f) + ":", s.optString(f), label, value, y));
                y += s.length() > 5 ? 46 : 52;
                if (y > 600) {
                    break;
                }
            }
        }

        Font small = new Font(Font.SANS_SERIF, Font.PLAIN, 14);
        g.setFont(small);
        g.setColor(INK);
        g.drawString("Credential ID: " + vc.optString("id"), 70, 630);
        g.drawString("Issued: " + vc.optString("issuanceDate").replace('T', ' ').replaceAll("\\..*", "") + " UTC", 70, 652);
        g.drawString("Valid until: " + vc.optString("expirationDate").substring(0, Math.min(10, vc.optString("expirationDate").length())), 70, 674);
        g.drawString("Format: W3C Verifiable Credential  \u2022  Signature: DisIMS (pairing-based)", 70, 696);
        g.setFont(new Font(Font.SANS_SERIF, Font.ITALIC, 13));
        g.setColor(new Color(0x8a6d1f));
        g.drawString("Research prototype (PPSSI-CDA demo). Not an official document.", 70, 724);

        // seal
        int cx = W - 190, cy = 655, r = 70;
        g.setColor(new Color(0xc9a54a));
        g.fill(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
        g.setColor(NAVY);
        g.setStroke(new BasicStroke(3));
        g.draw(new Ellipse2D.Double(cx - r + 8, cy - r + 8, 2 * r - 16, 2 * r - 16));
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        FontMetrics fm = g.getFontMetrics();
        g.drawString("PPSSI", cx - fm.stringWidth("PPSSI") / 2, cy - 4);
        g.drawString("CDA", cx - fm.stringWidth("CDA") / 2, cy + 18);

        // security strip (carries the hidden credential)
        int y0 = H - STRIP;
        g.setPaint(new GradientPaint(0, y0, new Color(0x1b2a4a), W, H, new Color(0x2f5d8a)));
        g.fillRect(0, y0, W, STRIP);
        g.setColor(new Color(255, 255, 255, 40));
        for (int x = -STRIP; x < W; x += 14) {
            g.drawLine(x, H, x + STRIP, y0);
        }
        g.setColor(Color.WHITE);
        g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
        g.drawString("SECURED BY PPSSI-CDA", 40, y0 + 42);
        g.setFont(new Font(Font.SANS_SERIF, Font.PLAIN, 14));
        g.drawString("Digitally signed W3C Verifiable Credential  \u2022  tamper-evident", 40, y0 + 68);
        g.dispose();
        return new Rendered(img, boxes);
    }

    private static Rectangle centered(Graphics2D g, String text, Font f, Color c, int baseline) {
        g.setFont(f);
        g.setColor(c);
        FontMetrics fm = g.getFontMetrics();
        int w = fm.stringWidth(text);
        int x = (W - w) / 2;
        g.drawString(text, x, baseline);
        return new Rectangle(x - 6, baseline - fm.getAscent() - 4, w + 12, fm.getAscent() + fm.getDescent() + 8);
    }

    private static Rectangle pair(Graphics2D g, String label, String value, Font lf, Font vf, int baseline) {
        g.setFont(lf);
        int lw = g.getFontMetrics().stringWidth(label + " ");
        g.setFont(vf);
        FontMetrics vm = g.getFontMetrics();
        int vw = vm.stringWidth(value);
        int x = (W - lw - vw) / 2;
        g.setFont(lf);
        g.setColor(INK);
        g.drawString(label + " ", x, baseline);
        g.setFont(vf);
        g.setColor(NAVY);
        g.drawString(value, x + lw, baseline);
        return new Rectangle(x + lw - 6, baseline - vm.getAscent() - 4, vw + 12, vm.getAscent() + vm.getDescent() + 8);
    }

    /** Display names of organisations, registered when they create their DID (see {@link Portal}). */
    static final Map<String, String> NAMES = new java.util.concurrent.ConcurrentHashMap<>();

    static String issuerName(String did) {
        String n = NAMES.get(did);
        if (n != null) {
            return n;
        }
        if (did.endsWith(":jntua")) {
            return "JNTUA";
        }
        return did.substring(did.lastIndexOf(':') + 1);
    }

    private static String credentialType(JSONObject vc) {
        org.json.JSONArray t = vc.optJSONArray("type");
        for (int i = 0; t != null && i < t.length(); i++) {
            if (!"VerifiableCredential".equals(t.optString(i))) {
                return t.optString(i);
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ hidden data

    /** Draws the certificate and hides the signed credential in its security strip. */
    public static Rendered issue(JSONObject vc) {
        Rendered r = render(vc);
        embed(r.image(), vc.toString().getBytes(StandardCharsets.UTF_8));
        return r;
    }

    private static int capacityBits() {
        return W * STRIP * 3;
    }

    static void embed(BufferedImage img, byte[] data) {
        // [Technique] Steganography: the signed credential is hidden in the lowest bit of each colour
        Deflater d = new Deflater(Deflater.BEST_COMPRESSION);
        d.setInput(data);
        d.finish();
        ByteArrayOutputStream z = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        while (!d.finished()) {
            z.write(buf, 0, d.deflate(buf));
        }
        d.end();
        byte[] packed = z.toByteArray();
        CRC32 crc = new CRC32();
        crc.update(packed);
        ByteBuffer bb = ByteBuffer.allocate(MAGIC.length + 8 + packed.length);
        bb.put(MAGIC).putInt(packed.length).putInt((int) crc.getValue()).put(packed);
        byte[] all = bb.array();
        if (all.length * 8L > capacityBits()) {
            throw new IllegalStateException("credential too large for the security strip");
        }
        int bit = 0;
        int total = all.length * 8;
        for (int y = H - STRIP; y < H && bit < total; y++) {
            for (int x = 0; x < W && bit < total; x++) {
                int rgb = img.getRGB(x, y);
                for (int ch = 2; ch >= 0 && bit < total; ch--) { // R, G, B
                    int b = (all[bit >> 3] >> (7 - (bit & 7))) & 1;
                    rgb = (rgb & ~(1 << (ch * 8))) | (b << (ch * 8));
                    bit++;
                }
                img.setRGB(x, y, rgb);
            }
        }
    }

    /** The credential hidden in a picture, or null when there is none (or it was damaged). */
    public static String extract(BufferedImage img) {
        // [Algorithm P8.1] Certificate Image Check: read the hidden credential back from the security strip
        if (img.getWidth() != W || img.getHeight() != H) {
            return null;
        }
        BitReader in = new BitReader(img);
        byte[] head = in.read(MAGIC.length + 8);
        for (int i = 0; i < MAGIC.length; i++) {
            if (head[i] != MAGIC[i]) {
                return null;
            }
        }
        ByteBuffer bb = ByteBuffer.wrap(head, MAGIC.length, 8);
        int len = bb.getInt();
        int crcWant = bb.getInt();
        if (len <= 0 || (len + head.length) * 8L > capacityBits()) {
            return null;
        }
        byte[] packed = in.read(len);
        CRC32 crc = new CRC32();
        crc.update(packed);
        if ((int) crc.getValue() != crcWant) {
            return null;
        }
        Inflater inf = new Inflater();
        inf.setInput(packed);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try {
            while (!inf.finished()) {
                int n = inf.inflate(buf);
                if (n == 0 && (inf.needsInput() || inf.needsDictionary())) {
                    return null;
                }
                out.write(buf, 0, n);
            }
        } catch (DataFormatException e) {
            return null;
        } finally {
            inf.end();
        }
        return out.toString(StandardCharsets.UTF_8);
    }

    private static final class BitReader {
        private final BufferedImage img;
        private int x = 0, y = H - STRIP, ch = 2, rgb;

        BitReader(BufferedImage img) {
            this.img = img;
            rgb = img.getRGB(0, y);
        }

        int bit() {
            int b = (rgb >> (ch * 8)) & 1;
            if (--ch < 0) {
                ch = 2;
                if (++x == W) {
                    x = 0;
                    y++;
                }
                if (y < H) {
                    rgb = img.getRGB(x, y);
                }
            }
            return b;
        }

        byte[] read(int n) {
            byte[] out = new byte[n];
            for (int i = 0; i < n; i++) {
                int v = 0;
                for (int k = 0; k < 8; k++) {
                    v = (v << 1) | bit();
                }
                out[i] = (byte) v;
            }
            return out;
        }
    }

    // ------------------------------------------------------------------ pixel comparison

    private static final int CELL = 12;
    private static final int PIXEL_DIFF = 48;
    private static final int MIN_PIXELS = 3;

    /**
     * Areas where the uploaded picture differs from the certificate drawn from the signed values
     * (the security strip is skipped: it is checked through the hidden credential).
     */
    public static List<Change> compare(Rendered expected, BufferedImage upload) {
        List<Change> out = new ArrayList<>();
        // [Technique] Tamper detection: the certificate is drawn again from the signed values
        // [Algorithm P8.2] Certificate Image Check: compare the upload with it pixel by pixel
        if (upload.getWidth() != W || upload.getHeight() != H) {
            out.add(new Change(new Rectangle(0, 0, W, H), List.of("picture size")));
            return out;
        }
        BufferedImage exp = expected.image();
        int cols = (W + CELL - 1) / CELL, rows = (H - STRIP + CELL - 1) / CELL;
        boolean[][] hit = new boolean[rows][cols];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int n = 0;
                for (int y = r * CELL; y < Math.min((r + 1) * CELL, H - STRIP); y++) {
                    for (int x = c * CELL; x < Math.min((c + 1) * CELL, W); x++) {
                        if (differs(exp.getRGB(x, y), upload.getRGB(x, y))) {
                            n++;
                        }
                    }
                }
                hit[r][c] = n >= MIN_PIXELS;
            }
        }
        // group touching cells into boxes
        boolean[][] seen = new boolean[rows][cols];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                if (!hit[r][c] || seen[r][c]) {
                    continue;
                }
                int minR = r, maxR = r, minC = c, maxC = c;
                List<int[]> stack = new ArrayList<>();
                stack.add(new int[] { r, c });
                seen[r][c] = true;
                while (!stack.isEmpty()) {
                    int[] p = stack.remove(stack.size() - 1);
                    minR = Math.min(minR, p[0]);
                    maxR = Math.max(maxR, p[0]);
                    minC = Math.min(minC, p[1]);
                    maxC = Math.max(maxC, p[1]);
                    for (int dr = -2; dr <= 2; dr++) {
                        for (int dc = -2; dc <= 2; dc++) {
                            int rr = p[0] + dr, cc = p[1] + dc;
                            if (rr >= 0 && rr < rows && cc >= 0 && cc < cols && hit[rr][cc] && !seen[rr][cc]) {
                                seen[rr][cc] = true;
                                stack.add(new int[] { rr, cc });
                            }
                        }
                    }
                }
                Rectangle box = new Rectangle(minC * CELL - 4, minR * CELL - 4, (maxC - minC + 1) * CELL + 8,
                        (maxR - minR + 1) * CELL + 8);
                List<String> fields = new ArrayList<>();
                expected.boxes().forEach((name, b) -> {
                    if (b.intersects(box)) {
                        fields.add(name);
                    }
                });
                out.add(new Change(box, fields));
            }
        }
        return out;
    }

    private static boolean differs(int a, int b) {
        for (int sh = 0; sh <= 16; sh += 8) {
            if (Math.abs(((a >> sh) & 0xff) - ((b >> sh) & 0xff)) > PIXEL_DIFF) {
                return true;
            }
        }
        return false;
    }

    /** The upload with the changed areas boxed in red. */
    public static BufferedImage markChanges(BufferedImage upload, List<Change> changes) {
        BufferedImage out = new BufferedImage(upload.getWidth(), upload.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.drawImage(upload, 0, 0, null);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        for (Change c : changes) {
            g.setColor(new Color(220, 30, 30, 60));
            g.fill(c.box());
            g.setColor(new Color(220, 30, 30));
            g.setStroke(new BasicStroke(4));
            g.draw(c.box());
        }
        g.dispose();
        return out;
    }

    // ------------------------------------------------------------------ PNG helpers

    public static String toPngBase64(BufferedImage img) {
        try {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            ImageIO.write(img, "png", b);
            return Base64.getEncoder().encodeToString(b.toByteArray());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Reads an uploaded picture, given as base64 or as a data: URL. Null when it is not an image. */
    public static BufferedImage read(String base64OrDataUrl) {
        String s = base64OrDataUrl;
        int comma = s.indexOf(',');
        if (s.startsWith("data:") && comma > 0) {
            s = s.substring(comma + 1);
        }
        try {
            byte[] bytes = Base64.getMimeDecoder().decode(s);
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(bytes));
            if (img == null) {
                return null;
            }
            if (img.getType() != BufferedImage.TYPE_INT_RGB) {
                BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = rgb.createGraphics();
                g.setColor(Color.WHITE);
                g.fillRect(0, 0, img.getWidth(), img.getHeight());
                g.drawImage(img, 0, 0, null);
                g.dispose();
                img = rgb;
            }
            return img;
        } catch (IllegalArgumentException | IOException e) {
            return null;
        }
    }
}
