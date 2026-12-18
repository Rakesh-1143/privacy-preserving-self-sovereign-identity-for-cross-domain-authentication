package PPSSI.ledger;

/**
 * A blockchain account that sends transactions. For the in-memory ledger only the
 * address matters; for Ethereum the private key signs the transaction.
 */
public record Account(String name, String address, String privateKeyHex) {

    public static Account simulated(String name) {
        // deterministic pseudo-address for the simulation
        byte[] h = PPSSI.crypto.Codec.sha256(PPSSI.crypto.Codec.utf8("ppssi-sim-account|" + name));
        return new Account(name, "0x" + PPSSI.crypto.Codec.hex(java.util.Arrays.copyOf(h, 20)), null);
    }
}
