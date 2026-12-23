// PPSSI-CDA dashboard: "Workflow" and "Algorithms" pages.
// The content describes what the Java and Solidity code in this repository really does;
// every algorithm names the class and method that runs it.
"use strict";

(() => {
  const $ = (sel, el = document) => el.querySelector(sel);
  const $$ = (sel, el = document) => [...el.querySelectorAll(sel)];

  // Page index of each live page, so "See it run" links land on the right page.
  const PAGE = { network: 3, issue: 5, verify: 7, photo: 7, security: 8 };

  const ORIGIN = {
    base: { label: "DisIMS", cls: "o-base", title: "Taken from the base paper as it is" },
    ext: { label: "Extended", cls: "o-ext", title: "Base paper algorithm, changed for cross-domain use" },
    new: { label: "New", cls: "o-new", title: "Added by PPSSI-CDA" },
  };
  const tag = (o) => `<span class="otag ${ORIGIN[o].cls}" title="${ORIGIN[o].title}">${ORIGIN[o].label}</span>`;

  // ------------------------------------------------------------------ algorithms

  const ALGS = [
    {
      n: 1, name: "Domain Setup", origin: "ext", run: "network", phase: 1,
      base: "DisIMS Setup: one system, one set of parameters.",
      ours: "Each domain runs Setup and publishes its parameters as a W3C DID document on the blockchain.",
      input: ["Security parameter &lambda;", "Domain id <i>d</i> (education, finance, healthcare)", "Domain authority account"],
      output: ["params<sub>d</sub> = (e, q, g, w, v, h, u)", "DID document <code>did:ppssi:d</code> on the DIDRegistry"],
      steps: [
        { t: "Consortium admits the domain", f: "TrustRegistry.registerDomain(d, authority)", o: "new" },
        { t: "Choose a pairing group of prime order q (shared type A curve)", f: "e : G &times; G &rarr; G<sub>T</sub>", o: "base" },
        { t: "Pick random generators", f: "g, w, v, h, u &larr; G", o: "base" },
        { t: "Put the parameters in a W3C DID document", f: "verificationMethod: DisIMSPublicParameters2026", o: "new" },
        { t: "Publish it on the blockchain", f: "DIDRegistry.register(did:ppssi:d, doc)", o: "new" },
      ],
      code: ["DomainAuthority.publish()", "DomainParameters.setup()", "Consortium.admitDomain()"],
    },
    {
      n: 2, name: "Issuer Registration", origin: "ext", run: "network", phase: 2,
      base: "DisIMS CKeyGen: the CA key is published, with no rule on who may issue.",
      ours: "The issuer gets a DID, and its domain authority accredits it for each credential type.",
      input: ["Domain <i>d</i>, organisation name <i>n</i>", "Credential type <i>T</i> (e.g. DegreeCredential)"],
      output: ["Secret key &alpha;, public key Z", "DID <code>did:ppssi:d:n</code>", "Accreditation record (n, T)"],
      steps: [
        { t: "Read the domain parameters from the blockchain", f: "only if the domain DID is controlled by the registered authority", o: "new" },
        { t: "Generate the issuer key pair (CKeyGen)", f: "&alpha; &larr; Z<sub>q</sub><sup>*</sup>,&nbsp; Z = e(g, g)<sup>&alpha;</sup>", o: "base" },
        { t: "Publish Z in the issuer's DID document", f: "DIDRegistry.register(did:ppssi:d:n, doc)", o: "new" },
        { t: "Domain authority accredits the issuer for type T", f: "TrustRegistry.accreditIssuer(d, issuerDid, T, true)", o: "new" },
      ],
      code: ["Issuer(...) and Issuer.register()", "DomainAuthority.accredit()", "TrustRegistry.sol"],
    },
    {
      n: 3, name: "Cross-Domain Trust Rule", origin: "new", run: "network", phase: 3,
      base: "Not in DisIMS: it works inside one system only.",
      ours: "A domain decides which credential types it accepts from which other domain, on-chain.",
      input: ["Verifier domain d<sub>V</sub>, issuer domain d<sub>I</sub>", "Credential type T"],
      output: ["Trust rule (d<sub>V</sub>, d<sub>I</sub>, T) on the TrustRegistry"],
      steps: [
        { t: "Only the authority of d<sub>V</sub> may set the rule", f: "TrustRegistry.setCrossDomainTrust(d<sub>V</sub>, d<sub>I</sub>, T, true)", o: "new" },
        { t: "Verifiers read the rule when checking", f: "isTrusted = active(d<sub>V</sub>) &and; active(d<sub>I</sub>) &and; (d<sub>V</sub> = d<sub>I</sub> &or; rule exists)", o: "new" },
        { t: "Example in the demo", f: "finance accepts DegreeCredential from education, not health data", o: "new" },
      ],
      code: ["DomainAuthority.trust()", "TrustRegistry.isTrusted()"],
    },
    {
      n: 4, name: "Credential Issuance", origin: "ext", run: "issue", phase: 4,
      base: "DisIMS UKeyGen, Issue, UserVerify: one user key for every credential.",
      ours: "A fresh key per credential, proof of possession, signed type and expiry, W3C VC envelope.",
      input: ["Holder master secret m", "Issuer DID, claims A = (A<sub>1</sub> &hellip; A<sub>n</sub>), type T, expiry"],
      output: ["W3C Verifiable Credential carrying c = (c<sub>0</sub>, c<sub>1</sub>, {c<sub>2,i</sub>, c<sub>3,i</sub>})"],
      steps: [
        { t: "Issuer sends a one-time nonce N", f: "N &larr; random", o: "new" },
        { t: "Holder derives a key for this credential only", f: "&beta;<sub>c</sub> = H(m &#8214; issuerDid &#8214; n<sub>c</sub>),&nbsp; pk<sub>c</sub> = g<sup>&beta;<sub>c</sub></sup>", o: "new" },
        { t: "Holder proves it owns the key (Schnorr)", f: "&pi;<sub>pop</sub> = PoK{&beta;<sub>c</sub> : pk<sub>c</sub> = g<sup>&beta;<sub>c</sub></sup>} over (issuerDid, N)", o: "new" },
        { t: "Issuer checks N is unused and &pi;<sub>pop</sub> is valid", f: "else refuse", o: "new" },
        { t: "Encode attributes, with signed type and expiry", f: "a<sub>i</sub> = H(T, name<sub>i</sub>, value<sub>i</sub>);&nbsp; (_type, _expiry, claims&hellip;)", o: "new" },
        { t: "DisIMS Issue", f: "c<sub>0</sub> = pk<sub>c</sub><sup>&alpha;</sup>w<sup>r</sup>, c<sub>1</sub> = g<sup>r</sup>, c<sub>2,i</sub> = g<sup>r<sub>i</sub></sup>, c<sub>3,i</sub> = (u<sup>a<sub>i</sub></sup>h)<sup>r<sub>i</sub></sup>v<sup>r</sup>", o: "base" },
        { t: "Wrap c in a W3C Verifiable Credential", f: "proof type DisIMSAnonymousCredential2026", o: "new" },
        { t: "Wallet runs DisIMS UserVerify and stores it", f: "e(c<sub>0</sub>, g) = Z<sup>&beta;<sub>c</sub></sup> &middot; e(w, c<sub>1</sub>)", o: "base" },
      ],
      code: ["Holder.requestCredential() / receive()", "Issuer.issue()", "Credential.generate() / userVerify()"],
    },
    {
      n: 5, name: "Selective-Disclosure Presentation", origin: "ext", run: "verify", phase: 5,
      base: "DisIMS Show: a proof that can be copied and replayed to another verifier.",
      ours: "The proof is bound to the verifier's DID and a one-time nonce, and sent as a W3C VP.",
      input: ["Verifier request: DID, nonce N, type T, required attributes R", "Stored credential c, key &beta;<sub>c</sub>"],
      output: ["W3C Verifiable Presentation: c&prime;, A<sub>V</sub>, &pi;<sub>c</sub>, pseudonym pk<sub>UA</sub>"],
      steps: [
        { t: "Choose what to reveal; the rest stays in the wallet", f: "A<sub>V</sub> = {_type, _expiry} &cup; R", o: "base" },
        { t: "Randomise the credential", f: "t, r&prime; &larr; Z<sub>q</sub>;&nbsp; S = Z<sup>t</sup>, W = g<sup>t</sup>, c&prime;<sub>0</sub> = c<sub>0</sub><sup>t</sup>w<sup>r&prime;</sup>, c&prime;<sub>1</sub> = c<sub>1</sub><sup>t</sup>g<sup>r&prime;</sup>", o: "base" },
        { t: "Fresh pseudonym for this visit (unlinkable)", f: "pk<sub>UA</sub> = g<sup>&beta;<sub>c</sub>&middot;t</sup>", o: "base" },
        { t: "Commitments", f: "X = W<sup>x</sup>, Y = S<sup>x</sup>, D = g<sup>d</sup>, E = Z<sup>d</sup>", o: "base" },
        { t: "Challenge bound to this verifier and nonce", f: "f = H( H(c&prime;, S, W, X, Y, D, E, pk<sub>UA</sub>) &#8214; H(verifierDid &#8214; N) )", o: "new" },
        { t: "Responses", f: "s = x &minus; f&middot;&beta;<sub>c</sub>,&nbsp; o = d &minus; f&middot;&beta;<sub>c</sub>t", o: "base" },
        { t: "Send as a W3C VP with challenge N and domain = verifier DID", f: "only the disclosed claims, no name, no id", o: "new" },
      ],
      code: ["Holder.present()", "CredentialPI.show(..., context)", "DisIMSUtiltities.bindContext()"],
    },
    {
      n: 6, name: "Cross-Domain Verification", origin: "new", run: "verify", phase: 6, flow: true,
      base: "DisIMS Check + Revoke, with keys known inside one system.",
      ours: "A 7-step pipeline that uses only public on-chain data from the issuer's domain.",
      input: ["Verifiable Presentation", "Verifier's open requests", "Blockchain registries"],
      output: ["ACCEPT with the disclosed attributes", "or REJECT with the step that failed"],
      steps: [
        { t: "Format", f: "W3C VP with one VC of type DisIMSSelectiveDisclosureProof2026", o: "new", r: "not a W3C presentation" },
        { t: "Binding", f: "domain = my DID; nonce N is open, single use, not expired", o: "new", r: "replayed or forwarded" },
        { t: "Issuer DID", f: "resolve Z and params<sub>dI</sub> from DIDRegistry", o: "new", r: "unknown issuer or domain" },
        { t: "Trust", f: "isAccredited(issuer, T) &and; isTrusted(d<sub>V</sub>, d<sub>I</sub>, T)", o: "new", r: "issuer not accredited, or domain not trusted" },
        { t: "Disclosure and expiry", f: "all of R shown, no unproven claims, not expired", o: "new", r: "missing field or expired" },
        { t: "DisIMS Check", f: "S<sup>s</sup>(e(c&prime;<sub>0</sub>,g)/e(w,c&prime;<sub>1</sub>))<sup>f</sup> = Y,&nbsp; W<sup>s</sup>pk<sub>UA</sub><sup>f</sup> = X, &hellip;", o: "base", r: "altered or forged" },
        { t: "DisIMS Revoke", f: "for each pk<sub>c</sub> on RevocationRegistry: e(pk<sub>UA</sub>, g) = e(pk<sub>c</sub>, W) ?", o: "ext", r: "revoked" },
      ],
      code: ["Verifier.verify(): one row per step on the Verify page"],
    },
    {
      n: 7, name: "Revocation", origin: "ext", run: "security", phase: 7,
      base: "DisIMS: the user publishes pk<sub>U</sub>, which links all of that user's credentials.",
      ours: "Revoke one credential only, by the issuer (wrong) or by the holder (lost), through a smart contract.",
      input: ["Credential id", "Who: issuer or holder"],
      output: ["Entry (pk<sub>c</sub>, reason) on the RevocationRegistry"],
      steps: [
        { t: "Issuer path: look up the key the credential was issued to", f: "RevocationRegistry.revokeByIssuer(issuerDid, pk<sub>c</sub>, reason)", o: "new" },
        { t: "Only the issuer's DID controller can call it", f: "require(controllerOf(issuerDid) = msg.sender)", o: "new" },
        { t: "Holder path: prove ownership of the lost credential", f: "&pi; = PoK{&beta;<sub>c</sub>} over \"report-lost | issuerDid\"", o: "new" },
        { t: "Publish the report", f: "RevocationRegistry.reportLost(issuerDid, pk<sub>c</sub>, &pi;)", o: "new" },
        { t: "Verifiers test every presentation against the list", f: "e(pk<sub>UA</sub>, g) = e(pk<sub>c</sub>, W)  (P6, step 7)", o: "base" },
      ],
      code: ["Issuer.revoke()", "Holder.reportLost()", "RevocationRegistry.sol"],
    },
    {
      n: 8, name: "Certificate Image Check", origin: "new", run: "photo", phase: 6, flow: true,
      base: "Not in DisIMS.",
      ours: "The signed credential is hidden in the certificate picture, so a picture can be verified.",
      input: ["Uploaded certificate picture (PNG)"],
      output: ["VALID, TAMPERED (area boxed), FAKE, UNTRUSTED ISSUER or REVOKED"],
      steps: [
        { t: "Read the security strip", f: "lowest bit of each colour &rarr; compressed VC + CRC", o: "new", r: "FAKE" },
        { t: "Draw the certificate again from the signed values", f: "compare pixel by pixel with the upload", o: "new", r: "TAMPERED" },
        { t: "Wallet presents the hidden VC; run P6", f: "signature, trust, revocation", o: "new", r: "UNTRUSTED ISSUER / REVOKED" },
        { t: "All checks pass", f: "VALID", o: "new" },
      ],
      code: ["CertificateImage.extract() / render() / compare()", "TryItLab.verifyPhoto()"],
    },
  ];


  // The eight algorithms of the base paper (DisIMS, IEEE TDSC 2026), as the paper gives them.
  const BASE = [
    { n: 1, name: "Setup", run: "network",
      input: ["Security parameter &lambda;"], output: ["params = (e, q, g, w, v, h, u)"],
      steps: [
        { t: "Generate a group G of prime order q with generator g", f: "type A curve, params/curves/a.properties" },
        { t: "Select a bilinear pairing", f: "e : G &times; G &rarr; G<sub>T</sub>" },
        { t: "Select random generators", f: "w, v, h, u &larr; G" },
      ],
      ours: "Run by every domain authority, and published on-chain (P1).",
      code: ["DisIMS()", "DomainParameters.setup()"] },
    { n: 2, name: "CKeyGen", run: "network",
      input: ["params"], output: ["msk<sub>CA</sub> = &alpha;", "mpk<sub>CA</sub> = e(g, g)<sup>&alpha;</sup>"],
      steps: [
        { t: "Select a random secret", f: "&alpha; &larr; Z<sub>q</sub><sup>*</sup>" },
        { t: "Compute the public key", f: "mpk<sub>CA</sub> = e(g, g)<sup>&alpha;</sup>" },
      ],
      ours: "Run by every issuer; mpk<sub>CA</sub> goes in its DID document (P2).",
      code: ["CAKey.genKeys()"] },
    { n: 3, name: "UKeyGen", run: "issue",
      input: ["params"], output: ["sk<sub>U</sub> = &beta;", "pk<sub>U</sub> = g<sup>&beta;</sup>"],
      steps: [
        { t: "Select a random secret", f: "&beta; &larr; Z<sub>q</sub><sup>*</sup>" },
        { t: "Compute the public key", f: "pk<sub>U</sub> = g<sup>&beta;</sup>" },
      ],
      ours: "Extended: one key per credential, &beta;<sub>c</sub> = H(m &#8214; issuer &#8214; n<sub>c</sub>), so credentials cannot be linked by a shared key (P4, step 2).",
      code: ["UKey.genKeys()", "UKey(pairing, g, beta)"] },
    { n: 4, name: "Issue", run: "issue",
      input: ["params, msk<sub>CA</sub>", "pk<sub>U</sub>, attributes A = (A<sub>1</sub> &hellip; A<sub>n</sub>)"], output: ["c = (c<sub>0</sub>, c<sub>1</sub>, {c<sub>2,i</sub>, c<sub>3,i</sub>})"],
      steps: [
        { t: "Select random values", f: "r, r<sub>1</sub> &hellip; r<sub>n</sub> &larr; Z<sub>q</sub><sup>*</sup>" },
        { t: "Bind the user key", f: "c<sub>0</sub> = pk<sub>U</sub><sup>&alpha;</sup> &middot; w<sup>r</sup>,&nbsp; c<sub>1</sub> = g<sup>r</sup>" },
        { t: "Bind every attribute", f: "c<sub>2,i</sub> = g<sup>r<sub>i</sub></sup>,&nbsp; c<sub>3,i</sub> = (u<sup>A<sub>i</sub></sup>h)<sup>r<sub>i</sub></sup> &middot; v<sup>r</sup>" },
      ],
      ours: "Used as it is; the result travels inside a W3C Verifiable Credential (P4).",
      code: ["Credential.generate()"] },
    { n: 5, name: "UserVerify", run: "issue",
      input: ["params, mpk<sub>CA</sub>, A, c, sk<sub>U</sub>"], output: ["1 (correct) or 0"],
      steps: [
        { t: "Check the key part", f: "e(c<sub>0</sub>, g) = mpk<sub>CA</sub><sup>&beta;</sup> &middot; e(w, c<sub>1</sub>)" },
        { t: "Check the attribute part", f: "e(&prod;c<sub>3,i</sub>, g) = e(&prod;c<sub>2,i</sub><sup>A<sub>i</sub></sup>, u) &middot; e(&prod;c<sub>2,i</sub>, h) &middot; e(c<sub>1</sub>, v)<sup>n</sup>" },
      ],
      ours: "Run by the holder's wallet before it stores a credential (P4, last step).",
      code: ["Credential.userVerify()"] },
    { n: 6, name: "Show", run: "verify",
      input: ["params, mpk<sub>CA</sub>, c, sk<sub>U</sub>", "attributes to reveal A<sub>V</sub> &sube; A"], output: ["(c&prime;, A<sub>V</sub>, &pi;<sub>c</sub>, pk<sub>UA</sub>)"],
      steps: [
        { t: "Randomise", f: "t, r&prime; &larr; Z<sub>q</sub>;&nbsp; S = mpk<sub>CA</sub><sup>t</sup>, W = g<sup>t</sup>, c&prime;<sub>0</sub> = c<sub>0</sub><sup>t</sup>w<sup>r&prime;</sup>, c&prime;<sub>1</sub> = c<sub>1</sub><sup>t</sup>g<sup>r&prime;</sup>" },
        { t: "Keep only the revealed attributes", f: "c&prime;<sub>2,i</sub> = c<sub>2,i</sub><sup>t</sup>,&nbsp; c&prime;<sub>3,i</sub> = c<sub>3,i</sub><sup>t</sup>v<sup>r&prime;</sup> for A<sub>i</sub> &isin; A<sub>V</sub>" },
        { t: "One-time pseudonym", f: "sk<sub>UA</sub> = &beta;t,&nbsp; pk<sub>UA</sub> = g<sup>sk<sub>UA</sub></sup>" },
        { t: "Commitments", f: "X = W<sup>x</sup>, Y = S<sup>x</sup>, D = g<sup>d</sup>, E = mpk<sub>CA</sub><sup>d</sup>" },
        { t: "Challenge and responses", f: "f = H(c&prime;, S, W, X, Y, D, E, pk<sub>UA</sub>);&nbsp; s = x &minus; f&beta;,&nbsp; o = d &minus; f&middot;sk<sub>UA</sub>" },
      ],
      ours: "Extended: the challenge f also hashes the verifier's DID and a one-time nonce, so a proof cannot be replayed (P5).",
      code: ["CredentialPI.show()"] },
    { n: 7, name: "Check", run: "verify",
      input: ["params, mpk<sub>CA</sub>, c&prime;, A<sub>V</sub>, &pi;<sub>c</sub>, pk<sub>UA</sub>"], output: ["1 (valid) or 0"],
      steps: [
        { t: "Issuer signature", f: "S<sup>s</sup> &middot; (e(c&prime;<sub>0</sub>, g) / e(w, c&prime;<sub>1</sub>))<sup>f</sup> = Y" },
        { t: "Same, with mpk<sub>CA</sub>", f: "mpk<sub>CA</sub><sup>o</sup> &middot; (e(c&prime;<sub>0</sub>, g) / e(w, c&prime;<sub>1</sub>))<sup>f</sup> = E" },
        { t: "Ownership of the pseudonym", f: "W<sup>s</sup> &middot; pk<sub>UA</sub><sup>f</sup> = X,&nbsp; g<sup>o</sup> &middot; pk<sub>UA</sub><sup>f</sup> = D" },
        { t: "Revealed attributes", f: "e(&prod;c&prime;<sub>3,i</sub>, g) = e(&prod;c&prime;<sub>2,i</sub><sup>A<sub>i</sub></sup>, u) &middot; e(&prod;c&prime;<sub>2,i</sub>, h) &middot; e(c&prime;<sub>1</sub>, v)<sup>|A<sub>V</sub>|</sup>" },
      ],
      ours: "Step 6 of the cross-domain verifier, with keys and parameters read from the blockchain (P6).",
      code: ["CredentialPI.check()"] },
    { n: 8, name: "MintVerify", run: null,
      input: ["params, mpk<sub>CA</sub>", "k shown credentials {c&prime;, A<sub>V</sub>, &pi;<sub>c</sub>, pk<sub>UA</sub>}"], output: ["1 (all valid) or 0"],
      steps: [
        { t: "Recompute every challenge", f: "f<sub>j</sub> = H(c&prime;<sub>j</sub>, S<sub>j</sub>, &hellip;, pk<sub>UA,j</sub>)" },
        { t: "Check all k proofs in one product", f: "&prod;S<sub>j</sub><sup>s<sub>j</sub></sup> &middot; e(&prod;c&prime;<sub>0,j</sub><sup>f<sub>j</sub></sup>, g) / e(w, &prod;c&prime;<sub>1,j</sub><sup>f<sub>j</sub></sup>) = &prod;Y<sub>j</sub>" },
        { t: "Same for E, X, D and the attribute equation", f: "one pairing product instead of k separate Checks" },
      ],
      ours: "Kept as in DisIMS. The dashboard verifier checks one presentation at a time, so MintVerify runs from the live panel above.",
      code: ["CredentialPI.mintVerify()"] },
  ];

  // ------------------------------------------------------------------ workflow phases

  const PHASES = [
    { n: 1, name: "Setup", who: "Consortium, domain authorities", alg: 1, run: "network",
      what: ["Consortium admits education, healthcare, finance and government", "Each domain publishes its DisIMS parameters as a DID document"],
      contracts: ["TrustRegistry", "DIDRegistry"] },
    { n: 2, name: "Register", who: "Issuers, verifiers, authorities", alg: 2, run: "network",
      what: ["Any organisation registers: issuers publish key Z in a DID document", "Its domain authority approves its application (accreditation)", "Verifying organisations register their DIDs"],
      contracts: ["DIDRegistry", "TrustRegistry"] },
    { n: 3, name: "Trust", who: "Each domain authority", alg: 3, run: "network",
      what: ["A domain chooses which credential types of other domains it accepts", "Example: finance accepts degrees, not medical records"],
      contracts: ["TrustRegistry"] },
    { n: 4, name: "Issue", who: "Issuer organisation and holder wallet", alg: 4, run: "issue",
      what: ["Wallet makes a fresh key and proves it owns it", "The issuer signs the credential (DisIMS Issue) as a W3C VC", "Wallet checks it (UserVerify)"],
      contracts: [] },
    { n: 5, name: "Present", who: "Verifier organisation and holder wallet", alg: 5, run: "verify",
      what: ["The verifier asks for some details, with a nonce", "Wallet reveals only those, under a new pseudonym"],
      contracts: [] },
    { n: 6, name: "Verify", who: "Verifier (any other domain)", alg: 6, run: "verify",
      what: ["Resolve the issuer and its domain from the blockchain", "Check trust, the DisIMS proof and revocation", "Accept or reject"],
      contracts: ["DIDRegistry", "TrustRegistry", "RevocationRegistry"] },
    { n: 7, name: "Revoke", who: "Issuer or holder", alg: 7, run: "security",
      what: ["The issuer cancels a wrong certificate", "The holder reports a lost one, with a proof", "Later presentations of it are rejected"],
      contracts: ["RevocationRegistry"] },
  ];

  // Actor and contract boxes of the diagram (viewBox 0 0 960 440).
  const BW = 150, BH = 64, TOP = 34, LY = 330, LH = 72;
  const ACT = {
    cons: { x: 20, label: "Consortium", sub: "admits domains" },
    auth: { x: 205, label: "Domain authority", sub: "one per domain" },
    iss: { x: 390, label: "Issuer org", sub: "college · hospital · office" },
    hold: { x: 575, label: "Holder wallet", sub: "person" },
    ver: { x: 760, label: "Verifier org", sub: "any other domain" },
  };
  const CON = {
    did: { x: 110, w: 230, label: "DIDRegistry", sub: "DID documents, keys, params" },
    trust: { x: 365, w: 230, label: "TrustRegistry", sub: "domains, accreditation, trust" },
    rev: { x: 620, w: 230, label: "RevocationRegistry", sub: "revoked credential keys" },
  };
  const ax = (k) => ACT[k].x + BW / 2;
  const cx = (k) => CON[k].x + CON[k].w / 2;

  // Edges: [phase, path, label, labelX, labelY]
  const down = (a, c, dx = 0) => `M${ax(a) + dx} ${TOP + BH} L${cx(c) + dx} ${LY}`;
  const up = (c, a, dx = 0) => `M${cx(c) + dx} ${LY} L${ax(a) + dx} ${TOP + BH}`;
  const mid = (a, c, t = 0.5) => [ax(a) + (cx(c) - ax(a)) * t, TOP + BH + (LY - TOP - BH) * t];
  const EDGES = [
    [1, down("cons", "trust"), "admit domain", ...mid("cons", "trust", 0.42)],
    [1, down("auth", "did"), "publish params", ...mid("auth", "did", 0.6)],
    [2, down("iss", "did"), "DID + key Z", ...mid("iss", "did", 0.55)],
    [2, down("auth", "trust", 10), "accredit issuer", ...mid("auth", "trust", 0.4)],
    [2, down("ver", "did"), "register DID", ...mid("ver", "did", 0.25)],
    [3, down("auth", "trust", 10), "trust rule", ...mid("auth", "trust", 0.45)],
    [4, `M${ax("hold") - 20} ${TOP + BH} Q${(ax("iss") + ax("hold")) / 2} ${TOP + BH + 120} ${ax("iss") + 20} ${TOP + BH}`, "pk_c + proof", (ax("iss") + ax("hold")) / 2, TOP + BH + 76],
    [4, `M${ax("iss") + 40} ${TOP + BH} Q${(ax("iss") + ax("hold")) / 2} ${TOP + BH + 50} ${ax("hold") - 40} ${TOP + BH}`, "signed VC", (ax("iss") + ax("hold")) / 2, TOP + BH + 22],
    [5, `M${ax("ver") - 40} ${TOP + BH} Q${(ax("ver") + ax("hold")) / 2} ${TOP + BH + 50} ${ax("hold") + 40} ${TOP + BH}`, "request + nonce", (ax("ver") + ax("hold")) / 2, TOP + BH + 22],
    [5, `M${ax("hold") + 20} ${TOP + BH} Q${(ax("ver") + ax("hold")) / 2} ${TOP + BH + 120} ${ax("ver") - 20} ${TOP + BH}`, "VP (chosen details)", (ax("ver") + ax("hold")) / 2, TOP + BH + 76],
    [6, up("did", "ver", -30), "resolve DIDs", ...mid("ver", "did", 0.3)],
    [6, up("trust", "ver", -10), "trust rules", ...mid("ver", "trust", 0.52)],
    [6, up("rev", "ver", 10), "revocations", ...mid("ver", "rev", 0.72)],
    [7, down("iss", "rev"), "revoke (issuer)", ...mid("iss", "rev", 0.7)],
    [7, down("hold", "rev", -12), "report lost", ...mid("hold", "rev", 0.42)],
  ];
  const ACT_IN = { 1: ["cons", "auth"], 2: ["auth", "iss", "ver"], 3: ["auth"], 4: ["iss", "hold"], 5: ["hold", "ver"], 6: ["ver"], 7: ["iss", "hold"] };
  const CON_IN = { 1: ["trust", "did"], 2: ["did", "trust"], 3: ["trust"], 4: [], 5: [], 6: ["did", "trust", "rev"], 7: ["rev"] };

  function diagramSvg() {
    const box = (k, a) => `<g class="wf-node" data-act="${k}">
        <rect x="${a.x}" y="${TOP}" width="${BW}" height="${BH}" rx="10"/>
        <text x="${a.x + BW / 2}" y="${TOP + 28}" class="wf-name">${a.label}</text>
        <text x="${a.x + BW / 2}" y="${TOP + 47}" class="wf-sub">${a.sub}</text></g>`;
    const con = (k, c) => `<g class="wf-con" data-con="${k}">
        <rect x="${c.x}" y="${LY}" width="${c.w}" height="${LH - 16}" rx="10"/>
        <text x="${c.x + c.w / 2}" y="${LY + 23}" class="wf-name">${c.label}</text>
        <text x="${c.x + c.w / 2}" y="${LY + 41}" class="wf-sub">${c.sub}</text></g>`;
    const edges = EDGES.map(([p, d, label, lx, ly]) => `<g class="wf-edge" data-phase="${p}">
        <path d="${d}" marker-end="url(#wfArrow)"/>
        <text x="${lx}" y="${ly}" class="wf-elabel"><tspan class="wf-num">${p}</tspan> ${label}</text></g>`).join("");
    return `<svg viewBox="0 0 960 420" class="wf-svg" role="img" aria-label="PPSSI-CDA workflow">
      <defs><marker id="wfArrow" viewBox="0 0 10 10" refX="9" refY="5" markerWidth="7" markerHeight="7" orient="auto-start-reverse">
        <path d="M0 0L10 5L0 10z"/></marker></defs>
      <rect x="10" y="${LY - 28}" width="940" height="${LH + 34}" rx="14" class="wf-chain"/>
      <text x="26" y="${LY - 10}" class="wf-chainlabel">Ethereum smart contracts (common, public, tamper-proof)</text>
      ${edges}
      ${Object.entries(ACT).map(([k, a]) => box(k, a)).join("")}
      ${Object.entries(CON).map(([k, c]) => con(k, c)).join("")}
    </svg>`;
  }

  // ------------------------------------------------------------------ render: workflow page

  let phase = 0; // 0 = show all
  let timer = null;

  function renderWorkflow() {
    const el = $("#workflowPage");
    el.innerHTML = `
      <div class="phase-bar" id="phaseBar">
        <button class="phase all active" data-phase="0">All</button>
        ${PHASES.map((p) => `<button class="phase" data-phase="${p.n}"><span class="pn">${p.n}</span>${p.name}</button>`).join("")}
        <button class="ghost small play" id="wfPlay">&#9654; Play</button>
      </div>
      <div class="wf-grid">
        <div class="panel wf-diagram">${diagramSvg()}<div class="wf-cap">Pick a phase to follow its messages. Arrows into the blue band are smart-contract calls.</div></div>
        <div class="panel wf-detail" id="wfDetail"></div>
      </div>
      <div class="panel cmp">
        <div class="panel-head"><h3>Base paper (DisIMS) vs proposed (PPSSI-CDA)</h3><span class="legend">${tag("base")} ${tag("ext")} ${tag("new")}</span></div>
        <table class="cmp-table">
          <thead><tr><th></th><th>DisIMS</th><th>PPSSI-CDA</th></tr></thead>
          <tbody>
            <tr><td>Scope</td><td>One system</td><td>Many domains (education, finance, healthcare)</td></tr>
            <tr><td>ID format</td><td>Own format</td><td>W3C DIDs, Verifiable Credentials and Presentations</td></tr>
            <tr><td>Trust between organisations</td><td>None</td><td>TrustRegistry: accreditation + cross-domain rules</td></tr>
            <tr><td>User key</td><td>One key for all credentials</td><td>A separate key per credential</td></tr>
            <tr><td>Replay of a proof</td><td>Possible</td><td>Bound to verifier DID + one-time nonce</td></tr>
            <tr><td>Revocation</td><td>User publishes pk<sub>U</sub> (links all credentials)</td><td>Smart contract, one credential, by issuer or holder</td></tr>
            <tr><td>Certificate picture</td><td>No</td><td>Signed VC hidden in the image, edits detected</td></tr>
          </tbody>
        </table>
      </div>`;
    $("#phaseBar").addEventListener("click", (e) => {
      const b = e.target.closest("[data-phase]");
      if (b) { stopPlay(); setPhase(+b.dataset.phase); }
    });
    $("#wfPlay").onclick = () => (timer ? stopPlay() : startPlay());
    setPhase(0);
  }

  function setPhase(n) {
    phase = n;
    $$("#phaseBar .phase").forEach((b) => b.classList.toggle("active", +b.dataset.phase === n));
    const svg = $(".wf-svg");
    svg.classList.toggle("focus", n > 0);
    $$(".wf-edge", svg).forEach((g) => g.classList.toggle("on", +g.dataset.phase === n));
    $$(".wf-node", svg).forEach((g) => g.classList.toggle("on", n > 0 && ACT_IN[n].includes(g.dataset.act)));
    $$(".wf-con", svg).forEach((g) => g.classList.toggle("on", n > 0 && CON_IN[n].includes(g.dataset.con)));
    const d = $("#wfDetail");
    if (!n) {
      d.innerHTML = `<div class="eyebrow-dark">End-to-end workflow</div><h3 class="wf-title">7 phases, 3 smart contracts</h3>
        <ol class="wf-list">${PHASES.map((p) => `<li><button class="link" data-phase-go="${p.n}"><span class="pn">${p.n}</span>${p.name}</button>
          <span class="wf-who">${p.who}</span></li>`).join("")}</ol>
        <div class="hint">Pick a phase, or press Play.</div>`;
    } else {
      const p = PHASES[n - 1];
      const a = ALGS[p.alg - 1];
      d.innerHTML = `<div class="eyebrow-dark">Phase ${p.n} of 7</div>
        <h3 class="wf-title">${p.name}</h3>
        <div class="wf-who">${p.who}</div>
        <ul class="wf-what">${p.what.map((w) => `<li>${w}</li>`).join("")}</ul>
        ${p.contracts.length ? `<div class="sec-title">Smart contracts</div><div>${p.contracts.map((c) => `<span class="chip seen">${c}</span>`).join("")}</div>` : `<div class="sec-title">Smart contracts</div><div class="wf-who">None: off-chain between the two parties</div>`}
        <div class="sec-title">Algorithm</div>
        <button class="alg-link" data-alg-go="P${a.n}"><span class="an">P${a.n}</span>${a.name} ${tag(a.origin)}<span class="arr">&rarr;</span></button>
        <button class="ghost small run-link" data-go="${PAGE[p.run]}">See it run live &rarr;</button>`;
    }
  }

  function startPlay() {
    $("#wfPlay").innerHTML = "&#10073;&#10073; Pause";
    let n = phase >= 7 ? 1 : phase + 1;
    setPhase(n);
    timer = setInterval(() => {
      n = n >= 7 ? 1 : n + 1;
      setPhase(n);
    }, 2600);
  }

  function stopPlay() {
    if (timer) clearInterval(timer);
    timer = null;
    const b = $("#wfPlay");
    if (b) b.innerHTML = "&#9654; Play";
  }

  // ------------------------------------------------------------------ render: algorithms page

  let current = "P1";

  function renderAlgorithms() {
    const el = $("#algorithmsPage");
    el.innerHTML = `
      <div class="panel live">
        <div class="panel-head">
          <div><h3>Base paper algorithms, running live</h3>
            <div class="sub">The 8 DisIMS algorithms, unchanged, on the original DisIMS classes</div></div>
          <button class="primary" id="runBase">&#9654; Run all 8</button>
        </div>
        <div class="live-grid" id="liveGrid">${BASE.map((b) => `<button class="lt" data-alg="D${b.n}">
          <span class="ln">D${b.n}</span><b>${b.name}</b><span class="badge wait">NOT RUN</span><span class="lms"></span></button>`).join("")}</div>
        <div class="live-note">The paper also describes Revoke (extended in P7) and Disclose, which links a proof to earlier transactions;
          Disclose is not part of this prototype.</div>
      </div>
      <div class="alg-grid">
        <div class="panel alg-list">
          <div class="grp">Base paper (DisIMS)</div>
          ${BASE.map((b) => `<button class="alg-item" data-alg="D${b.n}"><span class="an">D${b.n}</span>
            <span class="al">${b.name}</span>${tag("base")}</button>`).join("")}
          <div class="grp">Proposed (PPSSI-CDA)</div>
          ${ALGS.map((a) => `<button class="alg-item" data-alg="P${a.n}"><span class="an">P${a.n}</span>
            <span class="al">${a.name}</span>${tag(a.origin)}</button>`).join("")}
          <details class="notation"><summary>Notation</summary>
            <dl>
              <dt>e, G, G<sub>T</sub></dt><dd>bilinear pairing and its groups</dd>
              <dt>g, w, v, h, u</dt><dd>public parameters of a domain</dd>
              <dt>&alpha;, Z</dt><dd>issuer secret and public key, Z = mpk<sub>CA</sub> = e(g,g)<sup>&alpha;</sup></dd>
              <dt>&beta;, pk<sub>U</sub></dt><dd>user key (&beta;<sub>c</sub>, pk<sub>c</sub>: key of one credential)</dd>
              <dt>pk<sub>UA</sub></dt><dd>one-time pseudonym of a presentation</dd>
              <dt>H</dt><dd>SHA-256 hash into Z<sub>q</sub></dd>
              <dt>N</dt><dd>one-time nonce</dd>
            </dl>
          </details>
        </div>
        <div class="panel alg-card" id="algCard"></div>
      </div>`;
    el.addEventListener("click", (e) => {
      const b = e.target.closest("[data-alg]");
      if (b) showAlg(b.dataset.alg);
    });
    $("#runBase").onclick = runBase;
    showAlg(current);
  }

  async function runBase() {
    const btn = $("#runBase");
    btn.disabled = true;
    btn.textContent = "Running...";
    $$("#liveGrid .badge").forEach((b) => { b.className = "badge wait"; b.textContent = "RUNNING"; });
    let r;
    try {
      r = await (await fetch("/api/disims/algorithms", { method: "POST" })).json();
    } catch (e) {
      r = { ok: false, error: "Server not reachable" };
    }
    btn.disabled = false;
    btn.innerHTML = "&#8635; Run again";
    if (!r.ok) {
      $$("#liveGrid .badge").forEach((b) => { b.className = "badge bad"; b.textContent = "ERROR"; });
      return;
    }
    r.algorithms.forEach((a, i) => {
      const tile = $$("#liveGrid .lt")[i];
      tile.title = a.detail;
      tile.dataset.detail = a.detail;
      const b = $(".badge", tile);
      b.className = `badge ${a.ok ? "ok" : "bad"}`;
      b.textContent = a.ok ? "PASS" : "FAIL";
      $(".lms", tile).textContent = `${a.ms.toFixed(1)} ms`;
      BASE[i].live = a;
    });
    if (current.startsWith("D")) showAlg(current);
  }

  function stepsHtml(list, flow, origin) {
    return list.map((s, i) => `<li class="st${flow ? " flow" : ""}">
        <span class="sn">${i + 1}</span>
        <div class="sb"><div class="stt">${s.t} ${s.o && (s.o !== origin || flow) ? tag(s.o) : ""}</div><div class="sf">${s.f}</div></div>
        ${s.r ? `<div class="rej"><span>fail</span>REJECT &middot; ${s.r}</div>` : ""}
      </li>`).join("");
  }

  function showAlg(key) {
    current = key;
    $$(".alg-item").forEach((b) => b.classList.toggle("active", b.dataset.alg === key));
    $$("#liveGrid .lt").forEach((b) => b.classList.toggle("active", b.dataset.alg === key));
    const n = +key.slice(1);
    if (key[0] === "D") {
      const b = BASE[n - 1];
      const live = b.live ? `<div class="live-res ${b.live.ok ? "ok" : "bad"}"><span class="badge ${b.live.ok ? "ok" : "bad"}">${b.live.ok ? "PASS" : "FAIL"}</span>
          <span>${b.live.detail.replace(/[&<>]/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;" }[c]))}</span><span class="lms">${b.live.ms.toFixed(1)} ms</span></div>`
        : `<div class="live-res"><span class="badge wait">NOT RUN</span><span>Press "Run all 8" above to run it on the server.</span></div>`;
      $("#algCard").innerHTML = `
        <div class="alg-head"><div><div class="eyebrow-dark">Base paper algorithm D${b.n}</div><h2>${b.name}</h2></div>${tag("base")}</div>
        ${live}
        <div class="io">
          <div class="io-box"><div class="io-k">Input</div><ul>${b.input.map((x) => `<li>${x}</li>`).join("")}</ul></div>
          <div class="io-box out"><div class="io-k">Output</div><ul>${b.output.map((x) => `<li>${x}</li>`).join("")}</ul></div>
        </div>
        <div class="sec-title">Steps</div>
        <ol class="steps">${stepsHtml(b.steps, false, "base")}</ol>
        <div class="vs one"><div><div class="io-k">In PPSSI-CDA</div>${b.ours}</div></div>
        <div class="alg-foot">
          <div class="code-ref"><span class="io-k">Runs in</span>${b.code.map((c) => `<code>${c}</code>`).join("")}</div>
          ${b.run ? `<button class="primary small" data-go="${PAGE[b.run]}">See it run live &rarr;</button>` : ""}
        </div>`;
      return;
    }
    const a = ALGS[n - 1];
    const end = a.flow ? `<li class="st flow end"><span class="sn ok">&#10003;</span><div class="sb"><div class="stt">${n === 8 ? "VALID" : "ACCEPT"}</div>
        <div class="sf">${n === 8 ? "genuine, signed, trusted, not revoked, not edited" : "return the disclosed attributes, issuer and pseudonym"}</div></div></li>` : "";
    $("#algCard").innerHTML = `
      <div class="alg-head">
        <div><div class="eyebrow-dark">Proposed algorithm P${a.n}</div><h2>${a.name}</h2></div>
        ${tag(a.origin)}
      </div>
      <div class="io">
        <div class="io-box"><div class="io-k">Input</div><ul>${a.input.map((x) => `<li>${x}</li>`).join("")}</ul></div>
        <div class="io-box out"><div class="io-k">Output</div><ul>${a.output.map((x) => `<li>${x}</li>`).join("")}</ul></div>
      </div>
      <div class="sec-title">Steps</div>
      <ol class="steps">${stepsHtml(a.steps, a.flow, a.origin)}${end}</ol>
      <div class="vs">
        <div><div class="io-k">Base paper</div>${a.base}</div>
        <div><div class="io-k">PPSSI-CDA</div>${a.ours}</div>
      </div>
      <div class="alg-foot">
        <div class="code-ref"><span class="io-k">Runs in</span>${a.code.map((c) => `<code>${c}</code>`).join("")}</div>
        <button class="primary small" data-go="${PAGE[a.run]}">See it run live &rarr;</button>
      </div>`;
  }

  // ------------------------------------------------------------------ wiring

  document.addEventListener("click", (e) => {
    const p = e.target.closest("[data-phase-go]");
    if (p) { stopPlay(); setPhase(+p.dataset.phaseGo); return; }
    const g = e.target.closest("[data-alg-go]");
    if (g) {
      stopPlay();
      showAlg(g.dataset.algGo);
      const page = $("#algorithmsPage").closest(".page");
      window.ppssiGo(page);
    }
  });

  // Stop the animation when the workflow page is left.
  new MutationObserver(() => {
    const page = $("#workflowPage").closest(".page");
    if (page.hidden) stopPlay();
  }).observe($("#workflowPage").closest(".page"), { attributes: true, attributeFilter: ["hidden"] });

  renderWorkflow();
  renderAlgorithms();
})();
