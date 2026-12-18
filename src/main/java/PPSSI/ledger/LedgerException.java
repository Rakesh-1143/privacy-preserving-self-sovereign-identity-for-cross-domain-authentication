package PPSSI.ledger;

/** A rejected transaction (the smart contract reverted). */
public class LedgerException extends RuntimeException {
    public LedgerException(String message) {
        super(message);
    }
}
