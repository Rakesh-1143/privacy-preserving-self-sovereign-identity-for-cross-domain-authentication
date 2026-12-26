package webui;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Composite;
import java.awt.Font;
import java.awt.FontFormatException;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.RadialGradientPaint;
import java.awt.Shape;
import java.awt.Stroke;
import java.awt.font.TextAttribute;
import java.awt.geom.AffineTransform;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * The ornaments of a certificate picture: fonts, fine-line (guilloche) backgrounds and borders, emblems,
 * seals, rubber stamps and signatures. Every emblem and signature is invented for this demo; none is
 * taken from a real institution. Everything is drawn from its arguments only, never from a random
 * number or the clock, because the photo check draws the certificate again and compares the pixels.
 */
final class CertificateArt {

    // ------------------------------------------------------------------ fonts

    /** The fonts ship with the project, so a certificate looks the same on every computer. */
    enum Face {
        CAPS("Cinzel_600SemiBold"), BODY("EBGaramond_500Medium"), BOLD("EBGaramond_700Bold"),
        ITALIC("EBGaramond_500Medium_Italic"), GOTHIC("UnifrakturCook_700Bold"), NAME("PinyonScript_400Regular"),
        SCRIPT("GreatVibes_400Regular"), SANS("SourceSans3_400Regular"), SANS_BOLD("SourceSans3_700Bold"),
        SIGN_1("MrsSaintDelafield_400Regular"), SIGN_2("HerrVonMuellerhoff_400Regular"), SIGN_3("MrDeHaviland_400Regular");

        private final Font base;

        Face(String file) {
            Font f;
            try (InputStream in = CertificateArt.class.getResourceAsStream("/webui/fonts/" + file + ".ttf")) {
                f = in == null ? new Font(Font.SERIF, Font.PLAIN, 1) : Font.createFont(Font.TRUETYPE_FONT, in);
            } catch (IOException | FontFormatException e) {
                f = new Font(Font.SERIF, Font.PLAIN, 1);
            }
            base = f;
        }

        Font at(double size) {
            return base.deriveFont((float) size);
        }

        /** With extra space between the letters, as a part of the letter size. */
        Font at(double size, double spacing) {
            return at(size).deriveFont(Map.of(TextAttribute.TRACKING, (float) spacing));
        }
    }

    /** The font, or the computer's own serif font when the text has letters the font lacks (Telugu, for example). */
    static Font usable(Font f, String text) {
        return f.canDisplayUpTo(text) < 0 ? f : new Font(Font.SERIF, Font.BOLD, 1).deriveFont(f.getSize2D() * 0.85f);
    }

    static double width(Graphics2D g, String text, Font f) {
        return text.isEmpty() ? 0 : f.getStringBounds(text, g.getFontRenderContext()).getWidth();
    }

