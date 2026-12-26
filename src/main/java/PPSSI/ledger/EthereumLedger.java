package PPSSI.ledger;

import java.io.FileInputStream;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Properties;

import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.FunctionReturnDecoder;
import org.web3j.abi.TypeReference;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Bool;
import org.web3j.abi.datatypes.DynamicBytes;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.Utf8String;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.abi.datatypes.generated.Uint64;
import org.web3j.abi.datatypes.generated.Uint8;
import org.web3j.crypto.Credentials;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.methods.request.Transaction;
import org.web3j.protocol.core.methods.response.EthCall;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.core.methods.response.TransactionReceipt;
import org.web3j.protocol.http.HttpService;
import org.web3j.tx.RawTransactionManager;

/**
 * {@link Ledger} backed by the real Solidity contracts (contracts/contracts/*.sol) on an
 * Ethereum node: a local Hardhat node, or Sepolia like the original DisIMS experiment.
 * Contract addresses and account keys are read from the properties file written by
 * contracts/scripts/deploy.js.
 */
public class EthereumLedger implements Ledger {

    private final Web3j web3j;
    private final long chainId;
    private final String didRegistry, trustRegistry, revocationRegistry;
    private final Properties props;
    private final java.util.Map<String, String> keys = new java.util.HashMap<>(); // address -> private key

    public EthereumLedger(String rpcUrl, String didRegistry, String trustRegistry, String revocationRegistry,
            Properties props) throws Exception {
        this.web3j = Web3j.build(new HttpService(rpcUrl));
        this.chainId = web3j.ethChainId().send().getChainId().longValue();
        this.didRegistry = didRegistry;
        this.trustRegistry = trustRegistry;
        this.revocationRegistry = revocationRegistry;
        this.props = props;
    }

    public static EthereumLedger fromProperties(String file) throws Exception {
        Properties p = new Properties();
        try (FileInputStream in = new FileInputStream(file)) {
            p.load(in);
        }
        return new EthereumLedger(p.getProperty("rpc.url"), p.getProperty("contract.didRegistry"),
                p.getProperty("contract.trustRegistry"), p.getProperty("contract.revocationRegistry"), p);
    }

    /** Account number i from the properties file (account.i.privateKey). */
    public Account account(int i, String name) {
        String key = props.getProperty("account." + i + ".privateKey");
        if (key == null) {
            throw new IllegalArgumentException("no account." + i + ".privateKey in properties: every organisation and wallet needs its own funded account (deploy.js writes 60 on a local Hardhat chain)");
        }
        return new Account(name, Credentials.create(key).getAddress(), key);
    }

    /** The account with this address, for an organisation or wallet that was saved before a restart. */
    public Account account(String address, String name) {
        if (keys.isEmpty()) {
            for (int i = 0; props.containsKey("account." + i + ".privateKey"); i++) {
                Account a = account(i, "");
                keys.put(a.address().toLowerCase(), a.privateKeyHex());
            }
        }
        String key = keys.get(address.toLowerCase());
        if (key == null) {
            throw new IllegalStateException("no private key for " + address + " in the properties file");
        }
        return new Account(name, address, key);
    }

    public String describe() {
        return "chain " + chainId + ": DIDRegistry " + didRegistry + ", TrustRegistry " + trustRegistry
                + ", RevocationRegistry " + revocationRegistry;
    }

    // ---------------------------------------------------------------- plumbing

    @SuppressWarnings("rawtypes")
    private void send(Account from, String contract, String fn, Type... inputs) {
        if (from.privateKeyHex() == null) {
            throw new IllegalArgumentException("account " + from.name() + " has no private key");
        }
        // [Technology] Ethereum (web3j): sends a signed transaction to the smart contract
        Function f = new Function(fn, Arrays.asList(inputs), Collections.emptyList());
        String data = FunctionEncoder.encode(f);
        try {
            // simulate first so a revert comes back with the contract's message
            EthCall sim = web3j.ethCall(Transaction.createEthCallTransaction(from.address(), contract, data),
                    DefaultBlockParameterName.LATEST).send();
            if (sim.isReverted() || sim.hasError()) {
                throw new LedgerException(revertMessage(sim));
            }
            BigInteger gas = web3j.ethEstimateGas(Transaction.createEthCallTransaction(from.address(), contract, data))
                    .send().getAmountUsed();
            BigInteger gasPrice = web3j.ethGasPrice().send().getGasPrice();
            RawTransactionManager tm = new RawTransactionManager(web3j, Credentials.create(from.privateKeyHex()),
                    chainId);
            EthSendTransaction tx = tm.sendTransaction(gasPrice, gas.multiply(BigInteger.valueOf(12)).divide(BigInteger.TEN),
                    contract, data, BigInteger.ZERO);
            if (tx.hasError()) {
                throw new LedgerException(tx.getError().getMessage());
            }
            TransactionReceipt receipt = null;
            for (int i = 0; i < 600 && receipt == null; i++) {
                receipt = web3j.ethGetTransactionReceipt(tx.getTransactionHash()).send().getTransactionReceipt()
                        .orElse(null);
                if (receipt == null) {
                    Thread.sleep(250);
                }
            }
            if (receipt == null) {
                throw new LedgerException("transaction not mined: " + tx.getTransactionHash());
            }
            if (!receipt.isStatusOK()) {
                throw new LedgerException("transaction reverted: " + tx.getTransactionHash());
            }
        } catch (LedgerException e) {
            throw e;
        } catch (Exception e) {
            throw new LedgerException("ethereum error: " + e.getMessage());
        }
    }

