package PPSSI.crypto;

import org.json.JSONObject;

import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

/**
 * DisIMS public parameters params = (e, q, g, w, v, h, u) of one domain.
 * In DisIMS they live inside one system; in PPSSI-CDA each domain authority
 * publishes them in its DID document, so organisations of any other domain can
 * resolve them and run the DisIMS Check on credentials from that domain.
 */
public final class DomainParameters {

    private final Element g, w, v, h, u;

    public DomainParameters(Element g, Element w, Element v, Element h, Element u) {
        this.g = g.getImmutable();
        this.w = w.getImmutable();
        this.v = v.getImmutable();
        this.h = h.getImmutable();
        this.u = u.getImmutable();
    }

    /** DisIMS Setup(1^lambda) for one domain. */
    public static DomainParameters setup() {
        // [Algorithm P1.3] Domain Setup: random generators g, w, v, h, u of this domain
        Pairing p = Curve.pairing();
        return new DomainParameters(p.getG1().newRandomElement(), p.getG1().newRandomElement(),
                p.getG1().newRandomElement(), p.getG1().newRandomElement(), p.getG1().newRandomElement());
    }

    public JSONObject toJSON() {
        return new JSONObject()
                .put("curve", Curve.CURVE_ID)
                .put("g", Codec.b64(g)).put("w", Codec.b64(w)).put("v", Codec.b64(v))
                .put("h", Codec.b64(h)).put("u", Codec.b64(u));
    }

    public static DomainParameters fromJSON(JSONObject o) {
        if (!Curve.CURVE_ID.equals(o.getString("curve"))) {
            throw new IllegalArgumentException("Unsupported curve " + o.getString("curve"));
        }
        return new DomainParameters(Codec.g1(o.getString("g")), Codec.g1(o.getString("w")),
                Codec.g1(o.getString("v")), Codec.g1(o.getString("h")), Codec.g1(o.getString("u")));
    }

    public Pairing pairing() {
        return Curve.pairing();
    }

    public Element g() { return g; }
    public Element w() { return w; }
    public Element v() { return v; }
    public Element h() { return h; }
    public Element u() { return u; }
}
