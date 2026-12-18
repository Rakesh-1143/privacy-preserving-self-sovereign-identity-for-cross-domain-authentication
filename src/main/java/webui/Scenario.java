package webui;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

/** Common shape of the two demo scenarios shown side by side on the page. */
public abstract class Scenario {

    /** The same made-up student record is used on both sides. */
    public static LinkedHashMap<String, String> degreeClaims() {
        LinkedHashMap<String, String> claims = new LinkedHashMap<>();
        claims.put("name", "Asha Reddy");
        claims.put("rollNumber", "21001A0501");
        claims.put("degree", "B.Tech CSE");
        claims.put("cgpa", "8.9");
        claims.put("graduationYear", "2027");
        return claims;
    }

    public static final int STEPS = 12;

    /** Next step that may run (1-based); steps run strictly in order. */
    protected int next = 1;

    public synchronized StepResult run(int step, List<String> disclose) throws Exception {
        if (step < 1 || step > STEPS) {
            throw new IllegalArgumentException("no step " + step);
        }
        if (step > next) {
            throw new IllegalStateException("Run step " + next + " first.");
        }
        if (step < next) {
            throw new IllegalStateException("Step " + step + " already ran. Press Reset to start again.");
        }
        StepResult r = doStep(step, disclose);
        next++;
        return r;
    }

    public synchronized void reset() {
        next = 1;
        clear();
    }

    public synchronized int nextStep() {
        return next;
    }

    protected abstract StepResult doStep(int step, List<String> disclose) throws Exception;

    protected abstract void clear();

    /** The attributes the bank asks for, in credential order; defaults to degree + graduation year. */
    protected static List<String> wanted(List<String> disclose) {
        List<String> out = new ArrayList<>();
        for (String k : degreeClaims().keySet()) {
            if (disclose != null && disclose.contains(k)) {
                out.add(k);
            }
        }
        if (out.isEmpty()) {
            out.add("degree");
            out.add("graduationYear");
        }
        return out;
    }

    protected static List<String> hiddenOf(List<String> shown) {
        List<String> out = new ArrayList<>();
        for (String k : degreeClaims().keySet()) {
            if (!shown.contains(k)) {
                out.add(k);
            }
        }
        return out;
    }

    protected static String shortHex(byte[] b) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(8, b.length); i++) {
            sb.append(String.format("%02x", b[i]));
        }
        return sb + "...";
    }
}
