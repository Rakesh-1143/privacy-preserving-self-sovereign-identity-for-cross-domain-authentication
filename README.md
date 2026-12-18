# PPSSI-CDA: Privacy-Preserving Self-Sovereign Identity for Cross-Domain Authentication

This repository extends the **DisIMS** code (Li et al., *DisIMS: A Distributed Identity Management
System via Blockchain*, IEEE TDSC 2026, original code [github.com/disims-dac/dac](https://github.com/disims-dac/dac)) with the proposed
**cross-domain** features. DisIMS works inside one system; PPSSI-CDA lets a certificate issued by an
organisation in one domain (for example a university) be verified and trusted by an organisation in
another domain (for example a bank), while the user still reveals only what is needed.

The original DisIMS code is kept as it was (package `DisIMS`, `Fabric-Java`, `DisIMS.sol`); every
change to it is an additive overload, so its own demo and experiments behave exactly as before.
The proposed work lives in the new package `src/main/java/PPSSI` and the new `contracts/` folder.

## How the proposed system maps to the code

| Proposed feature (abstract / slide 6) | What was built | Where |
|---|---|---|
| A certificate from one organisation can be checked by any other organisation | Cross-domain verifier that uses only public, on-chain data: issuer DID, domain parameters, trust rules, revocation list | `PPSSI/roles/Verifier.java`, `PPSSI/did/DIDResolver.java` |
| Common digital ID formats every organisation can read | W3C **DIDs** (`did:ppssi:<domain>:<org>`) with DID Core documents, and W3C **Verifiable Credentials / Presentations** (data model v1.1) that carry the DisIMS credential and proof | `PPSSI/did/*`, `PPSSI/vc/VCFormat.java`, `Issuer.java`, `Holder.java`, `contracts/DIDRegistry.sol` |
| A method to verify certificates between organisations | On-chain **Trust Registry**: a consortium admits domains, each domain authority accredits its issuers per credential type, and each domain decides which credential types it accepts from which other domain | `contracts/TrustRegistry.sol`, `PPSSI/roles/DomainAuthority.java`, `Consortium.java` |
| Privacy tools keep user data secret | DisIMS selective disclosure (hidden attributes never leave the wallet), a **new pseudonym for every presentation** (unlinkable), **per-credential holder keys** derived from one master secret (no shared key across organisations), and **presentations bound to the verifier's DID and a one-time nonce** (cannot be replayed or forwarded) | `Holder.java`, `CredentialPI.show/check(..., context)` |
| Smart contracts quickly cancel lost or wrong certificates | On-chain **Revocation Registry**: the issuer revokes a wrong certificate, the holder reports a lost one (with a proof that it owns it). Verifiers run the DisIMS `Revoke` test, so certificates that are not revoked stay unlinkable | `contracts/RevocationRegistry.sol`, `Issuer.revoke`, `Holder.reportLost`, `Verifier` step 6 |

## Architecture

Diagrams: [architecture](docs/diagrams/architecture.png) and [workflow](docs/diagrams/workflow.png) (SVG versions in `docs/diagrams/`).

```
            Consortium (governance)                      Ethereum smart contracts
                    |  admits domains                  +---------------------------+
   +----------------+-----------------+                | DIDRegistry   (W3C DIDs)  |
   |                |                 |                | TrustRegistry (who trusts |
education        finance          healthcare           |                whom)      |
authority        authority        authority            | RevocationRegistry        |
 (Setup: g,w,v,h,u per domain, published as DID doc)   +---------------------------+
   |  accredits                         ^   publish / resolve / revoke   ^
   v                                    |                                |
 JNTUA (issuer) --- W3C VC (DisIMS credential) --> Student wallet (holder)
                                                         |  W3C VP: only "degree", fresh pseudonym,
                                                         v  bound to bank DID + nonce
                                              SBI bank (verifier, finance domain)
```

### Protocol, step by step

1. **Setup (per domain).** Each domain authority runs DisIMS `Setup` and publishes
   `(curve, g, w, v, h, u)` in its DID document `did:ppssi:<domain>`. The consortium records the
   authority's account in the TrustRegistry, so a verifier only accepts parameters published by the
   admitted authority.
2. **Issuer registration.** An organisation runs DisIMS `CKeyGen` and publishes its CA key
   `Z = e(g,g)^alpha` in its DID document; its domain authority accredits it for credential types.
3. **Issue.** The holder derives a fresh key `beta_c = H(master, issuer, nonce)` for this
   credential and proves possession of it (Schnorr proof over the issuer's nonce). The issuer runs
   DisIMS `Issue` on the attributes `_type`, `_expiry` and the claims, and returns a W3C VC. The
   wallet checks it with DisIMS `UserVerify`.
4. **Present.** The verifier asks for a credential type and the attributes it needs, with a
   one-time nonce. The wallet runs DisIMS `Show` on just those attributes, with the Fiat-Shamir hash
   bound to `(verifier DID, nonce)`, and returns a W3C VP.
5. **Verify (any domain).** Format, binding and nonce, issuer DID and domain parameters,
   accreditation and cross-domain trust, disclosure policy and expiry, DisIMS `Check`, and DisIMS
   `Revoke` against the RevocationRegistry.
6. **Revoke.** Wrong certificate: the issuer publishes that credential's key `pk_c`. Lost
   certificate: the holder publishes `pk_c` with a Schnorr proof. A verifier rejects a presentation
   when `e(pk_UA, g) = e(pk_c, W)` for a published key.

## Running it

Requirements: JDK 18 or newer, Maven 3.9, and Node.js 18 or newer for the contracts.
Always run Java commands from the repository root, because the curve file is loaded from
`params/curves/a.properties`.

### 1. Install the JPBC jars once

With Maven 3.9 or newer, use version 3.1.3 of the install plugin and the `.pom` files in `RefLib/`:

```bash
mvn org.apache.maven.plugins:maven-install-plugin:3.1.3:install-file -Dfile=RefLib/jpbc-api-2.0.0.jar    -DpomFile=RefLib/jpbc-api-2.0.0.pom
mvn org.apache.maven.plugins:maven-install-plugin:3.1.3:install-file -Dfile=RefLib/jpbc-plaf-2.0.0.jar   -DpomFile=RefLib/jpbc-plaf-2.0.0.pom
mvn org.apache.maven.plugins:maven-install-plugin:3.1.3:install-file -Dfile=RefLib/jpbc-crypto-2.0.0.jar -DpomFile=RefLib/jpbc-crypto-2.0.0.pom
mvn org.apache.maven.plugins:maven-install-plugin:3.1.3:install-file -Dfile=RefLib/jna-3.2.5.jar -DgroupId=gas.dia.unisa.it -DartifactId=jna -Dversion=3.2.5 -Dpackaging=jar
```

On Windows PowerShell, put each `-D...` argument in quotes (for example `"-Dfile=RefLib/jna-3.2.5.jar"`).

### 2. Run the Java tests and the demo (simulated ledger, no blockchain needed)

```bash
mvn test
mvn -q compile exec:java -Dexec.mainClass=PPSSI.demo.PPSSIDemo
```

The demo walks through three domains (education, finance, healthcare) and 13 steps: issuing a degree,
a bank in another domain accepting it while seeing only the degree and year, unlinkable repeat
presentations, replay and forwarding attempts, tampering, an untrusted domain, a fake university,
issuer revocation of a wrong certificate, holder revocation of a lost certificate, and re-issue.
A full sample run is in `docs/demo-output.txt`.

The in-memory ledger (`PPSSI/ledger/InMemoryLedger.java`) enforces the same rules and error
messages as the Solidity contracts, so the demo behaves the same with or without a chain.

### 3. Run the smart contracts and their tests

```bash
cd contracts
npm install
npx hardhat test          # 10 contract tests
```

The Solidity compiler comes from the `solc` npm package, so compiling works offline.

### 4. Run the whole demo on Ethereum (local Hardhat chain)

```bash
cd contracts
npx hardhat node                                         # terminal 1, keep it running
npx hardhat run scripts/deploy.js --network localhost    # terminal 2, writes ../ppssi-eth.properties
cd ..
mvn -q compile exec:java -Dexec.mainClass=PPSSI.demo.PPSSIDemo -Dexec.args=ppssi-eth.properties
```

Every DID registration, accreditation, trust rule and revocation is then a real transaction, and
every lookup is a contract call through web3j (`PPSSI/ledger/EthereumLedger.java`). The local
accounts written to `ppssi-eth.properties` are Hardhat's public test accounts. To use Sepolia, like
the DisIMS experiment, add a `sepolia` network to `hardhat.config.js`, deploy there, and put your own
funded account keys in the properties file as `account.0.privateKey` ... `account.9.privateKey`
(keep that file out of Git; it is already in `.gitignore`).

### 5. Web page for the review: DisIMS and PPSSI-CDA side by side

```bash
mvn -U compile exec:java -Dexec.mainClass=webui.DemoServer
```

Then open http://localhost:8080 in a browser (to use another port: `-Dexec.args=9090`). Stop it with Ctrl+C.

The page tells the same story on both sides in 12 numbered steps: JNTUA (college) issues a degree to
the student, and SBI bank (finance domain) checks it. Each step runs the real Java code when you press
its button: the left card calls the original DisIMS algorithms (Setup, CKeyGen, UKeyGen, Issue,
UserVerify, Show, Check, MintVerify), the right card calls the PPSSI-CDA roles. Every card shows the
answer the code gave (TRUE / FALSE / ACCEPTED / REJECTED), what the bank sees and what stays hidden,
each verification check, and how many milliseconds each operation took. A table at the bottom fills in
as you go and lists where DisIMS falls short (cross-domain checks, replay, fake issuers, revocation).

- Tick the boxes at the top to choose which attributes the bank asks for (step 4 uses them).
- **Run next step** runs one row on both sides, **Run all steps** plays the whole story, **Reset** starts again.
- **College logo:** put your logo as `logo.png` (or `logo.jpg` / `logo.svg`) next to `pom.xml` and reload the page.
  Until then the header shows a dashed placeholder.
- The page uses plain HTML, CSS and JavaScript (`src/main/resources/webui/`) served by the JDK's built-in
  HTTP server (`src/main/java/webui/`), so it needs no extra libraries, no internet and no Node.js.
- PPSSI-CDA runs on the in-memory ledger here, which enforces the same rules as the smart contracts.
  To show the real Ethereum transactions, use the console demo in section 4.
- `docs/web-demo-snapshot.html` is a saved copy of the page after "Run all steps"; it opens in any browser
  without the server (its buttons do nothing).
- `mvn test` includes `WebDemoTest`, which runs all 12 steps of both sides and checks every answer.

#### "Try it yourself" tab

The second tab at the top of the page lets you issue and check a certificate yourself:

1. **College:** type a student's name, roll number, degree and graduation year, choose the issuer
   (JNTUA, accredited, or Fake University, not accredited) and press **Sign and issue certificate**.
   The issuer runs DisIMS Issue and the signed W3C Verifiable Credential appears in the student's wallet
   (the wallet runs DisIMS UserVerify).
2. **Wallet:** change any value in the credential (for example the graduation year), or press
   **Restore original**.
3. **Bank:** tick which fields to share and press **Send to bank and verify**. The wallet makes a real
   selective-disclosure presentation for SBI bank, the edits are written into it, and the PPSSI-CDA
   cross-domain verifier decides: **VALID** (green), **TAMPERED** (red, DisIMS Check fails) or
   **UNTRUSTED ISSUER** (red, the fake university is not accredited). An edited field that is not shared
   never reaches the bank, so tick it to see the change caught.

Code: `src/main/java/webui/TryItLab.java` (API: `POST /api/try/issue`, `POST /api/try/verify`, `POST /api/try/reset`).


## Test results (this build)

- Java: 29 tests pass (`mvn test`): 4 check the original DisIMS algorithms and the new context
  binding, 20 cover the cross-domain features and attacks, 4 run the web page's 12 steps on both
  sides, its server and the "Try it yourself" issue / verify / tamper / fake-issuer cases, plus the
  original placeholder test.
- Solidity: 10 tests pass (`npx hardhat test`).
- The 13-step demo passes both on the in-memory ledger and on a local Hardhat chain with the real
  contracts. Typical timings here: Show about 120 ms, full cross-domain verification about 90 ms
  (simulated ledger) or 140 ms (local chain).

## Code layout

```
src/main/java/DisIMS/            original DisIMS code (small additive overloads, see below)
src/main/java/PPSSI/
  crypto/   Curve, DomainParameters (per-domain Setup), SchnorrProof, Codec
  did/      DID syntax, W3C DID documents, DIDResolver
  vc/       VCFormat: W3C VC/VP envelope, attribute encoding, presentation context
  ledger/   Ledger interface, InMemoryLedger (simulation), EthereumLedger (web3j)
  roles/    Consortium, DomainAuthority, Issuer, Holder (wallet), Verifier, VerificationResult
  demo/     PPSSIDemo
src/main/java/webui/             DemoServer (JDK HTTP server), DisIMSScenario, PPSSIScenario, TryItLab
src/main/resources/webui/        index.html, style.css, app.js (the review web page)
src/test/java/PPSSI/             DisIMSCompatibilityTest, CrossDomainTest
src/test/java/webui/             WebDemoTest
contracts/contracts/             DIDRegistry.sol, TrustRegistry.sol, RevocationRegistry.sol
contracts/test/                  Hardhat tests
contracts/scripts/deploy.js      deploys the registries, writes ppssi-eth.properties
docs/                            sample demo output, web page snapshot, original DisIMS README
docs/diagrams/                   architecture and workflow diagrams (PNG and SVG)
```

## Changes to the original DisIMS classes (all additive)

- `UKey`: constructor from an existing secret `beta`, and `publicOnly(...)` for the issuer side.
- `Credential`: `encodeToJSONString()` / `decodeFromJSONString()` so it can travel inside a W3C VC.
- `CredentialPI`: `show(..., mpkCA, beta, ..., context)` and `check(..., context)`. With
  `context == null` the proof is exactly the DisIMS proof; the old signatures call these with `null`.
- `DisIMSUtiltities.bindContext(...)`: `f' = H(f || context)`.

## Limitations and ideas for future work

- Revocation check cost grows with the number of revoked keys of an issuer (one pairing per
  entry). An accumulator-based non-revocation proof would make it constant.
- A holder's lost-certificate report is accepted by the contract and its Schnorr proof is checked
  by verifiers off-chain, because the EVM has no arithmetic for this pairing curve.
- Governance is a single consortium account in this prototype; a multi-signature or DAO could
  replace it. Threshold issuance as in Coconut (reference [5] in the slides) is not implemented.
- The JSON-LD contexts are not fetched or canonicalised; the VC envelope follows the W3C data
  model structure and the cryptographic proof is the DisIMS proof.
- All domains share the type A curve used by DisIMS. The Hyperledger Fabric chaincode in
  `Fabric-Java` is unchanged; the cross-domain registries are implemented for Ethereum.
- This is a research prototype; the cryptography has not been independently reviewed.

## Original DisIMS instructions

The original setup guide (Fabric and Ethereum experiments) is kept in
`docs/DisIMS-original-README.md`.

## Credits

The base code (package `DisIMS`, `Fabric-Java`, `DisIMS.sol`, `RefLib`, `params`) is from
[github.com/disims-dac/dac](https://github.com/disims-dac/dac), the code of *DisIMS: A Distributed
Identity Management System via Blockchain* (IEEE TDSC 2026). All credit for DisIMS goes to its authors.
The upstream repository has no LICENSE file, so no licence is added or changed here.
