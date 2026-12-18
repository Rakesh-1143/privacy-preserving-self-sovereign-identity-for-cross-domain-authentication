package PPSSI.did;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A did:ppssi identifier (W3C DID Core syntax).
 * <pre>
 *   did:ppssi:education            a domain (its authority publishes the domain parameters)
 *   did:ppssi:education:jntua      an organisation inside that domain
 * </pre>
 */
public final class DID {

    public static final String METHOD_PREFIX = "did:ppssi:";
    private static final Pattern P = Pattern.compile("^did:ppssi:([a-z0-9][a-z0-9.-]*)(?::([A-Za-z0-9._-]+))?$");

    private final String domain;
    private final String entity; // null for a domain DID

    private DID(String domain, String entity) {
        this.domain = domain;
        this.entity = entity;
    }

    public static DID parse(String did) {
        Matcher m = P.matcher(did == null ? "" : did);
        if (!m.matches()) {
            throw new IllegalArgumentException("Not a did:ppssi identifier: " + did);
        }
        return new DID(m.group(1), m.group(2));
    }

    public static String domainDid(String domain) {
        return parse(METHOD_PREFIX + domain).toString();
    }

    public static String entityDid(String domain, String entity) {
        return parse(METHOD_PREFIX + domain + ":" + entity).toString();
    }

    public String domain() {
        return domain;
    }

    public String entity() {
        return entity;
    }

    public boolean isDomain() {
        return entity == null;
    }

    @Override
    public String toString() {
        return METHOD_PREFIX + domain + (entity == null ? "" : ":" + entity);
    }
}
