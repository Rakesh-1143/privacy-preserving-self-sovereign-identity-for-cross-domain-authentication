package DisIMS;

import it.unisa.dia.gas.jpbc.Element;
import it.unisa.dia.gas.jpbc.Pairing;

public class UKey {

    private Element g;
    private Pairing pairing;

    private Element beta; // private key
    private Element pk_U; // public key

    public UKey(Pairing pairing, Element g) {
        this.pairing = pairing;
        this.g = g;
    }

    // PPSSI-CDA: build a user key from an existing secret beta (e.g. derived per credential
    // from the holder's master secret), so pk_U = g^beta for the issuing domain's generator g.
    public UKey(Pairing pairing, Element g, Element beta) {
        this.pairing = pairing;
        this.g = g;
        this.beta = beta.getImmutable();
        this.pk_U = g.powZn(this.beta).getImmutable();
    }

    // PPSSI-CDA: the issuer only learns the holder's public key, never beta.
    public static UKey publicOnly(Pairing pairing, Element g, Element pk_U) {
        UKey k = new UKey(pairing, g);
        k.pk_U = pk_U.getImmutable();
        return k;
    }

    public void genKeys() {
        // [Algorithm D3.1] UKeyGen: the user selects a random secret key beta
        beta = pairing.getZr().newRandomElement().getImmutable();
        // [Algorithm D3.2] UKeyGen: the matching public key, which does not reveal beta, pk_U = g^beta
        pk_U = g.powZn(beta).getImmutable();
    }

    public Element getBeta() {
        return beta;
    }

    public Element getPk_U() {
        return pk_U;
    }

}