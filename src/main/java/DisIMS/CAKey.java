package DisIMS;

import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

public class CAKey {

    private Element g;
    private Pairing pairing;

    private Element alpha; // private key
    private Element Z; // public key

    public CAKey(Pairing pairing, Element g) {
        this.pairing = pairing;
        this.g = g;
    }

    // PPSSI-CDA: the key of an issuer that was saved before a restart.
    public CAKey(Pairing pairing, Element g, Element alpha) {
        this(pairing, g);
        this.alpha = alpha.getImmutable();
        this.Z = pairing.pairing(g, g).powZn(this.alpha).getImmutable();
    }

    public Element getAlpha() {
        return alpha;
    }

    public Element getZ() {
        return Z;
    }

    public void genKeys() {
        // [Algorithm D2.1] CKeyGen: the issuer selects a random secret key alpha
        alpha = pairing.getZr().newRandomElement().getImmutable();
        // [Algorithm D2.2] CKeyGen: the issuer's public key, which anyone can use to check its certificates, Z = e(g, g)^alpha
        Z = pairing.pairing(g, g).powZn(alpha).getImmutable();
    }

}