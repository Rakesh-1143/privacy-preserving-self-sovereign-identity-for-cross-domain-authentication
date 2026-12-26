package webui;

import java.awt.Color;
import java.awt.Graphics2D;
import java.nio.charset.StandardCharsets;

/**
 * A small QR code writer for the certificate pictures: byte mode, version 5 (37 x 37), error
 * correction level L. It holds up to {@link #MAX_BYTES} bytes, enough for a credential ID and its issuer.
 */
final class QrCode {

    static final int SIZE = 37;
    static final int MAX_BYTES = 106;
    private static final int DATA = 108, ECC = 26;
    /** Format bits for level L with mask 0 (ISO/IEC 18004, table C.1). */
    private static final int FORMAT = 0b111011111000100;

    private final boolean[][] dark = new boolean[SIZE][SIZE];
    private final boolean[][] fixed = new boolean[SIZE][SIZE];

    private QrCode() {
    }

    static boolean[][] encode(String text) {
        byte[] in = text.getBytes(StandardCharsets.UTF_8);
        if (in.length > MAX_BYTES) {
            throw new IllegalArgumentException("text too long for the QR code");
        }
        QrCode q = new QrCode();
        q.patterns();
        q.place(codewords(in));
        return q.dark;
    }

    /** Draws the code with its quiet zone. {@code module} is the size of one square in pixels. */
    static void draw(Graphics2D g, String text, int x, int y, int module, Color ink) {
        boolean[][] m = encode(text);
        g.setColor(Color.WHITE);
        g.fillRect(x, y, (SIZE + 6) * module, (SIZE + 6) * module);
        g.setColor(ink);
        for (int r = 0; r < SIZE; r++) {
            for (int c = 0; c < SIZE; c++) {
                if (m[r][c]) {
                    g.fillRect(x + (c + 3) * module, y + (r + 3) * module, module, module);
                }
            }
        }
    }

    private static byte[] codewords(byte[] in) {
        byte[] out = new byte[DATA + ECC];
        // 4 bits mode (0100 = bytes), 8 bits length, the bytes, 4 bits end mark
        out[0] = (byte) (0x40 | in.length >> 4);
        out[1] = (byte) (in.length << 4);
        for (int i = 0; i < in.length; i++) {
            out[i + 1] |= (byte) ((in[i] & 0xff) >> 4);
            out[i + 2] = (byte) (in[i] << 4);
        }
        for (int i = in.length + 2, pad = 0; i < DATA; i++, pad++) {
            out[i] = (byte) (pad % 2 == 0 ? 0xec : 0x11);
        }
        // Reed-Solomon error correction
        int[] gen = new int[ECC];
        gen[ECC - 1] = 1;
        int root = 1;
        for (int i = 0; i < ECC; i++) {
            for (int j = 0; j < ECC; j++) {
                gen[j] = mul(gen[j], root) ^ (j + 1 < ECC ? gen[j + 1] : 0);
            }
            root = mul(root, 2);
        }
        int[] rem = new int[ECC];
        for (int i = 0; i < DATA; i++) {
            int f = (out[i] & 0xff) ^ rem[0];
            System.arraycopy(rem, 1, rem, 0, ECC - 1);
            rem[ECC - 1] = 0;
            for (int j = 0; j < ECC; j++) {
                rem[j] ^= mul(gen[j], f);
            }
        }
        for (int i = 0; i < ECC; i++) {
            out[DATA + i] = (byte) rem[i];
        }
        return out;
    }

    /** Multiplication in GF(256) with the QR polynomial 0x11d. */
    private static int mul(int a, int b) {
        int z = 0;
        for (int i = 7; i >= 0; i--) {
            z = z << 1 ^ (z >>> 7) * 0x11d;
            z ^= (b >>> i & 1) * a;
        }
        return z;
    }

    private void set(int r, int c, boolean on) {
        if (r >= 0 && r < SIZE && c >= 0 && c < SIZE) {
            dark[r][c] = on;
            fixed[r][c] = true;
        }
    }

    private void patterns() {
        for (int i = 0; i < SIZE; i++) {
            set(6, i, i % 2 == 0);
            set(i, 6, i % 2 == 0);
        }
        for (int[] p : new int[][] { { 3, 3 }, { 3, SIZE - 4 }, { SIZE - 4, 3 } }) {
            for (int r = -4; r <= 4; r++) {
                for (int c = -4; c <= 4; c++) {
                    int d = Math.max(Math.abs(r), Math.abs(c));
                    set(p[0] + r, p[1] + c, d != 2 && d != 4);
                }
            }
        }
        for (int r = -2; r <= 2; r++) {
            for (int c = -2; c <= 2; c++) {
                set(30 + r, 30 + c, Math.max(Math.abs(r), Math.abs(c)) != 1);
            }
        }
        // the 15 format bits, twice; bit 0 is the lowest
        for (int i = 0; i < 15; i++) {
            boolean on = (FORMAT >> i & 1) == 1;
            if (i < 6) {
                set(i, 8, on);
            } else if (i < 8) {
                set(i + 1, 8, on);
            } else if (i == 8) {
                set(8, 7, on);
            } else {
                set(8, 14 - i, on);
            }
            if (i < 8) {
                set(8, SIZE - 1 - i, on);
            } else {
                set(SIZE - 15 + i, 8, on);
            }
        }
        set(SIZE - 8, 8, true);
    }

    private void place(byte[] words) {
        int bit = 0;
        for (int right = SIZE - 1; right >= 1; right -= 2) {
            if (right == 6) {
                right = 5;
            }
            for (int v = 0; v < SIZE; v++) {
                for (int j = 0; j < 2; j++) {
                    int c = right - j;
                    boolean up = (right + 1 & 2) == 0;
                    int r = up ? SIZE - 1 - v : v;
                    if (!fixed[r][c]) {
                        boolean on = bit < words.length * 8 && (words[bit >> 3] >> 7 - (bit & 7) & 1) == 1;
                        dark[r][c] = on ^ (r + c) % 2 == 0; // mask 0
                        bit++;
                    }
                }
            }
        }
    }
}
