package PPSSI.crypto;

import it.unisa.dia.gas.jpbc.Pairing;
import it.unisa.dia.gas.plaf.jpbc.pairing.PairingFactory;

/**
 * The single pairing curve every PPSSI-CDA domain agrees on (part of the
 * "common format"): the JPBC type A curve already used by DisIMS.
 * One shared Pairing instance is used so that elements decoded from any
 * domain's DID document can be combined with each other.
 */
public final class Curve {

    public static final String CURVE_ID = "jpbc-type-a";
    public static final String CURVE_FILE = "params/curves/a.properties";

    private static Pairing pairing;

    private Curve() {
    }

    public static synchronized Pairing pairing() {
        if (pairing == null) {
            // [Technology] JPBC pairing library: bilinear pairing on a type A elliptic curve
            // [Algorithm P1.2] Domain Setup: one pairing group shared by every domain
            pairing = PairingFactory.getPairing(PairingFactory.getPairingParameters(CURVE_FILE));
        }
        return pairing;
    }
}