    private static String revertMessage(EthCall c) {
        String r = c.getRevertReason();
        if (r == null && c.hasError()) {
            r = c.getError().getMessage();
        }
        if (r == null) {
            return "reverted";
        }
        int i = r.indexOf("reverted with reason string '");
        if (i >= 0) {
            r = r.substring(i + 29);
            if (r.endsWith("'")) {
                r = r.substring(0, r.length() - 1);
            }
        }
        return r;
    }

    @SuppressWarnings("rawtypes")
    private List<Type> call(String contract, String fn, List<Type> inputs, List<TypeReference<?>> outputs) {
        Function f = new Function(fn, inputs, outputs);
        try {
            EthCall c = web3j.ethCall(Transaction.createEthCallTransaction(null, contract, FunctionEncoder.encode(f)),
                    DefaultBlockParameterName.LATEST).send();
            if (c.isReverted() || c.hasError()) {
                throw new LedgerException(revertMessage(c));
            }
            return FunctionReturnDecoder.decode(c.getValue(), f.getOutputParameters());
        } catch (LedgerException e) {
            throw e;
        } catch (Exception e) {
            throw new LedgerException("ethereum error: " + e.getMessage());
        }
    }

    private static Utf8String s(String v) {
        return new Utf8String(v);
    }

    // ---------------------------------------------------------------- DIDRegistry

    @Override
    public void registerDID(Account from, String did, String document) {
        send(from, didRegistry, "register", s(did), s(document));
    }

    @Override
    public void updateDID(Account from, String did, String document) {
        send(from, didRegistry, "update", s(did), s(document));
    }

    @Override
    public void deactivateDID(Account from, String did) {
        send(from, didRegistry, "deactivate", s(did));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public DIDRecord resolveDID(String did) {
        List<Type> out = call(didRegistry, "resolve", List.of(s(did)), List.of(new TypeReference<Utf8String>() {
        }, new TypeReference<Address>() {
        }, new TypeReference<Bool>() {
        }, new TypeReference<Uint64>() {
        }));
        String controller = ((Address) out.get(1)).getValue();
        if (new BigInteger(controller.substring(2), 16).signum() == 0) {
            return null;
        }
        return new DIDRecord(((Utf8String) out.get(0)).getValue(), controller, ((Bool) out.get(2)).getValue());
    }

    // ---------------------------------------------------------------- TrustRegistry

    @Override
    public void registerDomain(Account governance, String domainId, String authorityAddress) {
        send(governance, trustRegistry, "registerDomain", s(domainId), new Address(authorityAddress));
    }

    @Override
    public void setDomainActive(Account governance, String domainId, boolean active) {
        send(governance, trustRegistry, "setDomainActive", s(domainId), new Bool(active));
    }

    @Override
    public void accreditIssuer(Account authority, String domainId, String issuerDid, String credentialType, boolean ok) {
        send(authority, trustRegistry, "accreditIssuer", s(domainId), s(issuerDid), s(credentialType), new Bool(ok));
    }

    @Override
    public void setCrossDomainTrust(Account authority, String verifierDomain, String issuerDomain,
            String credentialType, boolean trusted) {
        send(authority, trustRegistry, "setCrossDomainTrust", s(verifierDomain), s(issuerDomain), s(credentialType),
                new Bool(trusted));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public DomainInfo domainAuthority(String domainId) {
        List<Type> out = call(trustRegistry, "domainAuthority", List.of(s(domainId)),
                List.of(new TypeReference<Address>() {
                }, new TypeReference<Bool>() {
                }));
        return new DomainInfo(((Address) out.get(0)).getValue(), ((Bool) out.get(1)).getValue());
    }

    @Override
    @SuppressWarnings("rawtypes")
    public boolean isAccredited(String issuerDid, String credentialType) {
        List<Type> out = call(trustRegistry, "isAccredited", List.of(s(issuerDid), s(credentialType)),
                List.of(new TypeReference<Bool>() {
                }));
        return ((Bool) out.get(0)).getValue();
    }

    @Override
    @SuppressWarnings("rawtypes")
    public boolean isTrusted(String verifierDomain, String issuerDomain, String credentialType) {
        List<Type> out = call(trustRegistry, "isTrusted", List.of(s(verifierDomain), s(issuerDomain), s(credentialType)),
                List.of(new TypeReference<Bool>() {
                }));
        return ((Bool) out.get(0)).getValue();
    }

    // ---------------------------------------------------------------- RevocationRegistry

    @Override
    public void revokeByIssuer(Account issuer, String issuerDid, byte[] key, int reason) {
        send(issuer, revocationRegistry, "revokeByIssuer", s(issuerDid), new DynamicBytes(key), new Uint8(reason));
    }

    @Override
    public void reportLost(Account sender, String issuerDid, byte[] key, byte[] proof) {
        send(sender, revocationRegistry, "reportLost", s(issuerDid), new DynamicBytes(key), new DynamicBytes(proof));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List<RevocationEntry> revocations(String issuerDid) {
        List<Type> cnt = call(revocationRegistry, "revokedCount", List.of(s(issuerDid)),
                List.of(new TypeReference<Uint256>() {
                }));
        int n = ((Uint256) cnt.get(0)).getValue().intValue();
        List<RevocationEntry> list = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            List<Type> out = call(revocationRegistry, "revokedAt", List.of(s(issuerDid), new Uint256(i)),
                    List.of(new TypeReference<DynamicBytes>() {
                    }, new TypeReference<DynamicBytes>() {
                    }, new TypeReference<Uint8>() {
                    }, new TypeReference<Address>() {
                    }, new TypeReference<Uint64>() {
                    }));
            list.add(new RevocationEntry(((DynamicBytes) out.get(0)).getValue(), ((DynamicBytes) out.get(1)).getValue(),
                    ((Uint8) out.get(2)).getValue().intValue(), ((Address) out.get(3)).getValue()));
        }
        return list;
    }
}
