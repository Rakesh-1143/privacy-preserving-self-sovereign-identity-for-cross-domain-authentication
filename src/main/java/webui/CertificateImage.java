package webui;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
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

    /** Long and short side, in the shape of an A4 page. Certificates are drawn in landscape or in portrait. */
    public static final int W = 1600;
    public static final int H = 1132;
    /** Height of the security strip at the bottom that carries the hidden credential. */
    public static final int STRIP = 96;

    private static final byte[] MAGIC = "PPS1".getBytes(StandardCharsets.US_ASCII);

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
        return CertificateDesign.draw(vc);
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

    // ------------------------------------------------------------------ hidden data

    /** Draws the certificate and hides the signed credential in its security strip. */
    public static Rendered issue(JSONObject vc) {
        Rendered r = render(vc);
        embed(r.image(), vc.toString().getBytes(StandardCharsets.UTF_8));
        return r;
    }

    private static int capacityBits(BufferedImage img) {
        return img.getWidth() * STRIP * 3;
    }

    /** True when the picture has the size of a certificate, in landscape or in portrait. */
    public static boolean certificateSize(BufferedImage img) {
        int w = img.getWidth(), h = img.getHeight();
        return w == W && h == H || w == H && h == W;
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
        if (all.length * 8L > capacityBits(img)) {
            throw new IllegalStateException("credential too large for the security strip");
        }
        int bit = 0;
        int total = all.length * 8;
        int w = img.getWidth(), h = img.getHeight();
        for (int y = h - STRIP; y < h && bit < total; y++) {
            for (int x = 0; x < w && bit < total; x++) {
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
        if (!certificateSize(img)) {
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
        if (len <= 0 || (len + head.length) * 8L > capacityBits(img)) {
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
        private int x = 0, y, ch = 2, rgb;

        BitReader(BufferedImage img) {
            this.img = img;
            y = img.getHeight() - STRIP;
            rgb = img.getRGB(0, y);
        }

        int bit() {
            int b = (rgb >> (ch * 8)) & 1;
            if (--ch < 0) {
                ch = 2;
                if (++x == img.getWidth()) {
                    x = 0;
                    y++;
                }
                if (y < img.getHeight()) {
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
        BufferedImage exp = expected.image();
        int w = exp.getWidth(), h = exp.getHeight();
        if (upload.getWidth() != w || upload.getHeight() != h) {
            out.add(new Change(new Rectangle(0, 0, upload.getWidth(), upload.getHeight()), List.of("picture size")));
            return out;
        }
        int cols = (w + CELL - 1) / CELL, rows = (h - STRIP + CELL - 1) / CELL;
        boolean[][] hit = new boolean[rows][cols];
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                int n = 0;
                for (int y = r * CELL; y < Math.min((r + 1) * CELL, h - STRIP); y++) {
                    for (int x = c * CELL; x < Math.min((c + 1) * CELL, w); x++) {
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
                    if (b.intersects(box) && changedPixels(exp, upload, b.intersection(box)) >= MIN_PIXELS) {
                        fields.add(name);
                    }
                });
                out.add(new Change(box, fields));
            }
        }
        return out;
    }

    private static int changedPixels(BufferedImage a, BufferedImage b, Rectangle area) {
        Rectangle r = area.intersection(new Rectangle(0, 0, a.getWidth(), a.getHeight()));
        int n = 0;
        for (int y = r.y; y < r.y + r.height; y++) {
            for (int x = r.x; x < r.x + r.width; x++) {
                n += differs(a.getRGB(x, y), b.getRGB(x, y)) ? 1 : 0;
            }
        }
        return n;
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
