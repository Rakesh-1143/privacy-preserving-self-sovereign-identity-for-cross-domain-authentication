package webui;

import java.util.List;
import java.util.Map;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * What one step of the web demo returns to the page. Everything in it comes from
 * running the real DisIMS / PPSSI-CDA code; the page only displays it.
 *
 * <p>{@code verdict} is what the code answered (TRUE, FALSE, ACCEPTED, REJECTED, DONE).
 * {@code assessment} says how the reviewer should read it:
 * {@code ok} (the system behaved safely), {@code weak} (a security weakness),
 * {@code limit} (a missing feature), {@code info} (setup, nothing to judge).
 */
public class StepResult {

    private final JSONObject o = new JSONObject();
    private final JSONArray lines = new JSONArray();
    private final JSONArray checks = new JSONArray();
    private final JSONArray timings = new JSONArray();

    public StepResult(int step, String verdict, String assessment, String summary) {
        o.put("ok", true).put("step", step).put("verdict", verdict).put("assessment", assessment)
                .put("summary", summary);
        o.put("lines", lines).put("checks", checks).put("timings", timings);
    }

    public StepResult line(String s) {
        lines.put(s);
        return this;
    }

    public StepResult check(String name, boolean ok, String detail) {
        checks.put(new JSONObject().put("name", name).put("ok", ok).put("detail", detail));
        return this;
    }

    /** A verifier check, with the line of Verifier.java that decided it. */
    public StepResult check(String name, boolean ok, String detail, int line) {
        checks.put(new JSONObject().put("name", name).put("ok", ok).put("detail", detail).put("line", line));
        return this;
    }

    /** One timed operation, e.g. "DisIMS Check" took 12.3 ms. */
    public StepResult time(String what, long nanos) {
        timings.put(new JSONObject().put("what", what).put("ms", Math.round(nanos / 1e5) / 10.0));
        return this;
    }

    public StepResult sees(Map<String, String> seen, List<String> hidden) {
        JSONObject s = new JSONObject();
        seen.forEach(s::put);
        o.put("sees", s).put("hidden", new JSONArray(hidden));
        return this;
    }

    public StepResult json(String label, String text) {
        o.put("jsonLabel", label).put("json", text);
        return this;
    }

    public String verdict() {
        return o.getString("verdict");
    }

    public String assessment() {
        return o.getString("assessment");
    }

    public JSONObject toJSON() {
        long total = 0;
        for (int i = 0; i < timings.length(); i++) {
            total += Math.round(timings.getJSONObject(i).getDouble("ms") * 10);
        }
        o.put("totalMs", total / 10.0);
        return o;
    }
}
