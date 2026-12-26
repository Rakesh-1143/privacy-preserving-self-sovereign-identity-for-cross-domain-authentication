package PPSSI.roles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Outcome of a cross-domain verification, step by step, for logging and the demo. */
public class VerificationResult {

    /** @param line line of {@link Verifier} that decided this step, so the web page can show that code */
    public record Step(String name, boolean ok, String detail, int line) {
    }

    private static int callerLine() {
        return StackWalker.getInstance().walk(s -> s.filter(f -> f.getClassName().equals(Verifier.class.getName()))
                .findFirst().map(StackWalker.StackFrame::getLineNumber).orElse(0));
    }

    private final List<Step> steps = new ArrayList<>();
    private final Map<String, String> disclosed = new LinkedHashMap<>();
    private String issuer;
    private String credentialType;
    private String pseudonym;

    void pass(String name, String detail) {
        steps.add(new Step(name, true, detail, callerLine()));
    }

    VerificationResult fail(String name, String detail) {
        steps.add(new Step(name, false, detail, callerLine()));
        return this;
    }

    void setDisclosed(Map<String, String> d) {
        disclosed.putAll(d);
    }

    void setIssuer(String issuer, String type, String pseudonym) {
        this.issuer = issuer;
        this.credentialType = type;
        this.pseudonym = pseudonym;
    }

    public boolean accepted() {
        return !steps.isEmpty() && steps.stream().allMatch(Step::ok);
    }

    /** The first failed step, or null. */
    public Step failure() {
        return steps.stream().filter(s -> !s.ok()).findFirst().orElse(null);
    }

    public List<Step> steps() {
        return Collections.unmodifiableList(steps);
    }

    public Map<String, String> disclosed() {
        return Collections.unmodifiableMap(disclosed);
    }

    public String issuer() {
        return issuer;
    }

    public String credentialType() {
        return credentialType;
    }

    public String pseudonym() {
        return pseudonym;
    }

    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder(accepted() ? "ACCEPTED" : "REJECTED");
        for (Step s : steps) {
            sb.append("\n    ").append(s.ok() ? "[ok]   " : "[FAIL] ").append(s.name()).append(": ").append(s.detail());
        }
        return sb.toString();
    }
}
