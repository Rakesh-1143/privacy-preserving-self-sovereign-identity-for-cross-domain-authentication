# PPSSI-CDA: Privacy-Preserving Self-Sovereign Identity for Cross-Domain Authentication

This repository extends the **DisIMS** code (Li et al., *DisIMS: A Distributed Identity Management
System via Blockchain*, IEEE TDSC 2026, original code [github.com/disims-dac/dac](https://github.com/disims-dac/dac)) with the proposed
**cross-domain** features. DisIMS works inside one system; PPSSI-CDA lets a certificate issued by an
organisation in one domain (for example a university) be verified and trusted by an organisation in
another domain (for example a bank), while the user still reveals only what is needed.

The original DisIMS code is kept as it was (package `DisIMS`, `Fabric-Java`, `DisIMS.sol`); every
change to it is an additive overload or a comment, so its own demo and experiments behave exactly as before.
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
funded account keys in the properties file as `account.0.privateKey`, `account.1.privateKey` and so on (the web portals use one account per organisation and wallet)
(keep that file out of Git; it is already in `.gitignore`).

### 5. Web interface (role portals)

```bash
mvn -U compile exec:java -Dexec.mainClass=webui.DemoServer
```

Then open http://localhost:8080 in a browser (to use another port: `-Dexec.args=9090`). Stop it with Ctrl+C.

To run the portals on the real smart contracts, start a local chain and deploy as in step 4, then:

```bash
mvn -q compile exec:java -Dexec.mainClass=webui.DemoServer -Dexec.args="8080 ppssi-eth.properties"
```

Every organisation and wallet then gets its own funded Hardhat account (60 are written by `deploy.js`),
and every registration, accreditation, trust rule and revocation is an Ethereum transaction.

The site works like the real system: **each party has its own portal, and no outcome is preset.**
Any organisation of any domain can register, apply and issue its own credential types; the verifier's
answer comes only from its 7 checks on the signatures and on what is written in the registries.

| Page | Who uses it | What they do | Code |
|---|---|---|---|
| 1. Overview | | the problem, the proposed system and the six features | |
| 2. Workflow | | the 7 phases on one diagram of the roles and the 3 smart contracts, **Show the code** for each phase; DisIMS vs PPSSI-CDA table | `design.js` |
| 3. Algorithms | | the 8 base-paper algorithms (D1-D8) and the 8 PPSSI-CDA algorithms (P1-P8); under each one its real code, with every step linked to its line; **Run all 8** runs D1-D8 live on the original DisIMS classes | `BaseAlgorithms` |
| 4. Consortium | consortium admin | admits new domains (education, healthcare, finance, government are admitted at start), suspends or deletes a domain, sees all organisations; **Load sample network** registers 4 issuers and 8 verifiers through the same actions, and admits two more domains, employment and insurance, for them | `Portal.admitDomain` |
| 5. Domain authority | one authority per domain | approves or rejects accreditation applications, withdraws accreditation, chooses which credential types of other domains it accepts | `Portal.decide`, `Portal.setTrust` |
| 6. Organisation | college, hospital, government office, bank... | registers (new DID + key Z), applies for accreditation, fills in and signs holders' requests, revokes | `Portal.registerOrg`, `Portal.issue` |
| 7. Holder wallet | a person | requests credentials (fresh key + Schnorr proof), keeps them, downloads the certificate picture, reports a lost one, answers a verifier's request and chooses what to share | `Holder`, `Portal.respond` |
| 8. Verifier | any organisation of any domain | asks for a credential type and only the details it needs (fresh nonce); sees the verdict and every check; checks an uploaded certificate picture | `Verifier.verify`, `Portal.photo` |
| 9. Attack tests | | the automated test suite (privacy, replay, altered degree, unaccredited issuer, revocation) and a forgery tool that edits a certificate picture and sends it to a verifier | `PPSSIScenario` |
| 10. Blockchain | | every smart-contract transaction the portals made: contract, function, sender, the line of code that sent it, arguments, result | `LoggingLedger` |
| 11. Source code (Alt + C) | | all the code of the project: files, search, and an index of every technology, technique and algorithm | `CodeCatalog`, `code.js` |

Credential types (`CredentialCatalog.java`), 19 in all. The value of every field is checked before signing
(for example, a CGPA above 10 or a date in the future is refused):

| Domain | Certificates |
|---|---|
| Education | Degree Certificate, Provisional Certificate, Consolidated Marks Memo, Bonafide Certificate, Study and Conduct Certificate, Transfer Certificate |
| Healthcare | Medical Fitness Certificate, Vaccination Certificate, Blood Group Certificate, Disability Certificate, Discharge Certificate |
| Finance | Bank Account Certificate, Account Balance Certificate, Loan Closure (No Dues) Certificate, Interest Certificate |
| Government | Citizen Identity Certificate, Income Certificate, Residence Certificate, Birth Certificate |

#### The seven steps in one line

The portal pages (4 to 8) show the same bar on top: 1 Set up the network, 2 Request a certificate, 3 Issue the certificate,
4 Ask for proof, 5 Share the proof, 6 See the result, 7 Revoke, if needed. It follows the newest certificate of the chosen
wallet, says what to do next, and its button opens the right page as the right party; the form to use is outlined.
The holder and the verifier appear twice because one asks and the other answers, as in DisIMS. The bar only guides (`steps.js`):
the protocol is unchanged, and every page can still be used in any order.

#### Saved data

The portals save their data after every action in `ppssi-data/portal.json`, in the folder the server is started from, and
continue with it after a restart (`DataStore.java`, `Portal.snapshot`, `Portal.restore`). `-Dppssi.data=folder` changes the folder.
On Ethereum the registries stay on the chain and the rest is saved in `portal-ethereum.json`; if the chain itself was restarted,
the old file is set aside and a new network starts.

**The file contains the secret keys of the demo organisations and wallets in plain text.** Git ignores the folder; do not share it.
A damaged file is renamed, never overwritten. A second server started in the same folder does not save.

#### Deleting

A blockchain is append-only, so nothing is ever removed from the ledger. Deleting erases the keys and personal details kept
by the portals, and writes one more transaction where the others must know about it:

| Delete | Erased | Written on the ledger |
|---|---|---|
| Certificate (organisation or wallet) | the certificate, in the wallet and in the organisation's list | a revocation, if it was still active |
| Wallet | its master secret, certificates and requests; verifiers keep the results they received | a lost report for each active certificate |
| Organisation | its keys, applications, requests and the certificates it issued | its DID is deactivated; the DID is never used again |
| Domain (only without organisations) | it disappears from the portals | it is suspended; admitting the same name brings it back |
| Application, certificate request, verification request or result | the entry | nothing |

**Reset network** deletes everything, with the saved file (local ledger only). Every deletion of something important asks first.

#### Workflow and algorithms of each page

**Alt + W** opens the workflow of the page beside it: which of the 7 phases happen there, who sends what to whom, and which
smart contract is used. **Alt + A** opens the algorithms that run from the page, with the steps that run there highlighted.
Pressing the same keys again (or Esc) closes the panel; only one of Alt + W, Alt + A and Alt + C is open at a time.
The content is in `panels.js`; set `SHOW_BUTTONS` to `true` there to show buttons for both at the top of every page.

#### Showing the code inside the interface

- The code view is closed when the site opens. **Alt + C** opens it and Alt + C again closes it. (Chrome and Edge on
  Windows do not use this shortcut.)
- While it is on, a panel beside the page lists the methods behind each button of that page, in the order they run.
  When a button is pressed, the panel moves to its code and shows the time taken and the transactions written, each
  linked to the line that sent it. The Source code page (11) appears in the menu, and the links below appear too.
- **Verifier checks:** each of the 7 checks links to the line of `Verifier.java` that decided it. The line number is
  recorded while the check runs, so it is always the line that really ran.
- **Highlighted comments:** the important lines are marked in the code itself, underlined and in three colours on the site:
  `// [Technology] ...` (teal), `// [Technique] ...` (amber) and `// [Algorithm P6.4] ...` (violet, algorithm P6 step 4).
- The code shown is packed from `src/main/java` and `contracts/contracts` when the project is compiled, so it is the same
  code that is running. It is read-only. API: `GET /api/code`.

Possible verdicts, all derived from the registries and signatures: **VALID**, **UNKNOWN ISSUER**,
**ISSUER NOT ACCREDITED**, **DOMAIN NOT TRUSTED**, **WRONG CERTIFICATE**, **MISSING DETAILS**,
**REQUEST EXPIRED / REPLAY REJECTED**, **EXPIRED**, **TAMPERED**, **REVOKED**.

What is still simulated: by default the registries are an in-memory ledger with the same rules as the
Solidity contracts (use the Hardhat option above for real transactions); one server hosts all the portals (in real use each party runs its own); the wallet answers a
request on the same site instead of scanning a QR code on a phone.

Screenshots are in `docs/screenshots/` (the code view is in `docs/screenshots/code/`).

#### How the certificate photo check works

When the college issues a degree, `CertificateImage` draws the certificate (a 1600 x 1132 PNG in landscape or portrait, with a layout for each of the 19 types in `CertificateDesign`) and hides the
complete signed W3C Verifiable Credential in the lowest bit of each colour of the **security strip** at the
bottom (compressed, with a CRC). When a picture is uploaded, the bank:

1. reads the hidden credential from the strip. None found (any other picture, a JPEG or screenshot copy,
   a painted-over strip) means **FAKE**;
2. lets the student's wallet present it and runs the real PPSSI-CDA verifier: DisIMS Check of the
   college's signature, accreditation and cross-domain trust (**UNTRUSTED ISSUER** for the fake university),
   and the revocation registry (**REVOKED**);
3. draws the certificate again from the signed values and compares it with the upload pixel by pixel.
   Any name, roll number, degree or year painted over in an image editor gives **TAMPERED**, and the changed
   area is boxed in red with the field's name.

Page 9 has a forgery tool that paints a new value over one field of the picture, like editing it
in Paint, so the TAMPERED case can be shown without another program. Limit: the check works on the PNG
file as issued (or edited); a camera photo of a printed certificate loses the hidden data and is reported as FAKE.

API: `POST /api/try/issue`, `/api/try/verify`, `/api/try/photo` (`{"image":"data:image/png;base64,..."}`),
`/api/try/revoke` (`{"credentialId":...,"by":"issuer"|"holder"}`), `/api/try/reset`; the scenario steps are
`POST /api/ppssi/step/{n}`.

- **College logo:** put your logo as `logo.png` (or `logo.jpg` / `logo.svg`) next to `pom.xml` and reload the page.
- The page uses plain HTML, CSS and JavaScript (`src/main/resources/webui/index.html`, `wizard.js`, `wizard.css`)
  served by the JDK's built-in HTTP server, so it needs no extra libraries, no internet and no Node.js.
- PPSSI-CDA runs on the in-memory ledger here, which enforces the same rules as the smart contracts.
  To show the real Ethereum transactions, use the console demo in section 4.
- The earlier side-by-side comparison page (DisIMS next to PPSSI-CDA) is still available at
  http://localhost:8080/compare.html, but it is not linked from the new interface.

## Test results (this build)

- Java: 56 tests pass (`mvn test`), including `PortalStorageTest` (restart, deleting, damaged file), `PortalTest`, which runs the portals end to end
  (registration, rejected accreditation, all 19 credential types, wrong values refused, trust rules, revocation by issuer
  and holder, picture check), and `CodeCatalogTest`, which checks the code shown on the site: 4 check the original DisIMS algorithms and the new context
  binding, 20 cover the cross-domain features and attacks, 5 run the 12 scenario steps, the server and
  the issue / verify / tamper / fake-issuer cases, 6 cover the certificate photo check (genuine, edited,
  unsigned, JPEG copy, fake university, issuer revocation, holder "lost" report), plus the original
  placeholder test.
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
src/main/java/webui/             DemoServer (JDK HTTP server), Portal, DataStore, CredentialCatalog, CodeCatalog, PPSSIScenario, TryItLab,
                                 CertificateImage, CertificateDesign, CertificateArt, QrCode,
                                 DisIMSScenario (used by compare.html)
src/main/resources/webui/        index.html, wizard.js, design.js, portal.js, steps.js, panels.js, code.js, wizard.css, style.css,
                                 compare.html + app.js (earlier side-by-side page)
src/test/java/PPSSI/             DisIMSCompatibilityTest, CrossDomainTest
src/test/java/webui/             PortalTest, PortalStorageTest, CodeCatalogTest, WebDemoTest, CertificatePhotoTest
contracts/contracts/             DIDRegistry.sol, TrustRegistry.sol, RevocationRegistry.sol
contracts/test/                  Hardhat tests
contracts/scripts/deploy.js      deploys the registries, writes ppssi-eth.properties
docs/                            sample demo output, web page snapshot, original DisIMS README
docs/diagrams/                   architecture and workflow diagrams (PNG and SVG)
```

## Changes to the original DisIMS classes (all additive)

- `CAKey`: constructor from a saved secret `alpha`.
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