    private CertificateArt() {
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), a);
    }

    static Color mix(Color a, Color b, double t) {
        return new Color((int) (a.getRed() + (b.getRed() - a.getRed()) * t), (int) (a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                (int) (a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    // ------------------------------------------------------------------ fine lines

    /** Overlapping closed waves around a centre, as printed on banknotes and certificates. */
    static void rosette(Graphics2D g, double cx, double cy, double radius, int petals, int rings, Color c, float line) {
        g.setColor(c);
        g.setStroke(new BasicStroke(line));
        for (int k = 0; k < rings; k++) {
            double phase = 2 * Math.PI * k / rings;
            Path2D p = new Path2D.Double();
            int steps = petals * 28;
            for (int i = 0; i <= steps; i++) {
                double t = 2 * Math.PI * i / steps;
                double r = radius * (0.72 + 0.28 * Math.cos(petals * t + phase));
                double x = cx + r * Math.cos(t), y = cy + r * Math.sin(t);
                if (i == 0) {
                    p.moveTo(x, y);
                } else {
                    p.lineTo(x, y);
                }
            }
            p.closePath();
            g.draw(p);
        }
    }

    /** Pale waves across the whole page. */
    static void waves(Graphics2D g, int w, int h, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(0.9f));
        for (int y = -30; y < h + 30; y += 15) {
            Path2D p = new Path2D.Double();
            for (int x = 0; x <= w; x += 10) {
                double v = y + 13 * Math.sin(x / 92.0 + y / 70.0) + 5 * Math.sin(x / 31.0 - y / 110.0);
                if (x == 0) {
                    p.moveTo(x, v);
                } else {
                    p.lineTo(x, v);
                }
            }
            g.draw(p);
        }
    }

    /** A woven border band between two rectangles, with a rosette in each corner. */
    static void wovenBorder(Graphics2D g, int x, int y, int w, int h, int band, Color dark, Color light, Color paper) {
        g.setColor(dark);
        g.setStroke(new BasicStroke(band));
        g.draw(new Rectangle2D.Double(x + band / 2.0, y + band / 2.0, w - band, h - band));
        g.setColor(alpha(light, 215));
        g.setStroke(new BasicStroke(1.3f));
        for (int k = 0; k < 4; k++) {
            weave(g, x + band, y + band / 2.0, w - 2 * band, band * 0.36, k, false);
            weave(g, x + band, y + h - band / 2.0, w - 2 * band, band * 0.36, k, false);
            weave(g, y + band, x + band / 2.0, h - 2 * band, band * 0.36, k, true);
            weave(g, y + band, x + w - band / 2.0, h - 2 * band, band * 0.36, k, true);
        }
        g.setColor(light);
        g.setStroke(new BasicStroke(2.4f));
        g.draw(new Rectangle2D.Double(x - 5, y - 5, w + 10, h + 10));
        g.draw(new Rectangle2D.Double(x + band + 6, y + band + 6, w - 2 * band - 12, h - 2 * band - 12));
        g.setStroke(new BasicStroke(0.9f));
        g.draw(new Rectangle2D.Double(x + band + 13, y + band + 13, w - 2 * band - 26, h - 2 * band - 26));
        double r = band * 0.95;
        for (int i = 0; i < 4; i++) {
            double cx = i % 2 == 0 ? x + band / 2.0 : x + w - band / 2.0, cy = i < 2 ? y + band / 2.0 : y + h - band / 2.0;
            Shape disc = new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r);
            g.setColor(paper);
            g.fill(disc);
            rosette(g, cx, cy, r * 0.93, 12, 5, dark, 1f);
            g.setColor(light);
            g.setStroke(new BasicStroke(2.4f));
            g.draw(disc);
            g.fill(new Ellipse2D.Double(cx - r * 0.2, cy - r * 0.2, r * 0.4, r * 0.4));
        }
    }

    private static void weave(Graphics2D g, double from, double mid, double length, double height, int phase, boolean vertical) {
        double turns = Math.round(length / 52);
        Path2D p = new Path2D.Double();
        int steps = (int) (length / 3);
        for (int i = 0; i <= steps; i++) {
            double a = from + length * i / steps, b = mid + height * Math.sin(2 * Math.PI * turns * i / steps + phase * Math.PI / 2);
            double px = vertical ? b : a, py = vertical ? a : b;
            if (i == 0) {
                p.moveTo(px, py);
            } else {
                p.lineTo(px, py);
            }
        }
        g.draw(p);
    }

    // ------------------------------------------------------------------ emblems

    /** An invented emblem for a domain: a shield with a picture of its work, inside a wreath. */
    static void emblem(Graphics2D g, String domain, double cx, double cy, double r, Color dark, Color light) {
        AffineTransform old = g.getTransform();
        g.translate(cx, cy);
        g.scale(r / 100, r / 100);
        // wreath
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        for (int side = -1; side <= 1; side += 2) {
            g.setColor(light);
            g.draw(new Arc2D.Double(-88, -88, 176, 176, side > 0 ? -82 : 262, side > 0 ? 130 : -130, Arc2D.OPEN));
            for (int i = 0; i < 9; i++) {
                double a = Math.toRadians(80 - i * 15);
                AffineTransform t = g.getTransform();
                g.translate(side * 88 * Math.cos(a), 88 * Math.sin(a));
                g.scale(side, 1);
                g.rotate(a - Math.PI / 2);
                leaf(g, 0.45);
                leaf(g, -0.45);
                g.setTransform(t);
            }
        }
        // shield
        Path2D s = new Path2D.Double();
        s.moveTo(-54, -62);
        s.quadTo(-26, -56, 0, -70);
        s.quadTo(26, -56, 54, -62);
        s.lineTo(54, 4);
        s.curveTo(54, 40, 24, 58, 0, 70);
        s.curveTo(-24, 58, -54, 40, -54, 4);
        s.closePath();
        g.setColor(dark);
        g.fill(s);
        g.setColor(light);
        g.setStroke(new BasicStroke(4f));
        g.draw(s);
        g.setColor(new Color(0xfffdf6));
        AffineTransform t = g.getTransform();
        g.scale(0.82, 0.82);
        charge(g, domain, dark, light);
        g.setTransform(t);
        g.setTransform(old);
    }

    private static void leaf(Graphics2D g, double turn) {
        AffineTransform t = g.getTransform();
        g.rotate(turn);
        Path2D p = new Path2D.Double();
        p.moveTo(0, 0);
        p.quadTo(turn > 0 ? 13 : -13, -10, 0, -24);
        p.quadTo(turn > 0 ? -5 : 5, -10, 0, 0);
        g.fill(p);
        g.setTransform(t);
    }

    private static void charge(Graphics2D g, String domain, Color dark, Color light) {
        g.setStroke(new BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        switch (domain) {
            case "education" -> { // an open book under a rising sun
                g.setColor(light);
                g.fill(new Arc2D.Double(-20, -40, 40, 40, 0, 180, Arc2D.CHORD));
                for (int i = 0; i < 7; i++) {
                    double a = Math.PI * i / 6;
                    g.drawLine((int) (27 * Math.cos(a)), (int) (-20 - 27 * Math.sin(a)), (int) (37 * Math.cos(a)), (int) (-20 - 37 * Math.sin(a)));
                }
                g.setColor(new Color(0xfffdf6));
                for (int side = -1; side <= 1; side += 2) {
                    Path2D p = new Path2D.Double();
                    p.moveTo(0, -4);
                    p.quadTo(side * 24, -18, side * 46, -8);
                    p.lineTo(side * 46, 30);
                    p.quadTo(side * 24, 20, 0, 36);
                    p.closePath();
                    g.fill(p);
                }
                g.setColor(dark);
                g.setStroke(new BasicStroke(3f));
                g.drawLine(0, -3, 0, 35);
                for (int i = 0; i < 3; i++) {
                    g.drawLine(-38, 1 + i * 9, -9, 3 + i * 9);
                    g.drawLine(9, 3 + i * 9, 38, 1 + i * 9);
                }
            }
            case "healthcare" -> { // a heart with a pulse line
                Path2D p = new Path2D.Double();
                p.moveTo(0, 46);
                p.curveTo(-70, 0, -44, -52, 0, -22);
                p.curveTo(44, -52, 70, 0, 0, 46);
                g.fill(p);
                g.setColor(dark);
                g.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                Path2D l = new Path2D.Double();
                l.moveTo(-38, 2);
                l.lineTo(-16, 2);
                l.lineTo(-6, -18);
                l.lineTo(6, 22);
                l.lineTo(15, 2);
                l.lineTo(38, 2);
                g.draw(l);
            }
            case "finance" -> { // a column hall over a row of coins
                Path2D p = new Path2D.Double();
                p.moveTo(-48, -22);
                p.lineTo(0, -52);
                p.lineTo(48, -22);
                p.closePath();
                g.fill(p);
                for (int i = 0; i < 4; i++) {
                    g.fillRect(-40 + i * 23, -16, 11, 36);
                }
                g.fillRect(-48, 24, 96, 9);
                g.setColor(light);
                for (int i = 0; i < 3; i++) {
                    g.fill(new Ellipse2D.Double(-29 + i * 21, 40, 16, 16));
                }
            }
            case "government" -> { // a domed hall with a flag
                g.fill(new Arc2D.Double(-26, -34, 52, 56, 0, 180, Arc2D.CHORD));
                g.fillRect(-30, -4, 60, 7);
                for (int i = 0; i < 6; i++) {
                    g.fillRect(-46 + i * 17, 7, 8, 24);
                }
                g.fillRect(-52, 35, 104, 8);
                g.drawLine(0, -36, 0, -58);
                g.setColor(light);
                g.fillPolygon(new int[] { 2, 22, 2 }, new int[] { -60, -53, -46 }, 3);
            }
            default -> { // a star for any domain the consortium admits later
                Path2D p = new Path2D.Double();
                for (int i = 0; i < 10; i++) {
                    double a = -Math.PI / 2 + Math.PI * i / 5, r = i % 2 == 0 ? 48 : 20;
                    if (i == 0) {
                        p.moveTo(r * Math.cos(a), r * Math.sin(a));
                    } else {
                        p.lineTo(r * Math.cos(a), r * Math.sin(a));
                    }
                }
                p.closePath();
                g.fill(p);
            }
        }
    }

    // ------------------------------------------------------------------ seals and stamps

    /** Text along a circle, centred on the top (or on the bottom, readable from outside). */
    static void ringText(Graphics2D g, String text, Font font, double cx, double cy, double r, boolean top, double maxAngle) {
        Font f = usable(font, text);
        double total = width(g, text, f) / r;
        if (total > maxAngle) {
            f = f.deriveFont((float) (f.getSize2D() * maxAngle / total));
            total = maxAngle;
        }
        g.setFont(f);
        AffineTransform old = g.getTransform();
        double at = -total / 2;
        for (int i = 0; i < text.length();) {
            int n = Character.charCount(text.codePointAt(i));
            String ch = text.substring(i, i + n);
            double wide = width(g, ch, f) / r;
            double mid = at + wide / 2;
            g.translate(cx, cy);
            g.rotate(top ? mid : -mid);
            g.drawString(ch, (float) (-wide * r / 2), (float) (top ? -r : r + f.getSize2D() * 0.68));
            g.setTransform(old);
            at += wide;
            i += n;
        }
    }

    /** An embossed gold foil seal, with two ribbon tails. */
    static void goldSeal(Graphics2D g, double cx, double cy, double r, String domain, String ring, Color ribbon) {
        for (int side = -1; side <= 1; side += 2) {
            Path2D p = new Path2D.Double();
            p.moveTo(cx + side * r * 0.1, cy + r * 0.6);
            p.lineTo(cx + side * r * 0.62, cy + r * 0.5);
            p.lineTo(cx + side * r * 0.86, cy + r * 1.72);
            p.lineTo(cx + side * r * 0.56, cy + r * 1.54);
            p.lineTo(cx + side * r * 0.36, cy + r * 1.8);
            p.closePath();
            g.setPaint(new GradientPaint((float) cx, (float) cy, ribbon, (float) (cx + side * r), (float) (cy + r * 1.8), mix(ribbon, Color.BLACK, 0.35)));
            g.fill(p);
        }
        Path2D star = new Path2D.Double();
        int points = 48;
        for (int i = 0; i < points * 2; i++) {
            double a = Math.PI * i / points, q = i % 2 == 0 ? r : r * 0.93;
            if (i == 0) {
                star.moveTo(cx + q * Math.cos(a), cy + q * Math.sin(a));
            } else {
                star.lineTo(cx + q * Math.cos(a), cy + q * Math.sin(a));
            }
        }
        star.closePath();
        AffineTransform shade = AffineTransform.getTranslateInstance(3, 5);
        g.setColor(new Color(60, 40, 0, 60));
        g.fill(shade.createTransformedShape(star));
        Color bright = new Color(0xf7e3a1), gold = new Color(0xd2a63c), deep = new Color(0x8e6717);
        g.setPaint(new RadialGradientPaint((float) (cx - r * 0.35), (float) (cy - r * 0.4), (float) (r * 1.6), new float[] { 0f, 0.5f, 1f },
                new Color[] { bright, gold, deep }));
        g.fill(star);
        circle(g, cx, cy, r * 0.86, new Color(0x7d5a12), 1.6f);
        circle(g, cx, cy, r * 0.83, new Color(0xfbeeb8), 1.6f);
        circle(g, cx, cy, r * 0.60, new Color(0x7d5a12), 1.6f);
        g.setColor(new Color(0x5e430b));
        ringText(g, ring, Face.CAPS.at(r * 0.155, 0.06), cx, cy, r * 0.67, true, 4.3);
        ringText(g, "SAMPLE", Face.CAPS.at(r * 0.14, 0.12), cx, cy, r * 0.67, false, 1.4);
        emblem(g, domain, cx, cy, r * 0.5, new Color(0x9a7220), new Color(0xfbeeb8));
    }

    private static void circle(Graphics2D g, double cx, double cy, double r, Color c, float line) {
        g.setColor(c);
        g.setStroke(new BasicStroke(line));
        g.draw(new Ellipse2D.Double(cx - r, cy - r, 2 * r, 2 * r));
    }

    /** A round office stamp in ink. */
    static void roundStamp(Graphics2D g, double cx, double cy, double r, String ring, String line1, String line2, Color ink, double tilt) {
        AffineTransform old = g.getTransform();
        g.rotate(tilt, cx, cy);
        Color c = alpha(ink, 175);
        circle(g, cx, cy, r, c, 3.6f);
        circle(g, cx, cy, r * 0.93, c, 1.2f);
        circle(g, cx, cy, r * 0.64, c, 1.8f);
        ringText(g, ring, Face.SANS_BOLD.at(r * 0.19, 0.05), cx, cy, r * 0.71, true, 4.2);
        ringText(g, "\u2022 SAMPLE \u2022", Face.SANS_BOLD.at(r * 0.16, 0.08), cx, cy, r * 0.71, false, 1.5);
        middle(g, line1, Face.SANS_BOLD.at(r * 0.21, 0.02), cx, cy + (line2.isEmpty() ? r * 0.07 : -r * 0.03), r * 1.1);
        middle(g, line2, Face.SANS.at(r * 0.17), cx, cy + r * 0.23, r * 1.02);
        g.setTransform(old);
    }

    /** A boxed office stamp in ink, such as "NO DUES". */
    static void boxStamp(Graphics2D g, double cx, double cy, double w, String big, String small, Color ink, double tilt) {
        AffineTransform old = g.getTransform();
        g.rotate(tilt, cx, cy);
        double h = w * 0.42;
        g.setColor(alpha(ink, 175));
        g.setStroke(new BasicStroke(4f));
        g.draw(new RoundRectangle2D.Double(cx - w / 2, cy - h / 2, w, h, 16, 16));
        g.setStroke(new BasicStroke(1.4f));
        g.draw(new RoundRectangle2D.Double(cx - w / 2 + 7, cy - h / 2 + 7, w - 14, h - 14, 10, 10));
        middle(g, big, Face.SANS_BOLD.at(w * 0.17, 0.06), cx, cy + h * 0.1, w * 0.86);
        middle(g, small, Face.SANS.at(w * 0.07, 0.03), cx, cy + h * 0.34, w * 0.84);
        g.setTransform(old);
    }

    private static void middle(Graphics2D g, String text, Font f, double cx, double baseline, double max) {
        Font u = usable(f, text);
        double w = width(g, text, u);
        if (w > max) {
            u = u.deriveFont((float) (u.getSize2D() * max / w));
            w = max;
        }
        g.setFont(u);
        g.drawString(text, (float) (cx - w / 2), (float) baseline);
    }

    /** Invented signatories: the same office of the same organisation always signs with the same hand. */
    private static final String[] SIGNATORIES = { "K. Srinivas", "M. Lakshmi", "P. Raghavan", "S. Anitha", "V. Mohan", "R. Kavitha",
            "T. Bhaskar", "N. Sudha", "G. Prakash", "B. Madhavi" };

    static void signature(Graphics2D g, String who, double cx, double baseline, double maxWidth) {
        int n = who.hashCode() * 0x9E3779B1 >>> 8;
        String name = SIGNATORIES[n % SIGNATORIES.length];
        Face face = new Face[] { Face.SIGN_1, Face.SIGN_2, Face.SIGN_3 }[n / SIGNATORIES.length % 3];
        Font f = face.at(face == Face.SIGN_1 ? 96 : 78);
        double w = width(g, name, f);
        if (w > maxWidth) {
            f = f.deriveFont((float) (f.getSize2D() * maxWidth / w));
            w = maxWidth;
        }
        AffineTransform old = g.getTransform();
        g.rotate(-0.06, cx, baseline);
        g.setColor(new Color(0x1c2f7a));
        g.setFont(f);
        g.drawString(name, (float) (cx - w / 2), (float) baseline);
        Path2D swash = new Path2D.Double();
        swash.moveTo(cx - w * 0.42, baseline + 13);
        swash.curveTo(cx - w * 0.1, baseline + 1, cx + w * 0.2, baseline + 14, cx + w * 0.55, baseline - 3);
        g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(swash);
        g.setTransform(old);
    }

    /** An outline of a person, where a real card has a photo. */
    static void portrait(Graphics2D g, double x, double y, double w, double h, Color tint) {
        Shape clip = g.getClip();
        Rectangle2D frame = new Rectangle2D.Double(x, y, w, h);
        g.setPaint(new GradientPaint((float) x, (float) y, mix(tint, Color.WHITE, 0.86), (float) x, (float) (y + h), mix(tint, Color.WHITE, 0.7)));
        g.fill(frame);
        g.clip(frame);
        g.setColor(mix(tint, Color.WHITE, 0.38));
        g.fill(new Ellipse2D.Double(x + w * 0.29, y + h * 0.16, w * 0.42, h * 0.42));
        g.fill(new RoundRectangle2D.Double(x + w * 0.1, y + h * 0.66, w * 0.8, h * 0.7, w * 0.6, h * 0.5));
        g.fill(new Rectangle2D.Double(x + w * 0.41, y + h * 0.5, w * 0.18, h * 0.2));
        g.setClip(clip);
        Stroke s = g.getStroke();
        g.setColor(tint);
        g.setStroke(new BasicStroke(2f));
        g.draw(frame);
        g.setStroke(s);
    }

    /** A drop of blood with the group's place in the middle. */
    static void drop(Graphics2D g, double cx, double cy, double r) {
        Path2D p = new Path2D.Double();
        p.moveTo(cx, cy - r * 1.55);
        p.curveTo(cx + r * 0.35, cy - r * 0.9, cx + r, cy - r * 0.35, cx + r, cy + r * 0.15);
        p.curveTo(cx + r, cy + r * 0.75, cx + r * 0.55, cy + r * 1.1, cx, cy + r * 1.1);
        p.curveTo(cx - r * 0.55, cy + r * 1.1, cx - r, cy + r * 0.75, cx - r, cy + r * 0.15);
        p.curveTo(cx - r, cy - r * 0.35, cx - r * 0.35, cy - r * 0.9, cx, cy - r * 1.55);
        g.setColor(new Color(0xb3202c));
        g.fill(p);
        g.setColor(new Color(0x7c0f1a));
        g.setStroke(new BasicStroke(3f));
        g.draw(p);
    }

    /** The emblem printed very faintly in the middle of the page. */
    static void watermark(Graphics2D g, String domain, double cx, double cy, double r, Color c) {
        Composite old = g.getComposite();
        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.042f));
        emblem(g, domain, cx, cy, r, c, mix(c, Color.WHITE, 0.25));
        g.setComposite(old);
    }
}
