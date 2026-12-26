package PPSSI.roles;

import PPSSI.ledger.Account;
import PPSSI.ledger.Ledger;

/** The governance body that deploys the registries and admits domains. */
public class Consortium {

    private final Account account;
    private final Ledger ledger;

    public Consortium(Account account, Ledger ledger) {
        this.account = account;
        this.ledger = ledger;
    }

    public void admitDomain(DomainAuthority authority) {
        // [Algorithm P1.1] Domain Setup: the consortium admits the domain on the TrustRegistry
        ledger.registerDomain(account, authority.domainId(), authority.account().address());
    }

    public void suspendDomain(String domainId) {
        ledger.setDomainActive(account, domainId, false);
    }

    public Account account() {
        return account;
    }
}
